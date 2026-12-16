package ru.sut.malldocs.service;

import ru.sut.malldocs.dao.AuditLogDao;
import ru.sut.malldocs.dao.DirectoryDao;
import ru.sut.malldocs.dao.TenantDao;
import ru.sut.malldocs.dao.UserDao;
import ru.sut.malldocs.model.*;
import ru.sut.malldocs.util.ApiException;
import ru.sut.malldocs.util.OptimisticLockException;
import ru.sut.malldocs.util.PasswordUtil;

import java.io.IOException;
import java.sql.SQLDataException;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Сервис административных операций (слой Model).
 */
public class AdminService {
    private static final Set<String> ALLOWED_DIR_TYPES = Set.of("DOCUMENT_TYPE", "PREMISE_PURPOSE", "BUSINESS_CATEGORY");

    private final UserDao userDao;
    private final TenantDao tenantDao;
    private final DirectoryDao directoryDao;
    private final AuditLogDao auditLogDao;
    private final AuditService auditService;
    private final BackupService backupService;
    private final SessionService sessionService;
    private final ReportService reportService;

    public AdminService(
            UserDao userDao,
            TenantDao tenantDao,
            DirectoryDao directoryDao,
            AuditLogDao auditLogDao,
            AuditService auditService,
            BackupService backupService,
            SessionService sessionService,
            ReportService reportService
    ) {
        this.userDao = userDao;
        this.tenantDao = tenantDao;
        this.directoryDao = directoryDao;
        this.auditLogDao = auditLogDao;
        this.auditService = auditService;
        this.backupService = backupService;
        this.sessionService = sessionService;
        this.reportService = reportService;
    }

