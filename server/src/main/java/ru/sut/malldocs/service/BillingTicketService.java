package ru.sut.malldocs.service;

import ru.sut.malldocs.dao.*;
import ru.sut.malldocs.model.*;
import ru.sut.malldocs.util.ApiException;
import ru.sut.malldocs.util.OptimisticLockException;

import java.sql.SQLDataException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Сервис начислений, платежей, обращений арендаторов, отчётов и уведомлений (слой Model).
 */
public class BillingTicketService {
    private static final Set<String> TICKET_PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH", "URGENT");
    private static final Set<String> TICKET_STATUSES = Set.of("OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED");

    public record PaymentRecordResult(String message, ChargePayment charge) {
    }

    public record ExportReportResult(String fileName, String csvContent) {
    }

    private final ChargePaymentDao chargePaymentDao;
    private final ContractDao contractDao;
    private final TenantDao tenantDao;
    private final PremiseDao premiseDao;
    private final TicketDao ticketDao;
    private final NotificationDao notificationDao;
    private final BillingService billingService;
    private final ReportService reportService;
    private final AuditService auditService;

    public BillingTicketService(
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

    public List<ChargePayment> listCharges(SessionInfo session, Long tenantIdParam, String status, boolean onlyDebtors) throws ModelException {
        Long tenantId = session.getRole() == Role.TENANT ? requireTenantId(session) : tenantIdParam;
        try {
            return chargePaymentDao.findAll(tenantId, status, onlyDebtors);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public ChargePayment createCharge(
            SessionInfo session, long contractId, double amount, String period,
            String dueDateRaw, String notes, String ip
    ) throws ModelException {
        try {
            LeaseContract contract = contractDao.findById(contractId)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Договор не найден"));
            if (!"ACTIVE".equals(contract.getStatus())) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Начисления можно формировать только по действующим договорам");
            }
            if (amount <= 0) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Сумма начисления должна быть больше нуля");
            }
            if (amount > BillingService.MAX_MONEY_AMOUNT) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Сумма начисления не должна превышать 1 000 000 000 ₽");
            }
            if (!period.matches("\\d{4}-(0[1-9]|1[0-2])")) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Период должен быть указан в формате ГГГГ-ММ");
            }
            if (chargePaymentDao.existsByContractAndPeriod(contractId, period)) {
                throw new ModelException(ModelException.Reason.CONFLICT,
                        "Начисление за период " + period + " по договору " + contract.getContractNumber() + " уже существует");
            }

            String dueDate;
            try {
                dueDate = LocalDate.parse(dueDateRaw).toString();
            } catch (DateTimeParseException ex) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Некорректный формат срока оплаты (ожидается ГГГГ-ММ-ДД)");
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
            cp.setNotes(notes != null ? notes : "");

            ChargePayment created = chargePaymentDao.create(cp);
            NotificationItem n = new NotificationItem();
            n.setTargetRole("TENANT");
            n.setTenantId(contract.getTenantId());
            n.setNotifType("NEW_CHARGE");
            n.setTitle("Новый счёт за период " + period);
            n.setMessage("Начислено " + String.format(Locale.US, "%.2f", roundedAmount) + " ₽ по договору " + contract.getContractNumber());
            notificationDao.create(n);

            auditService.record(session, "CHARGE_CREATE", "ChargePayment", created.getId(), "Начисление " + period + " на сумму " + roundedAmount, ip);
            return created;
        } catch (ApiException ex) {
            throw mapApi(ex);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public Map<String, Object> createBatchCharges(
            SessionInfo session, String period, String dueDateRaw,
            String notesOpt, String ip
    ) throws ModelException {
        if (!period.matches("\\d{4}-(0[1-9]|1[0-2])")) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Период должен быть указан в формате ГГГГ-ММ");
        }
        String dueDate;
        try {
            dueDate = LocalDate.parse(dueDateRaw).toString();
        } catch (DateTimeParseException ex) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Некорректный формат срока оплаты (ожидается ГГГГ-ММ-ДД)");
        }
        String notes = (notesOpt != null && !notesOpt.isBlank()) ? notesOpt : ("Ежемесячное начисление за " + period);

