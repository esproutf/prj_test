package ru.sut.malldocs.service;

import ru.sut.malldocs.config.ServerConfig;
import ru.sut.malldocs.dao.UserDao;
import ru.sut.malldocs.model.ModelException;
import ru.sut.malldocs.model.SessionInfo;
import ru.sut.malldocs.model.User;
import ru.sut.malldocs.util.OptimisticLockException;
import ru.sut.malldocs.util.PasswordUtil;

import java.sql.SQLException;

/**
 * Сервис аутентификации, сессий и смены пароля (слой Model).
 */
public class AuthService {
    public record LoginResult(String token, User user) {
    }

    private final UserDao userDao;
    private final SessionService sessionService;
    private final AuditService auditService;
    private final long maxUploadBytes;

    public AuthService(UserDao userDao, SessionService sessionService, AuditService auditService, ServerConfig config) {
        this.userDao = userDao;
        this.sessionService = sessionService;
        this.auditService = auditService;
        this.maxUploadBytes = config != null ? config.getMaxUploadBytes() : 25L * 1024L * 1024L;
    }

    public long getMaxUploadBytes() {
        return maxUploadBytes;
    }

    public LoginResult login(String login, String password, String clientIp) throws ModelException {
        try {
            User user = userDao.findByLogin(login)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.UNAUTHORIZED, "Неверный логин или пароль"));

            if (user.isBlocked()) {
                auditService.record(null, "LOGIN_BLOCKED", "User", user.getId(), "Попытка входа заблокированного пользователя: " + login, clientIp);
                throw new ModelException(ModelException.Reason.FORBIDDEN, "Учётная запись заблокирована администратором");
            }

            if (!PasswordUtil.verifyPassword(password, user.getPasswordHash())) {
                auditService.record(null, "LOGIN_FAILED", "User", user.getId(), "Неверный пароль для логина: " + login, clientIp);
                throw new ModelException(ModelException.Reason.UNAUTHORIZED, "Неверный логин или пароль");
            }

            SessionInfo session = sessionService.createSession(user);
            auditService.record(session, "LOGIN", "User", user.getId(), "Успешный вход в систему", clientIp);
            return new LoginResult(session.getToken(), user);
        } catch (SQLException ex) {
            throw new ModelException(ModelException.Reason.DATABASE_ERROR, "Ошибка базы данных: " + ex.getMessage());
        }
    }

    public void logout(String token, SessionInfo session, String clientIp) {
        auditService.record(session, "LOGOUT", "User", session.getUserId(), "Выход из системы", clientIp);
        sessionService.invalidate(token);
    }

    public User whoAmI(SessionInfo session) throws ModelException {
        try {
            User user = userDao.findById(session.getUserId())
                    .orElseThrow(() -> {
                        sessionService.invalidate(session.getToken());
                        return new ModelException(ModelException.Reason.UNAUTHORIZED, "Учётная запись была удалена");
                    });
            if (user.isBlocked()) {
                sessionService.invalidate(session.getToken());
                throw new ModelException(ModelException.Reason.UNAUTHORIZED, "Учётная запись заблокирована администратором");
            }
            return user;
        } catch (SQLException ex) {
            throw new ModelException(ModelException.Reason.DATABASE_ERROR, "Ошибка базы данных: " + ex.getMessage());
        }
    }

    public void changePassword(SessionInfo session, String oldPassword, String newPassword, String clientIp) throws ModelException {
        if (newPassword.length() < 6 || newPassword.length() > 100) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Новый пароль должен содержать от 6 до 100 символов");
        }
        if (oldPassword.equals(newPassword)) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Новый пароль должен отличаться от текущего");
        }
        try {
            User user = userDao.findById(session.getUserId())
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Пользователь не найден"));
            if (!PasswordUtil.verifyPassword(oldPassword, user.getPasswordHash())) {
                auditService.record(session, "PASSWORD_CHANGE_FAILED", "User", user.getId(), "Неверно указан текущий пароль", clientIp);
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Текущий пароль указан неверно");
            }
            userDao.updatePassword(user.getId(), PasswordUtil.hashPassword(newPassword), user.getVersion());
            auditService.record(session, "PASSWORD_CHANGE", "User", user.getId(), "Пользователь изменил собственный пароль", clientIp);
        } catch (OptimisticLockException ex) {
            throw new ModelException(ModelException.Reason.OPTIMISTIC_LOCK, ex.getMessage());
        } catch (SQLException ex) {
            throw new ModelException(ModelException.Reason.DATABASE_ERROR, "Ошибка базы данных: " + ex.getMessage());
        }
    }
}