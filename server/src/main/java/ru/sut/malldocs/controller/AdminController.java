package ru.sut.malldocs.controller;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import ru.sut.malldocs.dao.AuditLogDao;
import ru.sut.malldocs.dao.DirectoryDao;
import ru.sut.malldocs.dao.TenantDao;
import ru.sut.malldocs.dao.UserDao;
import ru.sut.malldocs.model.DirectoryItem;
import ru.sut.malldocs.model.Role;
import ru.sut.malldocs.model.SessionInfo;
import ru.sut.malldocs.model.User;
import ru.sut.malldocs.service.AuditService;
import ru.sut.malldocs.service.BackupService;
import ru.sut.malldocs.service.SessionService;
import ru.sut.malldocs.service.ReportService;
import ru.sut.malldocs.util.ApiException;
import ru.sut.malldocs.util.PasswordUtil;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;

import java.io.IOException;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.stream.Collectors;

/**
 * Контроллер функций администратора: учётные записи, справочники, аудит, резервные копии.
 */
public class AdminController {
    private static final Set<String> ALLOWED_DIR_TYPES = Set.of("DOCUMENT_TYPE", "PREMISE_PURPOSE", "BUSINESS_CATEGORY");

    private final UserDao userDao;
    private final TenantDao tenantDao;
    private final DirectoryDao directoryDao;
    private final AuditLogDao auditLogDao;
    private final AuditService auditService;
    private final BackupService backupService;
    private final SessionService sessionService;
    private final ReportService reportService;

    public AdminController(
            UserDao userDao,
            TenantDao tenantDao,
            DirectoryDao directoryDao,
            AuditLogDao auditLogDao,
            AuditService auditService,
            BackupService backupService,
            SessionService sessionService
    ) {
        this(userDao, tenantDao, directoryDao, auditLogDao, auditService, backupService, sessionService, new ReportService());
    }