        try {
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
            return result;
        } catch (ApiException ex) {
            throw mapApi(ex);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public PaymentRecordResult recordPayment(
            SessionInfo session, long id, int version, double paymentAmount,
            String paidDate, String notes, String ip
    ) throws ModelException {
        try {
            ChargePayment existing = chargePaymentDao.findById(id)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Начисление не найдено"));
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
            auditService.record(session, "PAYMENT_RECORD", "ChargePayment", updated.getId(),
                    "Внесён платёж " + paymentAmount + " ₽, остаток " + updated.getDebtAmount(), ip);

            String msg = updated.getDebtAmount() > 0.009
                    ? String.format(Locale.US, "Платёж учтён частично. Нехватка средств до полного погашения: %.2f ₽", updated.getDebtAmount())
                    : "Платёж учтён, счёт полностью оплачен";
            return new PaymentRecordResult(msg, updated);
        } catch (ApiException ex) {
            throw mapApi(ex);
        } catch (OptimisticLockException ex) {
            throw new ModelException(ModelException.Reason.OPTIMISTIC_LOCK, ex.getMessage());
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public List<Ticket> listTickets(SessionInfo session, Long tenantIdParam, String status, String priority) throws ModelException {
        Long tenantId = session.getRole() == Role.TENANT ? requireTenantId(session) : tenantIdParam;
        try {
            return ticketDao.findAll(tenantId, status, priority);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public Ticket createTicket(
            SessionInfo session, Long tenantIdParam, String subject,
            String description, String priorityRaw, String ip
    ) throws ModelException {
        try {
            long tenantId;
            if (session.getRole() == Role.TENANT) {
                tenantId = requireTenantId(session);
            } else {
                if (tenantIdParam == null) {
                    throw new ModelException(ModelException.Reason.BAD_REQUEST, "Арендатор обязателен");
                }
                tenantId = tenantIdParam;
            }
            tenantDao.findById(tenantId)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Арендатор не найден"));

            String priority = (priorityRaw != null ? priorityRaw : "MEDIUM").toUpperCase();
            if (!TICKET_PRIORITIES.contains(priority)) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Недопустимый приоритет обращения: " + priority);
            }

            Ticket tk = new Ticket();
            tk.setTenantId(tenantId);
            tk.setCreatedByUserId(session.getUserId());
            tk.setSubject(subject);
            tk.setDescription(description);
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
            return created;
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public Ticket updateTicket(
            SessionInfo session, long id, int version, String statusOpt,
            String priorityOpt, boolean hasAssignedStaff, Long assignedStaffOpt, String ip
    ) throws ModelException {
        try {
            Ticket existing = ticketDao.findById(id)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Обращение не найдено"));

            String status = (statusOpt != null ? statusOpt : existing.getStatus()).toUpperCase();
            String priority = (priorityOpt != null ? priorityOpt : existing.getPriority()).toUpperCase();
            if (!TICKET_STATUSES.contains(status)) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Недопустимый статус обращения: " + status);
            }
            if (!TICKET_PRIORITIES.contains(priority)) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Недопустимый приоритет обращения: " + priority);
            }

            existing.setStatus(status);
            existing.setPriority(priority);
            if (hasAssignedStaff) {
                existing.setAssignedStaffId(assignedStaffOpt);
            } else if (existing.getAssignedStaffId() == null) {
                existing.setAssignedStaffId(session.getUserId());
            }
            existing.setVersion(version);

            Ticket updated = ticketDao.updateStatus(existing);
            auditService.record(session, "TICKET_UPDATE", "Ticket", updated.getId(),
                    "Статус обращения #" + id + " -> " + updated.getStatus(), ip);
            return updated;
        } catch (OptimisticLockException ex) {
            throw new ModelException(ModelException.Reason.OPTIMISTIC_LOCK, ex.getMessage());
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public void deleteTicket(SessionInfo session, long id, String ip) throws ModelException {
        try {
            Ticket existing = ticketDao.findById(id)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Обращение не найдено"));
            if (session.getRole() == Role.TENANT && existing.getTenantId() != requireTenantId(session)) {
                throw new ModelException(ModelException.Reason.FORBIDDEN, "Нет прав на удаление чужого обращения");
            }
            if (!ticketDao.deleteById(id)) {
                throw new ModelException(ModelException.Reason.NOT_FOUND, "Обращение не найдено");
            }
            auditService.record(session, "TICKET_DELETE", "Ticket", id,
                    "Удалено обращение #" + id + " (" + existing.getSubject() + ")", ip);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public TicketComment addTicketComment(SessionInfo session, long ticketId, String message, String ip) throws ModelException {
        try {
            Ticket tk = ticketDao.findById(ticketId)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Обращение не найдено"));
            if (session.getRole() == Role.TENANT && tk.getTenantId() != requireTenantId(session)) {
                throw new ModelException(ModelException.Reason.FORBIDDEN, "Нет доступа к чужому обращению");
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
            return created;
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public void deleteTicketComment(SessionInfo session, long commentId, String ip) throws ModelException {
        try {
            TicketComment comment = ticketDao.findCommentById(commentId)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Комментарий не найден"));
            Ticket tk = ticketDao.findById(comment.getTicketId())
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Обращение не найдено"));

            if (session.getRole() == Role.TENANT) {
                if (tk.getTenantId() != requireTenantId(session) || comment.getAuthorUserId() != session.getUserId()) {
                    throw new ModelException(ModelException.Reason.FORBIDDEN, "Арендатор может удалять только собственные сообщения");
                }
            }

            if (!ticketDao.deleteCommentById(commentId, tk.getId())) {
                throw new ModelException(ModelException.Reason.NOT_FOUND, "Комментарий не найден");
            }
            auditService.record(session, "TICKET_COMMENT_DELETE", "TicketComment", commentId,
                    "Удалён комментарий #" + commentId + " в обращении #" + tk.getId(), ip);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public ExportReportResult exportReportCsv(SessionInfo session, String reportTypeRaw, String ip) throws ModelException {
        String reportType = reportTypeRaw.toUpperCase();
        try {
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
                default -> throw new ModelException(ModelException.Reason.BAD_REQUEST, "Неизвестный тип отчёта: " + reportType);
            }
            auditService.record(session, "REPORT_EXPORT", "Report", null, "Экспорт отчёта " + reportType, ip);
            return new ExportReportResult(fileName, csv);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public List<NotificationItem> listNotifications(SessionInfo session) throws ModelException {
        try {
            return notificationDao.findForUser(session.getUserId(), session.getRole(), session.getTenantId());
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public void markNotificationRead(SessionInfo session, long id) throws ModelException {
        try {
            if (!notificationDao.markRead(id, session.getUserId(), session.getRole(), session.getTenantId())) {
                throw new ModelException(ModelException.Reason.NOT_FOUND, "Уведомление не найдено или недоступно");
            }
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public int markAllNotificationsRead(SessionInfo session) throws ModelException {
        try {
            return notificationDao.markAllRead(session.getUserId(), session.getRole(), session.getTenantId());
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    private Long requireTenantId(SessionInfo session) throws ModelException {
        if (session.getTenantId() == null) {
            throw new ModelException(ModelException.Reason.FORBIDDEN, "Учётная запись не привязана к арендатору");
        }
        return session.getTenantId();
    }

    private ModelException mapApi(ApiException ex) {
        ModelException.Reason reason = switch (ex.getStatusCode()) {
            case 401 -> ModelException.Reason.UNAUTHORIZED;
            case 403 -> ModelException.Reason.FORBIDDEN;
            case 404 -> ModelException.Reason.NOT_FOUND;
            case 409 -> ModelException.Reason.CONFLICT;
            default -> ModelException.Reason.BAD_REQUEST;
        };
        return new ModelException(reason, ex.getMessage());
    }

    private ModelException mapSql(SQLException ex) {
        String msg = ex.getMessage() != null ? ex.getMessage() : "";
        if (ex instanceof SQLDataException || msg.contains("Out of range") || msg.contains("Data truncation")
                || (ex.getSQLState() != null && ex.getSQLState().startsWith("22"))) {
            return new ModelException(ModelException.Reason.BAD_REQUEST, "Введено слишком большое числовое значение или превышена допустимая длина поля");
        }
        return new ModelException(ModelException.Reason.DATABASE_ERROR, "Ошибка базы данных: " + ex.getMessage());
    }
}