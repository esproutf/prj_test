package ru.sut.malldocs.controller;

import ru.sut.malldocs.model.*;
import ru.sut.malldocs.service.BillingTicketService;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;
import ru.sut.malldocs.view.ResponseView;

import java.util.Map;

/**
 * Контроллер начислений, платежей, обращений, отчётов и уведомлений (строгий MVC).
 */
public class BillingTicketController {
    private final BillingTicketService service;
    private final ResponseView view;

    public BillingTicketController(BillingTicketService service, ResponseView view) {
        this.service = service;
        this.view = view;
    }

    public ApiResponse listCharges(ApiRequest req, SessionInfo session) throws ModelException {
        return view.ok(service.listCharges(
                session,
                req.optionalLong("tenantId"),
                req.optionalString("status", null),
                req.optionalBoolean("onlyDebtors", false)
        ));
    }

    public ApiResponse createCharge(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        ChargePayment created = service.createCharge(
                session,
                req.requireLong("contractId", "Договор обязателен"),
                req.requireDouble("chargeAmount", "Сумма начисления обязательна"),
                req.requireString("period", "Период обязателен (ГГГГ-ММ)"),
                req.requireString("dueDate", "Срок оплаты обязателен"),
                req.optionalString("notes", ""),
                ip
        );
        return view.ok("Начисление сформировано", created);
    }

    public ApiResponse createBatchCharges(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        Map<String, Object> result = service.createBatchCharges(
                session,
                req.requireString("period", "Период обязателен (ГГГГ-ММ)"),
                req.requireString("dueDate", "Срок оплаты обязателен"),
                req.optionalString("notes", null),
                ip
        );
        return view.ok("Сформировано начислений: " + result.get("createdCount")
                + ", пропущено (уже были): " + result.get("skippedCount"), result);
    }

    public ApiResponse recordPayment(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        BillingTicketService.PaymentRecordResult res = service.recordPayment(
                session,
                req.requireLong("id", "ID начисления обязателен"),
                req.requireInt("version", "Версия записи обязательна"),
                req.requireDouble("paymentAmount", "Сумма платежа обязательна"),
                req.optionalString("paidDate", null),
                req.optionalString("notes", null),
                ip
        );
        return view.ok(res.message(), res.charge());
    }

    public ApiResponse listTickets(ApiRequest req, SessionInfo session) throws ModelException {
        return view.ok(service.listTickets(
                session,
                req.optionalLong("tenantId"),
                req.optionalString("status", null),
                req.optionalString("priority", null)
        ));
    }

    public ApiResponse createTicket(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        Ticket created = service.createTicket(
                session,
                req.optionalLong("tenantId"),
                req.requireString("subject", "Тема обращения обязательна"),
                req.requireString("description", "Описание обращения обязательно"),
                req.optionalString("priority", "MEDIUM"),
                ip
        );
        return view.ok("Обращение зарегистрировано", created);
    }

    public ApiResponse updateTicket(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        Ticket updated = service.updateTicket(
                session,
                req.requireLong("id", "ID обращения обязателен"),
                req.requireInt("version", "Версия записи обязательна"),
                req.optionalString("status", null),
                req.optionalString("priority", null),
                req.hasParam("assignedStaffId"),
                req.optionalLong("assignedStaffId"),
                ip
        );
        return view.ok("Статус обращения обновлён", updated);
    }

    public ApiResponse deleteTicket(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        service.deleteTicket(session, req.requireLong("id", "ID обращения обязателен"), ip);
        return view.ok("Обращение удалено", null);
    }

    public ApiResponse addTicketComment(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        TicketComment created = service.addTicketComment(
                session,
                req.requireLong("ticketId", "ID обращения обязателен"),
                req.requireString("message", "Текст комментария не может быть пустым"),
                ip
        );
        return view.ok("Комментарий добавлен", created);
    }

    public ApiResponse deleteTicketComment(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        service.deleteTicketComment(session, req.requireLong("commentId", "ID комментария обязателен"), ip);
        return view.ok("Сообщение удалено", null);
    }

    public ApiResponse exportReportCsv(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        BillingTicketService.ExportReportResult res = service.exportReportCsv(
                session,
                req.requireString("reportType", "Тип отчёта обязателен"),
                ip
        );
        return view.sendCsvFile("Отчёт сформирован", res.fileName(), res.csvContent());
    }

    public ApiResponse listNotifications(SessionInfo session) throws ModelException {
        return view.ok(service.listNotifications(session));
    }

    public ApiResponse markNotificationRead(ApiRequest req, SessionInfo session) throws ModelException {
        service.markNotificationRead(session, req.requireLong("id", "ID уведомления обязателен"));
        return view.ok("Уведомление прочитано", null);
    }

    public ApiResponse markAllNotificationsRead(SessionInfo session) throws ModelException {
        int updated = service.markAllNotificationsRead(session);
        return view.ok("Все уведомления прочитаны", Map.of("updatedCount", updated));
    }
}