    public List<User> listUsers() throws ModelException {
        try {
            return userDao.findAll();
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public User createUser(
            SessionInfo session, String login, String password, String fullName,
            String roleStr, Long tenantId, boolean blocked, String ip
    ) throws ModelException {
        Role role = parseRole(roleStr);
        try {
            if (role == Role.TENANT) {
                if (tenantId == null) {
                    throw new ModelException(ModelException.Reason.BAD_REQUEST, "Для роли «Арендатор» необходимо выбрать привязанную организацию");
                }
                tenantDao.findById(tenantId)
                        .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Указанный арендатор не найден"));
            }
            if (userDao.findByLogin(login).isPresent()) {
                throw new ModelException(ModelException.Reason.CONFLICT, "Пользователь с логином '" + login + "' уже существует");
            }

            User u = new User();
            u.setLogin(login);
            u.setPasswordHash(PasswordUtil.hashPassword(password));
            u.setFullName(fullName);
            u.setRole(role);
            u.setTenantId(role == Role.TENANT ? tenantId : null);
            u.setBlocked(blocked);

            User created = userDao.create(u);
            auditService.record(session, "USER_CREATE", "User", created.getId(), "Создан пользователь " + login + " (" + role + ")", ip);
            return created;
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public User updateUser(
            SessionInfo session, long id, int version, String fullName,
            String roleStr, boolean hasTenantId, Long tenantId, Boolean blocked, String password, String ip
    ) throws ModelException {
        try {
            User existing = userDao.findById(id)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Пользователь не найден"));

            if (fullName != null) {
                existing.setFullName(fullName);
            }
            if (roleStr != null) {
                Role newRole = parseRole(roleStr);
                if (id == session.getUserId() && newRole != Role.ADMIN) {
                    throw new ModelException(ModelException.Reason.BAD_REQUEST, "Нельзя понизить роль собственной учётной записи");
                }
                existing.setRole(newRole);
            }
            if (existing.getRole() == Role.TENANT) {
                if (hasTenantId) {
                    existing.setTenantId(tenantId);
                }
                if (existing.getTenantId() == null) {
                    throw new ModelException(ModelException.Reason.BAD_REQUEST, "Для роли «Арендатор» необходимо выбрать организацию");
                }
                tenantDao.findById(existing.getTenantId())
                        .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Указанный арендатор не найден"));
            } else {
                existing.setTenantId(null);
            }
            if (blocked != null) {
                if (id == session.getUserId() && blocked) {
                    throw new ModelException(ModelException.Reason.BAD_REQUEST, "Нельзя заблокировать собственную учётную запись");
                }
                existing.setBlocked(blocked);
            }
            existing.setVersion(version);

            boolean updatePass = password != null && !password.isBlank();
            if (updatePass) {
                existing.setPasswordHash(PasswordUtil.hashPassword(password));
            }

            User updated = userDao.update(existing, updatePass);
            if (updated.isBlocked()) {
                sessionService.invalidateByUserId(updated.getId());
            }
            auditService.record(session, "USER_UPDATE", "User", updated.getId(),
                    "Обновлён пользователь " + updated.getLogin() + ", blocked=" + updated.isBlocked(), ip);
            return updated;
        } catch (OptimisticLockException ex) {
            throw new ModelException(ModelException.Reason.OPTIMISTIC_LOCK, ex.getMessage());
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public void deleteUser(SessionInfo session, long id, String ip) throws ModelException {
        if (id == session.getUserId()) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Нельзя удалить собственную учётную запись");
        }
        try {
            if (!userDao.deleteById(id)) {
                throw new ModelException(ModelException.Reason.NOT_FOUND, "Пользователь не найден");
            }
            sessionService.invalidateByUserId(id);
            auditService.record(session, "USER_DELETE", "User", id, "Удалён пользователь #" + id, ip);
        } catch (SQLIntegrityConstraintViolationException ex) {
            throw new ModelException(ModelException.Reason.CONFLICT,
                    "Нельзя удалить пользователя, с которым связаны документы или обращения. Используйте блокировку учётной записи.");
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public List<DirectoryItem> listDirectories(String dirType) throws ModelException {
        try {
            return directoryDao.findByType(dirType);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public DirectoryItem createDirectory(
            SessionInfo session, String dirTypeRaw, String codeRaw, String name,
            String description, boolean active, String ip
    ) throws ModelException {
        String dirType = dirTypeRaw.toUpperCase();
        if (!ALLOWED_DIR_TYPES.contains(dirType)) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Недопустимый тип справочника: " + dirType);
        }
        DirectoryItem item = new DirectoryItem();
        item.setDirType(dirType);
        item.setCode(codeRaw.toUpperCase());
        item.setName(name);
        item.setDescription(description != null ? description : "");
        item.setActive(active);
        try {
            DirectoryItem created = directoryDao.create(item);
            auditService.record(session, "DIRECTORY_CREATE", "Directory", created.getId(), created.getDirType() + ": " + created.getName(), ip);
            return created;
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public DirectoryItem updateDirectory(
            SessionInfo session, long id, int version, String name,
            String description, Boolean active, String ip
    ) throws ModelException {
        try {
            DirectoryItem existing = directoryDao.findById(id)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Запись справочника не найдена"));
            if (name != null) existing.setName(name);
            if (description != null) existing.setDescription(description);
            if (active != null) existing.setActive(active);
            existing.setVersion(version);
            DirectoryItem updated = directoryDao.update(existing);
            auditService.record(session, "DIRECTORY_UPDATE", "Directory", updated.getId(), "Обновлена запись: " + updated.getName(), ip);
            return updated;
        } catch (OptimisticLockException ex) {
            throw new ModelException(ModelException.Reason.OPTIMISTIC_LOCK, ex.getMessage());
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public void deleteDirectory(SessionInfo session, long id, String ip) throws ModelException {
        try {
            if (!directoryDao.deleteById(id)) {
                throw new ModelException(ModelException.Reason.NOT_FOUND, "Запись справочника не найдена");
            }
            auditService.record(session, "DIRECTORY_DELETE", "Directory", id, "Удалена запись справочника #" + id, ip);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public List<AuditLog> listAuditLogs(String userLogin, String action, String dateFrom, String dateTo, int limit) throws ModelException {
        try {
            return auditLogDao.findFiltered(userLogin, action, dateFrom, dateTo, limit);
        } catch (ApiException ex) {
            throw mapApi(ex);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public String exportAuditCsv(SessionInfo session, String userLogin, String action, String dateFrom, String dateTo, String ip) throws ModelException {
        try {
            String csv = reportService.buildAuditCsv(auditLogDao.findFiltered(userLogin, action, dateFrom, dateTo, 500));
            auditService.record(session, "AUDIT_EXPORT", "AuditLog", null, "Экспорт журнала действий в CSV", ip);
            return csv;
        } catch (ApiException ex) {
            throw mapApi(ex);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public List<Map<String, Object>> listBackups() throws ModelException {
        try {
            return backupService.listBackups();
        } catch (IOException ex) {
            throw new ModelException(ModelException.Reason.STORAGE_ERROR, "Ошибка чтения каталога резервных копий: " + ex.getMessage());
        }
    }

    public Map<String, Object> downloadBackup(String fileName) throws ModelException {
        try {
            return backupService.readBackupFile(fileName);
        } catch (ApiException ex) {
            throw mapApi(ex);
        } catch (IOException ex) {
            throw new ModelException(ModelException.Reason.STORAGE_ERROR, "Ошибка чтения резервной копии: " + ex.getMessage());
        }
    }

    public Map<String, Object> createBackup(SessionInfo session, String ip) throws ModelException {
        try {
            Map<String, Object> backup = backupService.createBackup();
            auditService.record(session, "BACKUP_CREATE", "System", null, "Создана резервная копия " + backup.get("fileName"), ip);
            return backup;
        } catch (SQLException ex) {
            throw mapSql(ex);
        } catch (IOException ex) {
            throw new ModelException(ModelException.Reason.STORAGE_ERROR, "Ошибка создания резервной копии: " + ex.getMessage());
        }
    }

    public Map<String, Object> restoreBackup(SessionInfo session, String fileName, String backupJsonParam, String ip) throws ModelException {
        try {
            String backupJson = (fileName != null && !fileName.isBlank())
                    ? String.valueOf(backupService.readBackupFile(fileName).get("backupJson"))
                    : backupJsonParam;
            if (backupJson == null || backupJson.isBlank()) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "JSON резервной копии обязателен");
            }
            Map<String, Object> summary = backupService.restoreBackup(backupJson);
            auditService.record(session, "BACKUP_RESTORE", "System", null,
                    fileName != null && !fileName.isBlank()
                            ? "Восстановление из серверной копии " + fileName
                            : "Восстановление из файла резервной копии", ip);
            return summary;
        } catch (ApiException ex) {
            throw mapApi(ex);
        } catch (SQLException ex) {
            throw mapSql(ex);
        } catch (IOException ex) {
            throw new ModelException(ModelException.Reason.STORAGE_ERROR, "Ошибка чтения файла резервной копии: " + ex.getMessage());
        }
    }

    private Role parseRole(String value) throws ModelException {
        try {
            return Role.fromString(value);
        } catch (IllegalArgumentException ex) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Недопустимая роль пользователя: " + value);
        }
    }

    private ModelException mapApi(ApiException ex) {
        ModelException.Reason reason = switch (ex.getStatusCode()) {
            case 401 -> ModelException.Reason.UNAUTHORIZED;
            case 403 -> ModelException.Reason.FORBIDDEN;
            case 404 -> ModelException.Reason.NOT_FOUND;
            case 409 -> ModelException.Reason.CONFLICT;
            case 500 -> ModelException.Reason.STORAGE_ERROR;
            default -> ModelException.Reason.BAD_REQUEST;
        };
        return new ModelException(reason, ex.getMessage());
    }

    private ModelException mapSql(SQLException ex) {
        if (ex instanceof SQLIntegrityConstraintViolationException) {
            return new ModelException(ModelException.Reason.CONFLICT, "Конфликт уникальности или ссылочной целостности данных: " + ex.getMessage());
        }
        String msg = ex.getMessage() != null ? ex.getMessage() : "";
        if (ex instanceof SQLDataException || msg.contains("Out of range") || msg.contains("Data truncation")
                || (ex.getSQLState() != null && ex.getSQLState().startsWith("22"))) {
            return new ModelException(ModelException.Reason.BAD_REQUEST, "Введено слишком большое числовое значение или превышена допустимая длина поля");
        }
        return new ModelException(ModelException.Reason.DATABASE_ERROR, "Ошибка базы данных: " + ex.getMessage());
    }
}
