package ru.sut.malldocs.controller;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import ru.sut.malldocs.dao.*;
import ru.sut.malldocs.model.*;
import ru.sut.malldocs.service.AuditService;
import ru.sut.malldocs.service.BillingService;
import ru.sut.malldocs.service.ReportService;
import ru.sut.malldocs.util.ApiException;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Контроллер начислений, платежей, обращений, отчётов и уведомлений.
 */
public class BillingTicketController {
    private static final Set<String> TICKET_PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH", "URGENT");
    private static final Set<String> TICKET_STATUSES = Set.of("OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED");

    private final ChargePaymentDao chargePaymentDao;
    private final ContractDao contractDao;
    private final TenantDao tenantDao;
    private final PremiseDao premiseDao;
    private final TicketDao ticketDao;
    private final NotificationDao notificationDao;
    private final BillingService billingService;
    private final ReportService reportService;
    private final AuditService auditService;

    public BillingTicketController(
            ChargePaymentDao chargePaymentDao,
            ContractDao contractDao,
            TenantDao tenantDao,
            PremiseDao premiseDao,
            TicketDao ticketDao,
            NotificationDao notificationDao,
            BillingService billingService,
            ReportService reportService,
            AuditService auditService
    ) {
        this.chargePaymentDao = chargePaymentDao;
        this.contractDao = contractDao;
        this.tenantDao = tenantDao;
        this.premiseDao = premiseDao;
        this.ticketDao = ticketDao;
        this.notificationDao = notificationDao;
        this.billingService = billingService;
        this.reportService = reportService;
        this.auditService = auditService;
    }

    public ApiResponse listCharges(ApiRequest req, SessionInfo session) throws SQLException {
        JsonObject p = req.getParams();
        Long tenantId = session.getRole() == Role.TENANT ? requireTenantId(session) : optLong(p, "tenantId");
        String status = optStr(p, "status", null);
        boolean onlyDebtors = p.has("onlyDebtors") && !p.get("onlyDebtors").isJsonNull() && p.get("onlyDebtors").getAsBoolean();
        return ApiResponse.ok(chargePaymentDao.findAll(tenantId, status, onlyDebtors));
    }

    public ApiResponse createCharge(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long contractId = reqLong(p, "contractId", "Договор обязателен");
        LeaseContract contract = contractDao.findById(contractId).orElseThrow(() -> new ApiException(404, "Договор не найден"));
        if (!"ACTIVE".equals(contract.getStatus())) {
            throw new ApiException(400, "Начисления можно формировать только по действующим договорам");
        }

        double amount = reqDouble(p, "chargeAmount", "Сумма начисления обязательна");
        if (amount <= 0) {
            throw new ApiException(400, "Сумма начисления должна быть больше нуля");
        }
        if (amount > BillingService.MAX_MONEY_AMOUNT) {
            throw new ApiException(400, "Сумма начисления не должна превышать 1 000 000 000 ₽");
        }
        String period = reqStr(p, "period", "Период обязателен (ГГГГ-ММ)");
        if (!period.matches("\\d{4}-(0[1-9]|1[0-2])")) {
            throw new ApiException(400, "Период должен быть указан в формате ГГГГ-ММ");
        }
        if (chargePaymentDao.existsByContractAndPeriod(contractId, period)) {
            throw new ApiException(409, "Начисление за период " + period + " по договору " + contract.getContractNumber() + " уже существует");
        }

        String dueDate = reqStr(p, "dueDate", "Срок оплаты обязателен");
        try {
            dueDate = LocalDate.parse(dueDate).toString();
        } catch (DateTimeParseException ex) {
            throw new ApiException(400, "Некорректный формат срока оплаты (ожидается ГГГГ-ММ-ДД)");
        }

        double roundedAmount = BillingService.roundMoney(amount);
        ChargePayment cp = new ChargePayment();
        cp.setContractId(contractId);
        cp.setTenantId(contract.getTenantId());
        cp.setPeriod(period);
        cp.setChargeAmount(roundedAmount);
        cp.setPaidAmount(0.0);
        cp.setDebtAmount(roundedAmount);
        cp.setDueDate(dueDate);
        cp.setStatus(BillingService.resolveStatus(roundedAmount, 0.0, dueDate));
        cp.setNotes(optStr(p, "notes", ""));

        ChargePayment created = chargePaymentDao.create(cp);
        NotificationItem n = new NotificationItem();
        n.setTargetRole("TENANT");
        n.setTenantId(contract.getTenantId());
        n.setNotifType("NEW_CHARGE");
        n.setTitle("Новый счёт за период " + period);
        n.setMessage("Начислено " + String.format(Locale.US, "%.2f", roundedAmount) + " ₽ по договору " + contract.getContractNumber());
        notificationDao.create(n);

        auditService.record(session, "CHARGE_CREATE", "ChargePayment", created.getId(), "Начисление " + period + " на сумму " + roundedAmount, ip);
        return ApiResponse.ok("Начисление сформировано", created);
    }

