package ru.sut.malldocs.controller;

import ru.sut.malldocs.model.DirectoryItem;
import ru.sut.malldocs.model.ModelException;
import ru.sut.malldocs.model.SessionInfo;
import ru.sut.malldocs.model.User;
import ru.sut.malldocs.service.AdminService;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;
import ru.sut.malldocs.view.ResponseView;

/**
 * Контроллер функций администратора (строгий MVC).
 */
public class AdminController {
    private final AdminService adminService;
    private final ResponseView view;

    public AdminController(AdminService adminService, ResponseView view) {
        this.adminService = adminService;
        this.view = view;
    }

    public ApiResponse listUsers() throws ModelException {
        return view.sendUsers(adminService.listUsers());
    }

    public ApiResponse createUser(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        User created = adminService.createUser(
                session,
                req.requireString("login", "Логин обязателен"),
                req.requireString("password", "Пароль обязателен"),
                req.requireString("fullName", "ФИО обязательно"),
                req.requireString("role", "Роль обязательна"),
                req.optionalLong("tenantId"),
                req.optionalBoolean("blocked", false),
                ip
        );
        return view.sendUser("Пользователь создан", created);
    }

    public ApiResponse updateUser(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        User updated = adminService.updateUser(
                session,
                req.requireLong("id", "ID пользователя обязателен"),
                req.requireInt("version", "Версия записи обязательна"),
                req.optionalString("fullName", null),
                req.hasParam("role") ? req.requireString("role", "Роль обязательна") : null,
                req.hasParam("tenantId"),
                req.optionalLong("tenantId"),
                req.optionalBooleanObject("blocked"),
                req.optionalString("password", null),
                ip
        );
        return view.sendUser("Пользователь обновлён", updated);
    }

    public ApiResponse deleteUser(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        adminService.deleteUser(session, req.requireLong("id", "ID пользователя обязателен"), ip);
        return view.ok("Пользователь удалён", null);
    }

    public ApiResponse listDirectories(ApiRequest req) throws ModelException {
        return view.ok(adminService.listDirectories(req.optionalString("dirType", null)));
    }

    public ApiResponse createDirectory(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        DirectoryItem created = adminService.createDirectory(
                session,
                req.requireString("dirType", "Тип справочника обязателен"),
                req.requireString("code", "Код обязателен"),
                req.requireString("name", "Наименование обязательно"),
                req.optionalString("description", ""),
                req.optionalBoolean("active", true),
                ip
        );
        return view.ok("Запись справочника добавлена", created);
    }

    public ApiResponse updateDirectory(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        DirectoryItem updated = adminService.updateDirectory(
                session,
                req.requireLong("id", "ID записи справочника обязателен"),
                req.requireInt("version", "Версия записи обязательна"),
                req.optionalString("name", null),
                req.optionalString("description", null),
                req.optionalBooleanObject("active"),
                ip
        );
        return view.ok("Справочник обновлён", updated);
    }

    public ApiResponse deleteDirectory(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        adminService.deleteDirectory(session, req.requireLong("id", "ID записи справочника обязателен"), ip);
        return view.ok("Запись справочника удалена", null);
    }

    public ApiResponse listAuditLogs(ApiRequest req) throws ModelException {
        return view.ok(adminService.listAuditLogs(
                req.optionalString("userLogin", null),
                req.optionalString("action", null),
                req.optionalString("dateFrom", null),
                req.optionalString("dateTo", null),
                req.optionalInt("limit", 200)
        ));
    }

    public ApiResponse exportAuditCsv(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        String csv = adminService.exportAuditCsv(
                session,
                req.optionalString("userLogin", null),
                req.optionalString("action", null),
                req.optionalString("dateFrom", null),
                req.optionalString("dateTo", null),
                ip
        );
        return view.sendCsvFile("Журнал аудита выгружен в CSV", "audit_log.csv", csv);
    }

    public ApiResponse listBackups() throws ModelException {
        return view.ok(adminService.listBackups());
    }

    public ApiResponse downloadBackup(ApiRequest req) throws ModelException {
        return view.ok(adminService.downloadBackup(
                req.requireString("fileName", "Имя файла резервной копии обязательно")
        ));
    }

    public ApiResponse createBackup(SessionInfo session, String ip) throws ModelException {
        return view.ok("Резервная копия создана", adminService.createBackup(session, ip));
    }

    public ApiResponse restoreBackup(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        return view.ok("Данные восстановлены из резервной копии", adminService.restoreBackup(
                session,
                req.optionalString("fileName", null),
                req.optionalString("backupJson", null),
                ip
        ));
    }
}
