package ru.sut.malldocs.controller;

import ru.sut.malldocs.model.ModelException;
import ru.sut.malldocs.model.Role;
import ru.sut.malldocs.model.SessionInfo;
import ru.sut.malldocs.service.SessionService;
import ru.sut.malldocs.util.ApiException;
import ru.sut.malldocs.util.ServerEventListener;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;
import ru.sut.malldocs.view.ResponseView;

import java.util.EnumSet;
import java.util.Set;

/**
 * Центральный маршрутизатор JSON-команд серверного приложения (слой Controller в MVC).
 * Проверяет авторизацию, разграничивает права и передаёт ошибки в ResponseView.
 */
public class CommandRouter {
    private final SessionService sessionService;
    private final AuthController authController;
    private final AdminController adminController;
    private final MallOperationsController mallOperationsController;
    private final DocumentController documentController;
    private final BillingTicketController billingTicketController;
    private final ResponseView responseView;
    private final ServerEventListener listener;

    public CommandRouter(
            SessionService sessionService,
            AuthController authController,
            AdminController adminController,
            MallOperationsController mallOperationsController,
            DocumentController documentController,
            BillingTicketController billingTicketController
    ) {
        this(sessionService, authController, adminController, mallOperationsController,
                documentController, billingTicketController, new ResponseView(), ServerEventListener.NOOP);
    }

    public CommandRouter(
            SessionService sessionService,
            AuthController authController,
            AdminController adminController,
            MallOperationsController mallOperationsController,
            DocumentController documentController,
            BillingTicketController billingTicketController,
            ResponseView responseView
    ) {
        this(sessionService, authController, adminController, mallOperationsController,
                documentController, billingTicketController, responseView, ServerEventListener.NOOP);
    }

    public CommandRouter(
            SessionService sessionService,
            AuthController authController,
            AdminController adminController,
            MallOperationsController mallOperationsController,
            DocumentController documentController,
            BillingTicketController billingTicketController,
            ResponseView responseView,
            ServerEventListener listener
    ) {
        this.sessionService = sessionService;
        this.authController = authController;
        this.adminController = adminController;
        this.mallOperationsController = mallOperationsController;
        this.documentController = documentController;
        this.billingTicketController = billingTicketController;
        this.responseView = responseView;
        this.listener = listener != null ? listener : ServerEventListener.NOOP;
    }