    public ApiResponse recordPayment(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long id = reqLong(p, "id", "ID начисления обязателен");
        int version = reqInt(p, "version", "Версия записи обязательна");
        double paymentAmount = reqDouble(p, "paymentAmount", "Сумма платежа обязательна");
        String paidDate = optStr(p, "paidDate", null);
        String notes = optStr(p, "notes", null);

        ChargePayment existing = chargePaymentDao.findById(id).orElseThrow(() -> new ApiException(404, "Начисление не найдено"));
        existing.setVersion(version);
        billingService.applyPayment(existing, paymentAmount, paidDate, notes);

        PaymentTransaction tx = new PaymentTransaction();
        tx.setChargeId(existing.getId());
        tx.setAmount(BillingService.roundMoney(paymentAmount));
        tx.setPaidDate(existing.getPaidDate());
        tx.setNotes(notes);
        tx.setRecordedBy(session.getUserId());
        tx.setRecordedByName(session.getFullName());

        ChargePayment updated = chargePaymentDao.updatePayment(existing, tx);

        auditService.record(session, "PAYMENT_RECORD", "ChargePayment", updated.getId(), "Внесён платёж " + paymentAmount + " ₽, остаток " + updated.getDebtAmount(), ip);
        String msg = updated.getDebtAmount() > 0.009
                ? String.format(Locale.US, "Платёж учтён частично. Нехватка средств до полного погашения: %.2f ₽", updated.getDebtAmount())
                : "Платёж учтён, счёт полностью оплачен";
        return ApiResponse.ok(msg, updated);
    }

    public ApiResponse listTickets(ApiRequest req, SessionInfo session) throws SQLException {
        JsonObject p = req.getParams();
        Long tenantId = session.getRole() == Role.TENANT ? requireTenantId(session) : optLong(p, "tenantId");
        String status = optStr(p, "status", null);
        String priority = optStr(p, "priority", null);
        return ApiResponse.ok(ticketDao.findAll(tenantId, status, priority));
    }

    public ApiResponse createTicket(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long tenantId = session.getRole() == Role.TENANT
                ? requireTenantId(session)
                : reqLong(p, "tenantId", "Арендатор обязателен");
        tenantDao.findById(tenantId).orElseThrow(() -> new ApiException(404, "Арендатор не найден"));

        String priority = optStr(p, "priority", "MEDIUM").toUpperCase();
        if (!TICKET_PRIORITIES.contains(priority)) {
            throw new ApiException(400, "Недопустимый приоритет обращения: " + priority);
        }

        Ticket tk = new Ticket();
        tk.setTenantId(tenantId);
        tk.setCreatedByUserId(session.getUserId());
        tk.setSubject(reqStr(p, "subject", "Тема обращения обязательна"));
        tk.setDescription(reqStr(p, "description", "Описание обращения обязательно"));
        tk.setPriority(priority);
        tk.setStatus("OPEN");

        Ticket created = ticketDao.create(tk);
        NotificationItem n = new NotificationItem();
        n.setTargetRole("STAFF");
        n.setTenantId(tenantId);
        n.setNotifType("SYSTEM");
        n.setTitle("Новое обращение #" + created.getId());
        n.setMessage(created.getSubject());
        notificationDao.create(n);

        auditService.record(session, "TICKET_CREATE", "Ticket", created.getId(), "Создано обращение: " + created.getSubject(), ip);
        return ApiResponse.ok("Обращение зарегистрировано", created);
    }

    public ApiResponse updateTicket(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long id = reqLong(p, "id", "ID обращения обязателен");
        int version = reqInt(p, "version", "Версия записи обязательна");
        Ticket existing = ticketDao.findById(id).orElseThrow(() -> new ApiException(404, "Обращение не найдено"));

        String status = optStr(p, "status", existing.getStatus()).toUpperCase();
        String priority = optStr(p, "priority", existing.getPriority()).toUpperCase();
        if (!TICKET_STATUSES.contains(status)) {
            throw new ApiException(400, "Недопустимый статус обращения: " + status);
        }
        if (!TICKET_PRIORITIES.contains(priority)) {
            throw new ApiException(400, "Недопустимый приоритет обращения: " + priority);
        }

        existing.setStatus(status);
        existing.setPriority(priority);
        if (p.has("assignedStaffId")) {
            existing.setAssignedStaffId(optLong(p, "assignedStaffId"));
        } else if (existing.getAssignedStaffId() == null) {
            existing.setAssignedStaffId(session.getUserId());
        }
        existing.setVersion(version);

        Ticket updated = ticketDao.updateStatus(existing);
        auditService.record(session, "TICKET_UPDATE", "Ticket", updated.getId(), "Статус обращения #" + id + " -> " + updated.getStatus(), ip);
        return ApiResponse.ok("Статус обращения обновлён", updated);
    }