    public AdminController(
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

    public ApiResponse listUsers() throws SQLException {
        List<Map<String, Object>> users = userDao.findAll().stream()
                .map(AuthController::sanitizeUser)
                .collect(Collectors.toList());
        return ApiResponse.ok(users);
    }

    public ApiResponse createUser(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        String login = reqStr(p, "login", "Логин обязателен");
        String password = reqStr(p, "password", "Пароль обязателен");
        String fullName = reqStr(p, "fullName", "ФИО обязательно");
        Role role = parseRole(reqStr(p, "role", "Роль обязательна"));
        Long tenantId = optLong(p, "tenantId");

        if (role == Role.TENANT) {
            if (tenantId == null) {
                throw new ApiException(400, "Для роли «Арендатор» необходимо выбрать привязанную организацию");
            }
            tenantDao.findById(tenantId).orElseThrow(() -> new ApiException(404, "Указанный арендатор не найден"));
        }
        if (userDao.findByLogin(login).isPresent()) {
            throw new ApiException(409, "Пользователь с логином '" + login + "' уже существует");
        }

        User u = new User();
        u.setLogin(login);
        u.setPasswordHash(PasswordUtil.hashPassword(password));
        u.setFullName(fullName);
        u.setRole(role);
        u.setTenantId(role == Role.TENANT ? tenantId : null);
        u.setBlocked(optBool(p, "blocked", false));

        User created = userDao.create(u);
        auditService.record(session, "USER_CREATE", "User", created.getId(), "Создан пользователь " + login + " (" + role + ")", ip);
        return ApiResponse.ok("Пользователь создан", AuthController.sanitizeUser(created));
    }

    public ApiResponse updateUser(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long id = reqLong(p, "id", "ID пользователя обязателен");
        int version = reqInt(p, "version", "Версия записи обязательна");

        User existing = userDao.findById(id).orElseThrow(() -> new ApiException(404, "Пользователь не найден"));
        existing.setFullName(optStr(p, "fullName", existing.getFullName()));
        if (p.has("role") && !p.get("role").isJsonNull()) {
            Role newRole = parseRole(reqStr(p, "role", "Роль обязательна"));
            if (id == session.getUserId() && newRole != Role.ADMIN) {
                throw new ApiException(400, "Нельзя понизить роль собственной учётной записи");
            }
            existing.setRole(newRole);
        }
        if (existing.getRole() == Role.TENANT) {
            if (p.has("tenantId")) {
                existing.setTenantId(optLong(p, "tenantId"));
            }
            if (existing.getTenantId() == null) {
                throw new ApiException(400, "Для роли «Арендатор» необходимо выбрать организацию");
            }
            tenantDao.findById(existing.getTenantId())
                    .orElseThrow(() -> new ApiException(404, "Указанный арендатор не найден"));
        } else {
            existing.setTenantId(null);
        }
        if (p.has("blocked") && !p.get("blocked").isJsonNull()) {
            boolean blocked = optBool(p, "blocked", existing.isBlocked());
            if (id == session.getUserId() && blocked) {
                throw new ApiException(400, "Нельзя заблокировать собственную учётную запись");
            }
            existing.setBlocked(blocked);
        }
        existing.setVersion(version);

        boolean updatePass = p.has("password") && !p.get("password").isJsonNull() && !p.get("password").getAsString().isBlank();
        if (updatePass) {
            existing.setPasswordHash(PasswordUtil.hashPassword(p.get("password").getAsString()));
        }

        User updated = userDao.update(existing, updatePass);
        if (updated.isBlocked()) {
            sessionService.invalidateByUserId(updated.getId());
        }
        auditService.record(session, "USER_UPDATE", "User", updated.getId(), "Обновлён пользователь " + updated.getLogin() + ", blocked=" + updated.isBlocked(), ip);
        return ApiResponse.ok("Пользователь обновлён", AuthController.sanitizeUser(updated));
    }

    public ApiResponse deleteUser(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        long id = reqLong(req.getParams(), "id", "ID пользователя обязателен");
        if (id == session.getUserId()) {
            throw new ApiException(400, "Нельзя удалить собственную учётную запись");
        }
        try {
            if (!userDao.deleteById(id)) {
                throw new ApiException(404, "Пользователь не найден");
            }
        } catch (SQLIntegrityConstraintViolationException ex) {
            throw new ApiException(409, "Нельзя удалить пользователя, с которым связаны документы или обращения. Используйте блокировку учётной записи.");
        }
        sessionService.invalidateByUserId(id);
        auditService.record(session, "USER_DELETE", "User", id, "Удалён пользователь #" + id, ip);
        return ApiResponse.ok("Пользователь удалён", null);
    }

    public ApiResponse listDirectories(ApiRequest req) throws SQLException {
        String dirType = optStr(req.getParams(), "dirType", null);
        return ApiResponse.ok(directoryDao.findByType(dirType));
    }

    public ApiResponse createDirectory(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        String dirType = reqStr(p, "dirType", "Тип справочника обязателен").toUpperCase();
        if (!ALLOWED_DIR_TYPES.contains(dirType)) {
            throw new ApiException(400, "Недопустимый тип справочника: " + dirType);
        }
        DirectoryItem item = new DirectoryItem();
        item.setDirType(dirType);
        item.setCode(reqStr(p, "code", "Код обязателен").toUpperCase());
        item.setName(reqStr(p, "name", "Наименование обязательно"));
        item.setDescription(optStr(p, "description", ""));
        item.setActive(optBool(p, "active", true));

        DirectoryItem created = directoryDao.create(item);
        auditService.record(session, "DIRECTORY_CREATE", "Directory", created.getId(), created.getDirType() + ": " + created.getName(), ip);
        return ApiResponse.ok("Запись справочника добавлена", created);
    }

    public ApiResponse updateDirectory(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long id = reqLong(p, "id", "ID записи справочника обязателен");
        int version = reqInt(p, "version", "Версия записи обязательна");
        DirectoryItem existing = directoryDao.findById(id).orElseThrow(() -> new ApiException(404, "Запись справочника не найдена"));
        existing.setName(optStr(p, "name", existing.getName()));
        existing.setDescription(optStr(p, "description", existing.getDescription()));
        if (p.has("active") && !p.get("active").isJsonNull()) {
            existing.setActive(optBool(p, "active", existing.isActive()));
        }
        existing.setVersion(version);
        DirectoryItem updated = directoryDao.update(existing);
        auditService.record(session, "DIRECTORY_UPDATE", "Directory", updated.getId(), "Обновлена запись: " + updated.getName(), ip);
        return ApiResponse.ok("Справочник обновлён", updated);
    }

    public ApiResponse deleteDirectory(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        long id = reqLong(req.getParams(), "id", "ID записи справочника обязателен");
        if (!directoryDao.deleteById(id)) {
            throw new ApiException(404, "Запись справочника не найдена");
        }
        auditService.record(session, "DIRECTORY_DELETE", "Directory", id, "Удалена запись справочника #" + id, ip);
        return ApiResponse.ok("Запись справочника удалена", null);
    }

    public ApiResponse listAuditLogs(ApiRequest req) throws SQLException {
        JsonObject p = req.getParams();
        String userLogin = optStr(p, "userLogin", null);
        String action = optStr(p, "action", null);
        String dateFrom = optStr(p, "dateFrom", null);
        String dateTo = optStr(p, "dateTo", null);
        int limit = (p.has("limit") && !p.get("limit").isJsonNull()) ? reqInt(p, "limit", "Некорректный параметр limit") : 200;
        return ApiResponse.ok(auditLogDao.findFiltered(userLogin, action, dateFrom, dateTo, limit));
    }

    public ApiResponse createBackup(SessionInfo session, String ip) throws SQLException, IOException {
        Map<String, Object> backup = backupService.createBackup();
        auditService.record(session, "BACKUP_CREATE", "System", null, "Создана резервная копия " + backup.get("fileName"), ip);
        return ApiResponse.ok("Резервная копия создана", backup);
    }

    public ApiResponse restoreBackup(ApiRequest req, SessionInfo session, String ip) throws SQLException, IOException {
        JsonObject p = req.getParams();
        String fileName = optStr(p, "fileName", null);
        String backupJson = (fileName != null && !fileName.isBlank())
                ? String.valueOf(backupService.readBackupFile(fileName).get("backupJson"))
                : reqStr(p, "backupJson", "JSON резервной копии обязателен");
        Map<String, Object> summary = backupService.restoreBackup(backupJson);
        auditService.record(session, "BACKUP_RESTORE", "System", null,
                fileName != null && !fileName.isBlank() ? "Восстановление из серверной копии " + fileName : "Восстановление из файла резервной копии", ip);
        return ApiResponse.ok("Данные восстановлены из резервной копии", summary);
    }

    private Role parseRole(String value) {
        try {
            return Role.fromString(value);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(400, "Недопустимая роль пользователя: " + value);
        }
    }

    public ApiResponse exportAuditCsv(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        String userLogin = optStr(p, "userLogin", null);
        String action = optStr(p, "action", null);
        String dateFrom = optStr(p, "dateFrom", null);
        String dateTo = optStr(p, "dateTo", null);
        String csv = reportService.buildAuditCsv(auditLogDao.findFiltered(userLogin, action, dateFrom, dateTo, 500));
        auditService.record(session, "AUDIT_EXPORT", "AuditLog", null, "Экспорт журнала действий в CSV", ip);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("fileName", "audit_log.csv");
        data.put("csvContent", csv);
        return ApiResponse.ok("Журнал аудита выгружен в CSV", data);
    }

    public ApiResponse listBackups() throws IOException {
        return ApiResponse.ok(backupService.listBackups());
    }

    public ApiResponse downloadBackup(ApiRequest req) throws IOException {
        String fileName = reqStr(req.getParams(), "fileName", "Имя файла резервной копии обязательно");
        return ApiResponse.ok(backupService.readBackupFile(fileName));
    }

    private String reqStr(JsonObject p, String key, String msg) {
        if (!p.has(key) || p.get(key).isJsonNull()) throw new ApiException(400, msg);
        try {
            String val = p.get(key).getAsString().trim();
            if (val.isBlank()) throw new ApiException(400, msg);
            return val;
        } catch (RuntimeException ex) {
            if (ex instanceof ApiException apiEx) throw apiEx;
            throw new ApiException(400, msg);
        }
    }

    private String optStr(JsonObject p, String key, String def) {
        if (!p.has(key) || p.get(key).isJsonNull()) return def;
        try {
            return p.get(key).getAsString().trim();
        } catch (RuntimeException ex) {
            throw new ApiException(400, "Некорректное строковое значение поля " + key);
        }
    }

    private long reqLong(JsonObject p, String key, String msg) {
        if (!p.has(key) || p.get(key).isJsonNull()) throw new ApiException(400, msg);
        try {
            return p.get(key).getAsLong();
        } catch (RuntimeException ex) {
            throw new ApiException(400, msg);
        }
    }

    private Long optLong(JsonObject p, String key) {
        JsonElement el = p.get(key);
        if (el == null || el.isJsonNull()) return null;
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString() && el.getAsString().isBlank()) return null;
        try {
            return el.getAsLong();
        } catch (RuntimeException ex) {
            throw new ApiException(400, "Некорректное числовое значение поля " + key);
        }
    }

    private int reqInt(JsonObject p, String key, String msg) {
        if (!p.has(key) || p.get(key).isJsonNull()) throw new ApiException(400, msg);
        try {
            return p.get(key).getAsInt();
        } catch (RuntimeException ex) {
            throw new ApiException(400, msg);
        }
    }

    private boolean optBool(JsonObject p, String key, boolean def) {
        if (!p.has(key) || p.get(key).isJsonNull()) return def;
        try {
            return p.get(key).getAsBoolean();
        } catch (RuntimeException ex) {
            throw new ApiException(400, "Некорректное логическое значение поля " + key);
        }
    }
}
