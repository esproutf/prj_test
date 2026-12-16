package ru.sut.malldocs.controller;

import com.google.gson.JsonObject;
import ru.sut.malldocs.config.ServerConfig;
import ru.sut.malldocs.dao.UserDao;
import ru.sut.malldocs.model.SessionInfo;
import ru.sut.malldocs.model.User;
import ru.sut.malldocs.service.AuditService;
import ru.sut.malldocs.service.SessionService;
import ru.sut.malldocs.util.ApiException;
import ru.sut.malldocs.util.PasswordUtil;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Контроллер аутентификации, смены пароля и проверки соединения.
 */
public class AuthController {
    private final UserDao userDao;
    private final SessionService sessionService;
    private final AuditService auditService;
    private final long maxUploadBytes;

    public AuthController(UserDao userDao, SessionService sessionService, AuditService auditService) {
        this(userDao, sessionService, auditService, null);
    }

    public AuthController(UserDao userDao, SessionService sessionService, AuditService auditService, ServerConfig config) {
        this.userDao = userDao;
        this.sessionService = sessionService;
        this.auditService = auditService;
        this.maxUploadBytes = config != null ? config.getMaxUploadBytes() : 25L * 1024L * 1024L;
    }

    public ApiResponse ping() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("server", "MallDocs TCP/JSON Server");
        info.put("status", "READY");
        info.put("maxUploadBytes", maxUploadBytes);
        return ApiResponse.ok("Сервер доступен", info);
    }

    public ApiResponse login(ApiRequest req, String clientIp) throws SQLException {
        JsonObject p = req.getParams();
        String login = getRequiredString(p, "login", "Логин обязателен");
        String password = getRequiredString(p, "password", "Пароль обязателен");

        User user = userDao.findByLogin(login)
                .orElseThrow(() -> new ApiException(401, "Неверный логин или пароль"));

        if (user.isBlocked()) {
            auditService.record(null, "LOGIN_BLOCKED", "User", user.getId(), "Попытка входа заблокированного пользователя: " + login, clientIp);
            throw new ApiException(403, "Учётная запись заблокирована администратором");
        }

        if (!PasswordUtil.verifyPassword(password, user.getPasswordHash())) {
            auditService.record(null, "LOGIN_FAILED", "User", user.getId(), "Неверный пароль для логина: " + login, clientIp);
            throw new ApiException(401, "Неверный логин или пароль");
        }

        SessionInfo session = sessionService.createSession(user);
        auditService.record(session, "LOGIN", "User", user.getId(), "Успешный вход в систему", clientIp);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("token", session.getToken());
        payload.put("user", sanitizeUser(user));
        payload.put("maxUploadBytes", maxUploadBytes);
        return ApiResponse.ok("Авторизация выполнена", payload);
    }

    public ApiResponse logout(ApiRequest req, SessionInfo session, String clientIp) {
        auditService.record(session, "LOGOUT", "User", session.getUserId(), "Выход из системы", clientIp);
        sessionService.invalidate(req.getToken());
        return ApiResponse.ok("Сессия завершена", null);
    }

    public ApiResponse whoAmI(SessionInfo session) throws SQLException {
        User user = userDao.findById(session.getUserId())
                .orElseThrow(() -> {
                    sessionService.invalidate(session.getToken());
                    return new ApiException(401, "Учётная запись была удалена");
                });
        if (user.isBlocked()) {
            sessionService.invalidate(session.getToken());
            throw new ApiException(401, "Учётная запись заблокирована администратором");
        }
        return ApiResponse.ok(sanitizeUser(user));
    }

    public ApiResponse changePassword(ApiRequest req, SessionInfo session, String clientIp) throws SQLException {
        JsonObject p = req.getParams();
        String oldPassword = getRequiredString(p, "oldPassword", "Укажите текущий пароль");
        String newPassword = getRequiredString(p, "newPassword", "Укажите новый пароль");

        if (newPassword.length() < 6 || newPassword.length() > 100) {
            throw new ApiException(400, "Новый пароль должен содержать от 6 до 100 символов");
        }
        if (oldPassword.equals(newPassword)) {
            throw new ApiException(400, "Новый пароль должен отличаться от текущего");
        }

        User user = userDao.findById(session.getUserId())
                .orElseThrow(() -> new ApiException(404, "Пользователь не найден"));
        if (!PasswordUtil.verifyPassword(oldPassword, user.getPasswordHash())) {
            auditService.record(session, "PASSWORD_CHANGE_FAILED", "User", user.getId(), "Неверно указан текущий пароль", clientIp);
            throw new ApiException(400, "Текущий пароль указан неверно");
        }

        userDao.updatePassword(user.getId(), PasswordUtil.hashPassword(newPassword), user.getVersion());
        auditService.record(session, "PASSWORD_CHANGE", "User", user.getId(), "Пользователь изменил собственный пароль", clientIp);
        return ApiResponse.ok("Пароль успешно изменён", null);
    }

    public static Map<String, Object> sanitizeUser(User u) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", u.getId());
        map.put("login", u.getLogin());
        map.put("fullName", u.getFullName());
        map.put("role", u.getRole().name());
        map.put("tenantId", u.getTenantId());
        map.put("blocked", u.isBlocked());
        map.put("version", u.getVersion());
        map.put("createdAt", u.getCreatedAt());
        return map;
    }

    private String getRequiredString(JsonObject obj, String key, String errMsg) {
        if (!obj.has(key) || obj.get(key).isJsonNull() || obj.get(key).getAsString().isBlank()) {
            throw new ApiException(400, errMsg);
        }
        return obj.get(key).getAsString().trim();
    }
}