    public ApiResponse deleteTicket(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        long id = reqLong(req.getParams(), "id", "ID обращения обязателен");
        Ticket existing = ticketDao.findById(id).orElseThrow(() -> new ApiException(404, "Обращение не найдено"));
        if (session.getRole() == Role.TENANT && existing.getTenantId() != requireTenantId(session)) {
            throw new ApiException(403, "Нет прав на удаление чужого обращения");
        }
        if (!ticketDao.deleteById(id)) {
            throw new ApiException(404, "Обращение не найдено");
        }
        auditService.record(session, "TICKET_DELETE", "Ticket", id, "Удалено обращение #" + id + " (" + existing.getSubject() + ")", ip);
        return ApiResponse.ok("Обращение удалено", null);
    }

    public ApiResponse addTicketComment(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long ticketId = reqLong(p, "ticketId", "ID обращения обязателен");
        String message = reqStr(p, "message", "Текст комментария не может быть пустым");
        Ticket tk = ticketDao.findById(ticketId).orElseThrow(() -> new ApiException(404, "Обращение не найдено"));

        if (session.getRole() == Role.TENANT && tk.getTenantId() != requireTenantId(session)) {
            throw new ApiException(403, "Нет доступа к чужому обращению");
        }

        TicketComment c = new TicketComment();
        c.setTicketId(ticketId);
        c.setAuthorUserId(session.getUserId());
        c.setAuthorName(session.getFullName());
        c.setAuthorRole(session.getRole().name());
        c.setMessage(message);
        TicketComment created = ticketDao.addComment(c);

        NotificationItem n = new NotificationItem();
        n.setTargetRole(session.getRole() == Role.TENANT ? "STAFF" : "TENANT");
        n.setTenantId(tk.getTenantId());
        n.setNotifType("TICKET_REPLY");
        n.setTitle("Ответ по обращению #" + tk.getId());
        n.setMessage(session.getFullName() + ": " + message);
        notificationDao.create(n);

        auditService.record(session, "TICKET_COMMENT", "Ticket", ticketId, "Добавлен комментарий к обращению #" + ticketId, ip);
        return ApiResponse.ok("Комментарий добавлен", created);
    }

    public ApiResponse deleteTicketComment(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        long commentId = reqLong(req.getParams(), "commentId", "ID комментария обязателен");
        TicketComment comment = ticketDao.findCommentById(commentId)
                .orElseThrow(() -> new ApiException(404, "Комментарий не найден"));
        Ticket tk = ticketDao.findById(comment.getTicketId())
                .orElseThrow(() -> new ApiException(404, "Обращение не найдено"));

        if (session.getRole() == Role.TENANT) {
            if (tk.getTenantId() != requireTenantId(session) || comment.getAuthorUserId() != session.getUserId()) {
                throw new ApiException(403, "Арендатор может удалять только собственные сообщения");
            }
        }

        if (!ticketDao.deleteCommentById(commentId, tk.getId())) {
            throw new ApiException(404, "Комментарий не найден");
        }
        auditService.record(session, "TICKET_COMMENT_DELETE", "TicketComment", commentId, "Удалён комментарий #" + commentId + " в обращении #" + tk.getId(), ip);
        return ApiResponse.ok("Сообщение удалено", null);
    }