    public ApiResponse dispatch(ApiRequest req, String clientIp) {
        if (req == null || req.getCommand() == null || req.getCommand().isBlank()) {
            return responseView.sendError(400, "В запросе отсутствует обязательное поле command");
        }
        String command = req.getCommand().trim().toUpperCase();
        try {
            if ("PING".equals(command)) {
                return authController.ping();
            }
            if ("LOGIN".equals(command)) {
                return authController.login(req, clientIp);
            }

            SessionInfo session = sessionService.requireValidSession(req.getToken());

            return switch (command) {
                case "LOGOUT" -> authController.logout(req, session, clientIp);
                case "WHOAMI" -> authController.whoAmI(session);
                case "CHANGE_PASSWORD" -> authController.changePassword(req, session, clientIp);

                // Администратор
                case "USER_LIST" -> requireRole(session, EnumSet.of(Role.ADMIN), adminController::listUsers);
                case "USER_CREATE" -> requireRole(session, EnumSet.of(Role.ADMIN), () -> adminController.createUser(req, session, clientIp));
                case "USER_UPDATE" -> requireRole(session, EnumSet.of(Role.ADMIN), () -> adminController.updateUser(req, session, clientIp));
                case "USER_DELETE" -> requireRole(session, EnumSet.of(Role.ADMIN), () -> adminController.deleteUser(req, session, clientIp));
                case "DIRECTORY_LIST" -> adminController.listDirectories(req);
                case "DIRECTORY_CREATE" -> requireRole(session, EnumSet.of(Role.ADMIN), () -> adminController.createDirectory(req, session, clientIp));
                case "DIRECTORY_UPDATE" -> requireRole(session, EnumSet.of(Role.ADMIN), () -> adminController.updateDirectory(req, session, clientIp));
                case "DIRECTORY_DELETE" -> requireRole(session, EnumSet.of(Role.ADMIN), () -> adminController.deleteDirectory(req, session, clientIp));
                case "AUDIT_LIST" -> requireRole(session, EnumSet.of(Role.ADMIN), () -> adminController.listAuditLogs(req));
                case "AUDIT_EXPORT_CSV" -> requireRole(session, EnumSet.of(Role.ADMIN), () -> adminController.exportAuditCsv(req, session, clientIp));
                case "BACKUP_LIST" -> requireRole(session, EnumSet.of(Role.ADMIN), adminController::listBackups);
                case "BACKUP_DOWNLOAD" -> requireRole(session, EnumSet.of(Role.ADMIN), () -> adminController.downloadBackup(req));
                case "BACKUP_CREATE" -> requireRole(session, EnumSet.of(Role.ADMIN), () -> adminController.createBackup(session, clientIp));
                case "BACKUP_RESTORE" -> requireRole(session, EnumSet.of(Role.ADMIN), () -> adminController.restoreBackup(req, session, clientIp));

                // Сотрудник ТРЦ и Администратор (+ чтение для Арендатора там, где разрешено)
                case "DASHBOARD_SUMMARY" -> mallOperationsController.dashboardSummary(session);
                case "TENANT_LIST" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> mallOperationsController.listTenants(req));
                case "TENANT_CREATE" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> mallOperationsController.createTenant(req, session, clientIp));
                case "TENANT_UPDATE" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> mallOperationsController.updateTenant(req, session, clientIp));
                case "TENANT_DELETE" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> mallOperationsController.deleteTenant(req, session, clientIp));
                case "PREMISE_LIST" -> mallOperationsController.listPremises(req);
                case "PREMISE_CREATE" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> mallOperationsController.createPremise(req, session, clientIp));
                case "PREMISE_UPDATE" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> mallOperationsController.updatePremise(req, session, clientIp));
                case "CONTRACT_LIST" -> mallOperationsController.listContracts(req, session);
                case "CONTRACT_CREATE" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> mallOperationsController.createContract(req, session, clientIp));
                case "CONTRACT_UPDATE" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> mallOperationsController.updateContract(req, session, clientIp));
                case "CONTRACT_RENEW" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> mallOperationsController.renewContract(req, session, clientIp));
                case "CONTRACT_TERMINATE" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> mallOperationsController.terminateContract(req, session, clientIp));
                case "CONTRACT_DELETE" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> mallOperationsController.deleteContract(req, session, clientIp));

                // Электронное хранилище документов
                case "DOCUMENT_LIST" -> documentController.listDocuments(req, session);
                case "DOCUMENT_VERSIONS" -> documentController.listVersions(req, session);
                case "DOCUMENT_UPDATE" -> documentController.updateDocument(req, session, clientIp);
                case "DOCUMENT_UPLOAD_INIT" -> documentController.initUpload(req, session);
                case "DOCUMENT_UPLOAD_CHUNK" -> documentController.uploadChunk(req, session);
                case "DOCUMENT_UPLOAD_FINISH" -> documentController.finishUpload(req, session, clientIp);
                case "DOCUMENT_DOWNLOAD_CHUNK" -> documentController.downloadChunk(req, session, clientIp);

                // Начисления, платежи, обращения, отчёты, уведомления
                case "CHARGE_LIST" -> billingTicketController.listCharges(req, session);
                case "CHARGE_CREATE" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> billingTicketController.createCharge(req, session, clientIp));
                case "CHARGE_BATCH_CREATE" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> billingTicketController.createBatchCharges(req, session, clientIp));
                case "PAYMENT_RECORD" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> billingTicketController.recordPayment(req, session, clientIp));
                case "TICKET_LIST" -> billingTicketController.listTickets(req, session);
                case "TICKET_CREATE" -> billingTicketController.createTicket(req, session, clientIp);
                case "TICKET_UPDATE" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> billingTicketController.updateTicket(req, session, clientIp));
                case "TICKET_DELETE" -> billingTicketController.deleteTicket(req, session, clientIp);
                case "TICKET_COMMENT_ADD" -> billingTicketController.addTicketComment(req, session, clientIp);
                case "TICKET_COMMENT_DELETE" -> billingTicketController.deleteTicketComment(req, session, clientIp);
                case "REPORT_CSV" -> requireRole(session, EnumSet.of(Role.ADMIN, Role.STAFF), () -> billingTicketController.exportReportCsv(req, session, clientIp));
                case "NOTIFICATION_LIST" -> billingTicketController.listNotifications(session);
                case "NOTIFICATION_MARK_READ" -> billingTicketController.markNotificationRead(req, session);
                case "NOTIFICATION_MARK_ALL_READ" -> billingTicketController.markAllNotificationsRead(session);

                default -> responseView.sendError(404, "Неизвестная команда: " + command);
            };
        } catch (ModelException ex) {
            return responseView.sendError(ex);
        } catch (ApiException ex) {
            return responseView.sendError(ex.getStatusCode(), ex.getMessage());
        } catch (Exception ex) {
            listener.onError("CommandRouter", "Внутренняя ошибка при выполнении " + command, ex);
            return responseView.sendError(500, "Внутренняя ошибка сервера: " + ex.getMessage());
        }
    }

    @FunctionalInterface
    private interface RouterAction {
        ApiResponse execute() throws ModelException;
    }

    private ApiResponse requireRole(SessionInfo session, Set<Role> allowed, RouterAction action) throws ModelException {
        if (!allowed.contains(session.getRole())) {
            throw new ModelException(ModelException.Reason.FORBIDDEN, "Недостаточно прав доступа для роли " + session.getRole());
        }
        return action.execute();
    }
}