    public ApiResponse createBatchCharges(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        String period = reqStr(p, "period", "Период обязателен (ГГГГ-ММ)");
        if (!period.matches("\\d{4}-(0[1-9]|1[0-2])")) {
            throw new ApiException(400, "Период должен быть указан в формате ГГГГ-ММ");
        }
        String dueDateRaw = reqStr(p, "dueDate", "Срок оплаты обязателен");
        String dueDate;
        try {
            dueDate = LocalDate.parse(dueDateRaw).toString();
        } catch (DateTimeParseException ex) {
            throw new ApiException(400, "Некорректный формат срока оплаты (ожидается ГГГГ-ММ-ДД)");
        }
        String notes = optStr(p, "notes", "Ежемесячное начисление за " + period);

        List<LeaseContract> activeContracts = contractDao.findAll(null, "ACTIVE");
        List<ChargePayment> createdCharges = new ArrayList<>();
        int skippedCount = 0;
        double totalAmount = 0.0;

        for (LeaseContract contract : activeContracts) {
            if (chargePaymentDao.existsByContractAndPeriod(contract.getId(), period)) {
                skippedCount++;
                continue;
            }
            double roundedAmount = BillingService.roundMoney(contract.getMonthlyRent());
            ChargePayment cp = new ChargePayment();
            cp.setContractId(contract.getId());
            cp.setTenantId(contract.getTenantId());
            cp.setPeriod(period);
            cp.setChargeAmount(roundedAmount);
            cp.setPaidAmount(0.0);
            cp.setDebtAmount(roundedAmount);
            cp.setDueDate(dueDate);
            cp.setStatus(BillingService.resolveStatus(roundedAmount, 0.0, dueDate));
            cp.setNotes(notes);

            ChargePayment created = chargePaymentDao.create(cp);
            createdCharges.add(created);
            totalAmount += roundedAmount;

            NotificationItem n = new NotificationItem();
            n.setTargetRole("TENANT");
            n.setTenantId(contract.getTenantId());
            n.setNotifType("NEW_CHARGE");
            n.setTitle("Новый счёт за период " + period);
            n.setMessage("Начислено " + String.format(Locale.US, "%.2f", roundedAmount) + " ₽ по договору " + contract.getContractNumber());
            notificationDao.create(n);
        }

        auditService.record(session, "CHARGE_BATCH_CREATE", "ChargePayment", null,
                "Массовое начисление за " + period + ": создано=" + createdCharges.size() + ", пропущено=" + skippedCount, ip);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("period", period);
        result.put("createdCount", createdCharges.size());
        result.put("skippedCount", skippedCount);
        result.put("totalAmount", BillingService.roundMoney(totalAmount));
        result.put("createdCharges", createdCharges);
        return ApiResponse.ok("Сформировано начислений: " + createdCharges.size() + ", пропущено (уже были): " + skippedCount, result);
    }

    public ApiResponse markAllNotificationsRead(SessionInfo session) throws SQLException {
        int updated = notificationDao.markAllRead(session.getUserId(), session.getRole(), session.getTenantId());
        return ApiResponse.ok("Все уведомления прочитаны", Map.of("updatedCount", updated));
    }

    public ApiResponse exportReportCsv(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        String reportType = reqStr(req.getParams(), "reportType", "Тип отчёта обязателен").toUpperCase();
        String csv;
        String fileName;
        switch (reportType) {
            case "OCCUPANCY" -> {
                csv = reportService.buildPremiseOccupancyCsv(premiseDao.findAll(null, null));
                fileName = "occupancy_report.csv";
            }
            case "CONTRACTS" -> {
                csv = reportService.buildContractsCsv(contractDao.findAll(null, null));
                fileName = "contracts_report.csv";
            }
            case "DEBT" -> {
                csv = reportService.buildDebtReportCsv(chargePaymentDao.findAll(null, null, false));
                fileName = "tenant_debt_report.csv";
            }
            default -> throw new ApiException(400, "Неизвестный тип отчёта: " + reportType);
        }
        auditService.record(session, "REPORT_EXPORT", "Report", null, "Экспорт отчёта " + reportType, ip);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("fileName", fileName);
        data.put("csvContent", csv);
        return ApiResponse.ok("Отчёт сформирован", data);
    }

    public ApiResponse listNotifications(SessionInfo session) throws SQLException {
        return ApiResponse.ok(notificationDao.findForUser(session.getUserId(), session.getRole(), session.getTenantId()));
    }

    public ApiResponse markNotificationRead(ApiRequest req, SessionInfo session) throws SQLException {
        long id = reqLong(req.getParams(), "id", "ID уведомления обязателен");
        if (!notificationDao.markRead(id, session.getUserId(), session.getRole(), session.getTenantId())) {
            throw new ApiException(404, "Уведомление не найдено или недоступно");
        }
        return ApiResponse.ok("Уведомление прочитано", null);
    }

    private Long requireTenantId(SessionInfo session) {
        if (session.getTenantId() == null) {
            throw new ApiException(403, "Учётная запись не привязана к арендатору");
        }
        return session.getTenantId();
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

    private double reqDouble(JsonObject p, String key, String msg) {
        if (!p.has(key) || p.get(key).isJsonNull()) throw new ApiException(400, msg);
        try {
            double val = p.get(key).getAsDouble();
            if (Double.isNaN(val) || Double.isInfinite(val)) throw new ApiException(400, msg);
            return val;
        } catch (RuntimeException ex) {
            if (ex instanceof ApiException apiEx) throw apiEx;
            throw new ApiException(400, msg);
        }
    }
}
