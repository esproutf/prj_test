package ru.sut.malldocs.controller;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import ru.sut.malldocs.dao.*;
import ru.sut.malldocs.model.*;
import ru.sut.malldocs.service.AuditService;
import ru.sut.malldocs.service.BillingService;
import ru.sut.malldocs.util.ApiException;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;

import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Контроллер операционной деятельности ТРЦ: арендаторы, помещения, договоры аренды и сводка.
 */
public class MallOperationsController {
    private static final Set<String> TENANT_STATUSES = Set.of("ACTIVE", "ARCHIVED");
    private static final Set<String> PREMISE_STATUSES = Set.of("FREE", "OCCUPIED", "MAINTENANCE");
    private static final Set<String> CONTRACT_STATUSES = Set.of("DRAFT", "ACTIVE", "EXPIRED", "TERMINATED");
    private static final double MAX_AREA_SQM = 100_000.0;
    private static final double MAX_MONEY_AMOUNT = BillingService.MAX_MONEY_AMOUNT;
    private static final int MIN_CONTRACT_YEAR = 2000;
    private static final int MAX_CONTRACT_YEARS_AHEAD = 20;

    private final TenantDao tenantDao;
    private final PremiseDao premiseDao;
    private final ContractDao contractDao;
    private final ChargePaymentDao chargePaymentDao;
    private final TicketDao ticketDao;
    private final DocumentDao documentDao;
    private final NotificationDao notificationDao;
    private final AuditService auditService;

    public MallOperationsController(
            TenantDao tenantDao,
            PremiseDao premiseDao,
            ContractDao contractDao,
            ChargePaymentDao chargePaymentDao,
            TicketDao ticketDao,
            DocumentDao documentDao,
            NotificationDao notificationDao,
            AuditService auditService
    ) {
        this.tenantDao = tenantDao;
        this.premiseDao = premiseDao;
        this.contractDao = contractDao;
        this.chargePaymentDao = chargePaymentDao;
        this.ticketDao = ticketDao;
        this.documentDao = documentDao;
        this.notificationDao = notificationDao;
        this.auditService = auditService;
    }

    public ApiResponse dashboardSummary(SessionInfo session) throws SQLException {
        boolean isTenant = session.getRole() == Role.TENANT;
        Long tenantFilter = isTenant ? requireTenantId(session) : null;

        int activeTenantsCount = isTenant ? 0 : tenantDao.findAll(null, null, "ACTIVE").size();
        List<Premise> premises = isTenant ? List.of() : premiseDao.findAll(null, null);
        List<LeaseContract> contracts = contractDao.findAll(tenantFilter, null);
        List<ChargePayment> charges = chargePaymentDao.findAll(tenantFilter, null, false);
        List<Ticket> tickets = ticketDao.findAll(tenantFilter, null, null);
        List<DocumentRecord> docs = documentDao.findAll(tenantFilter, null, null, null, null, null);

        long occupiedPremises = premises.stream().filter(p -> "OCCUPIED".equals(p.getStatus())).count();
        long freePremises = premises.stream().filter(p -> "FREE".equals(p.getStatus())).count();
        long activeContracts = contracts.stream().filter(c -> "ACTIVE".equals(c.getStatus())).count();
        double totalDebt = charges.stream().mapToDouble(ChargePayment::getDebtAmount).sum();
        long openTickets = tickets.stream().filter(t -> "OPEN".equals(t.getStatus()) || "IN_PROGRESS".equals(t.getStatus())).count();

        LocalDate now = LocalDate.now();
        List<LeaseContract> expiringSoon = contracts.stream()
                .filter(c -> "ACTIVE".equals(c.getStatus()))
                .filter(c -> {
                    try {
                        LocalDate end = LocalDate.parse(c.getEndDate());
                        long days = ChronoUnit.DAYS.between(now, end);
                        return days >= 0 && days <= 45;
                    } catch (DateTimeParseException ex) {
                        return false;
                    }
                })
                .toList();

        List<Map<String, Object>> tenantPremises = new ArrayList<>();
        if (isTenant) {
            for (LeaseContract c : contracts) {
                if ("ACTIVE".equals(c.getStatus())) {
                    premiseDao.findById(c.getPremiseId()).ifPresent(pr -> {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("premiseId", pr.getId());
                        item.put("roomNumber", pr.getRoomNumber());
                        item.put("floor", pr.getFloor());
                        item.put("areaSqm", pr.getAreaSqm());
                        item.put("purpose", pr.getPurpose());
                        item.put("monthlyRent", c.getMonthlyRent());
                        item.put("contractNumber", c.getContractNumber());
                        item.put("endDate", c.getEndDate());
                        tenantPremises.add(item);
                    });
                }
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("activeTenantsCount", activeTenantsCount);
        summary.put("totalPremisesCount", premises.size());
        summary.put("occupiedPremisesCount", occupiedPremises);
        summary.put("freePremisesCount", freePremises);
        summary.put("activeContractsCount", activeContracts);
        summary.put("totalDocumentsCount", docs.size());
        summary.put("totalDebtAmount", BillingService.roundMoney(totalDebt));
        summary.put("openTicketsCount", openTickets);
        summary.put("expiringContracts", expiringSoon);
        summary.put("tenantPremises", tenantPremises);
        return ApiResponse.ok(summary);
    }

    public ApiResponse listTenants(ApiRequest req) throws SQLException {
        JsonObject p = req.getParams();
        return ApiResponse.ok(tenantDao.findAll(optStr(p, "search", null), optStr(p, "category", null), optStr(p, "status", null)));
    }

    public ApiResponse createTenant(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        String inn = reqStr(p, "inn", "ИНН обязателен");
        if (!inn.matches("\\d{10}|\\d{12}")) {
            throw new ApiException(400, "ИНН должен содержать 10 цифр (юр. лицо) или 12 цифр (ИП)");
        }
        String kpp = normalizeNullable(optStr(p, "kpp", null));
        if (kpp != null && !kpp.matches("\\d{9}")) {
            throw new ApiException(400, "КПП должен содержать 9 цифр");
        }
        String phone = reqStr(p, "phone", "Телефон обязателен");
        validatePhone(phone);

        String status = optStr(p, "status", "ACTIVE").toUpperCase();
        if (!TENANT_STATUSES.contains(status)) {
            throw new ApiException(400, "Недопустимый статус арендатора: " + status);
        }

        Tenant t = new Tenant();
        t.setOrganizationName(reqStr(p, "organizationName", "Наименование организации обязательно"));
        t.setInn(inn);
        t.setKpp(kpp);
        t.setContactPerson(reqStr(p, "contactPerson", "Контактное лицо обязательно"));
        t.setPhone(phone);
        t.setEmail(reqStr(p, "email", "E-mail обязателен"));
        t.setBusinessCategory(reqStr(p, "businessCategory", "Категория бизнеса обязательна"));
        t.setStatus(status);

        Tenant created = tenantDao.create(t);
        auditService.record(session, "TENANT_CREATE", "Tenant", created.getId(), "Добавлен арендатор " + created.getOrganizationName(), ip);
        return ApiResponse.ok("Карточка арендатора создана", created);
    }

    public ApiResponse updateTenant(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long id = reqLong(p, "id", "ID арендатора обязателен");
        int version = reqInt(p, "version", "Версия записи обязательна");
        Tenant existing = tenantDao.findById(id).orElseThrow(() -> new ApiException(404, "Арендатор не найден"));

        String inn = optStr(p, "inn", existing.getInn());
        if (!inn.matches("\\d{10}|\\d{12}")) {
            throw new ApiException(400, "ИНН должен содержать 10 или 12 цифр");
        }
        String kpp = p.has("kpp") ? normalizeNullable(optStr(p, "kpp", null)) : existing.getKpp();
        if (kpp != null && !kpp.matches("\\d{9}")) {
            throw new ApiException(400, "КПП должен содержать 9 цифр");
        }
        String phone = optStr(p, "phone", existing.getPhone());
        validatePhone(phone);

        String status = optStr(p, "status", existing.getStatus()).toUpperCase();
        if (!TENANT_STATUSES.contains(status)) {
            throw new ApiException(400, "Недопустимый статус арендатора: " + status);
        }

        existing.setOrganizationName(optStr(p, "organizationName", existing.getOrganizationName()));
        existing.setInn(inn);
        existing.setKpp(kpp);
        existing.setContactPerson(optStr(p, "contactPerson", existing.getContactPerson()));
        existing.setPhone(phone);
        existing.setEmail(optStr(p, "email", existing.getEmail()));
        existing.setBusinessCategory(optStr(p, "businessCategory", existing.getBusinessCategory()));
        existing.setStatus(status);
        existing.setVersion(version);

        Tenant updated = tenantDao.update(existing);
        auditService.record(session, "TENANT_UPDATE", "Tenant", updated.getId(), "Обновлена карточка арендатора " + updated.getOrganizationName(), ip);
        return ApiResponse.ok("Карточка арендатора обновлена", updated);
    }

    public ApiResponse deleteTenant(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        long id = reqLong(req.getParams(), "id", "ID арендатора обязателен");
        Tenant existing = tenantDao.findById(id)
                .orElseThrow(() -> new ApiException(404, "Арендатор не найден"));
        if ("ARCHIVED".equalsIgnoreCase(existing.getStatus())) {
            throw new ApiException(400, "Арендатор «" + existing.getOrganizationName() + "» находится в архиве и отсутствует в действующем реестре — удаление невозможно");
        }
        try {
            if (!tenantDao.deleteById(id)) {
                throw new ApiException(404, "Арендатор не найден");
            }
        } catch (SQLIntegrityConstraintViolationException ex) {
            throw new ApiException(409, "Нельзя удалить арендатора, с которым связаны договоры, документы, начисления или обращения. Переведите организацию в архив.");
        }
        auditService.record(session, "TENANT_DELETE", "Tenant", id, "Удалён арендатор #" + id, ip);
        return ApiResponse.ok("Арендатор удалён", null);
    }

    public ApiResponse listPremises(ApiRequest req) throws SQLException {
        JsonObject p = req.getParams();
        Integer floor = (p.has("floor") && !p.get("floor").isJsonNull()) ? reqInt(p, "floor", "Некорректный этаж") : null;
        String status = optStr(p, "status", null);
        return ApiResponse.ok(premiseDao.findAll(floor, status));
    }

    public ApiResponse createPremise(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        int floor = reqInt(p, "floor", "Этаж обязателен");
        double areaSqm = reqDouble(p, "areaSqm", "Площадь обязательна");
        double baseRate = reqDouble(p, "baseRatePerSqm", "Ставка за кв.м обязательна");
        double monthly = (p.has("monthlyRate") && !p.get("monthlyRate").isJsonNull())
                ? reqDouble(p, "monthlyRate", "Некорректная месячная ставка")
                : BillingService.roundMoney(areaSqm * baseRate);
        String status = optStr(p, "status", "FREE").toUpperCase();

        if (floor < 1 || floor > 50) throw new ApiException(400, "Этаж должен быть в диапазоне от 1 до 50");
        if (areaSqm <= 0 || areaSqm > MAX_AREA_SQM) throw new ApiException(400, "Площадь помещения должна быть от 0.1 до 100 000 м²");
        validateMoney(baseRate, "Ставка за кв.м", true);
        validateMoney(monthly, "Месячная плата", true);
        if (!PREMISE_STATUSES.contains(status)) throw new ApiException(400, "Недопустимый статус помещения: " + status);

        Premise pr = new Premise();
        pr.setRoomNumber(reqStr(p, "roomNumber", "Номер помещения обязателен"));
        pr.setFloor(floor);
        pr.setAreaSqm(areaSqm);
        pr.setPurpose(reqStr(p, "purpose", "Назначение обязательно"));
        pr.setBaseRatePerSqm(baseRate);
        pr.setMonthlyRate(monthly);
        pr.setStatus(status);

        Premise created = premiseDao.create(pr);
        auditService.record(session, "PREMISE_CREATE", "Premise", created.getId(), "Добавлено помещение №" + created.getRoomNumber(), ip);
        return ApiResponse.ok("Помещение добавлено", created);
    }

    public ApiResponse updatePremise(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long id = reqLong(p, "id", "ID помещения обязателен");
        int version = reqInt(p, "version", "Версия записи обязательна");
        Premise existing = premiseDao.findById(id).orElseThrow(() -> new ApiException(404, "Помещение не найдено"));

        int floor = (p.has("floor") && !p.get("floor").isJsonNull()) ? reqInt(p, "floor", "Некорректный этаж") : existing.getFloor();
        boolean hasArea = p.has("areaSqm") && !p.get("areaSqm").isJsonNull();
        boolean hasBaseRate = p.has("baseRatePerSqm") && !p.get("baseRatePerSqm").isJsonNull();
        boolean hasMonthly = p.has("monthlyRate") && !p.get("monthlyRate").isJsonNull();

        double area = hasArea ? reqDouble(p, "areaSqm", "Некорректная площадь") : existing.getAreaSqm();
        double baseRate = hasBaseRate ? reqDouble(p, "baseRatePerSqm", "Некорректная ставка") : existing.getBaseRatePerSqm();
        double monthly = hasMonthly
                ? reqDouble(p, "monthlyRate", "Некорректная месячная плата")
                : ((hasArea || hasBaseRate) ? BillingService.roundMoney(area * baseRate) : existing.getMonthlyRate());
        String status = optStr(p, "status", existing.getStatus()).toUpperCase();

        if (floor < 1 || floor > 50) throw new ApiException(400, "Этаж должен быть в диапазоне от 1 до 50");
        if (area <= 0 || area > MAX_AREA_SQM) throw new ApiException(400, "Площадь помещения должна быть от 0.1 до 100 000 м²");
        validateMoney(baseRate, "Ставка за кв.м", true);
        validateMoney(monthly, "Месячная плата", true);
        if (!PREMISE_STATUSES.contains(status)) throw new ApiException(400, "Недопустимый статус помещения: " + status);

        if (!"OCCUPIED".equals(status) && contractDao.hasActiveContractForPremise(id, -1L)) {
            throw new ApiException(409, "Нельзя изменить статус помещения №" + existing.getRoomNumber() + ": по нему действует активный договор аренды");
        }

        existing.setRoomNumber(optStr(p, "roomNumber", existing.getRoomNumber()));
        existing.setFloor(floor);
        existing.setAreaSqm(area);
        existing.setPurpose(optStr(p, "purpose", existing.getPurpose()));
        existing.setBaseRatePerSqm(baseRate);
        existing.setMonthlyRate(monthly);
        existing.setStatus(status);
        existing.setVersion(version);

        Premise updated = premiseDao.update(existing);
        auditService.record(session, "PREMISE_UPDATE", "Premise", updated.getId(), "Обновлено помещение №" + updated.getRoomNumber(), ip);
        return ApiResponse.ok("Помещение обновлено", updated);
    }

    public ApiResponse listContracts(ApiRequest req, SessionInfo session) throws SQLException {
        JsonObject p = req.getParams();
        Long tenantId = session.getRole() == Role.TENANT ? requireTenantId(session) : optLong(p, "tenantId");
        String status = optStr(p, "status", null);
        return ApiResponse.ok(contractDao.findAll(tenantId, status));
    }

    public ApiResponse createContract(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long tenantId = reqLong(p, "tenantId", "Выберите арендатора");
        long premiseId = reqLong(p, "premiseId", "Выберите помещение");
        tenantDao.findById(tenantId).orElseThrow(() -> new ApiException(404, "Арендатор не найден"));
        Premise premise = premiseDao.findById(premiseId).orElseThrow(() -> new ApiException(404, "Помещение не найдено"));

        String status = optStr(p, "status", "ACTIVE").toUpperCase();
        if (!CONTRACT_STATUSES.contains(status)) {
            throw new ApiException(400, "Недопустимый статус договора: " + status);
        }
        String startStr = reqStr(p, "startDate", "Дата начала обязательна");
        String endStr = reqStr(p, "endDate", "Дата окончания обязательна");
        validateContractDates(startStr, endStr);

        double monthlyRent = reqDouble(p, "monthlyRent", "Арендная плата обязательна");
        validateMoney(monthlyRent, "Ежемесячная арендная плата", false);

        if ("ACTIVE".equals(status) && !"FREE".equals(premise.getStatus())) {
            throw new ApiException(409, "Помещение №" + premise.getRoomNumber() + " недоступно для аренды (текущий статус: " + premise.getStatus() + ")");
        }

        LeaseContract c = new LeaseContract();
        c.setContractNumber(reqStr(p, "contractNumber", "Номер договора обязателен"));
        c.setTenantId(tenantId);
        c.setPremiseId(premiseId);
        c.setStartDate(startStr);
        c.setEndDate(endStr);
        c.setMonthlyRent(BillingService.roundMoney(monthlyRent));
        c.setPaymentTerms(reqStr(p, "paymentTerms", "Порядок расчётов обязателен"));
        c.setStatus(status);

        LeaseContract created = contractDao.create(c);
        if ("ACTIVE".equals(created.getStatus())) {
            premiseDao.updateStatus(premiseId, "OCCUPIED");
        }
        auditService.record(session, "CONTRACT_CREATE", "LeaseContract", created.getId(), "Оформлен договор " + created.getContractNumber(), ip);
        return ApiResponse.ok("Договор аренды оформлен", created);
    }

    public ApiResponse updateContract(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long id = reqLong(p, "id", "ID договора обязателен");
        int version = reqInt(p, "version", "Версия записи обязательна");
        LeaseContract existing = contractDao.findById(id).orElseThrow(() -> new ApiException(404, "Договор не найден"));
        String prevStatus = existing.getStatus();

        String startStr = optStr(p, "startDate", existing.getStartDate());
        String endStr = optStr(p, "endDate", existing.getEndDate());
        validateContractDates(startStr, endStr);

        double monthlyRent = (p.has("monthlyRent") && !p.get("monthlyRent").isJsonNull())
                ? reqDouble(p, "monthlyRent", "Некорректная арендная плата")
                : existing.getMonthlyRent();
        validateMoney(monthlyRent, "Ежемесячная арендная плата", false);

        String nextStatus = optStr(p, "status", existing.getStatus()).toUpperCase();
        if (!CONTRACT_STATUSES.contains(nextStatus)) {
            throw new ApiException(400, "Недопустимый статус договора: " + nextStatus);
        }

        if ("ACTIVE".equals(nextStatus) && !"ACTIVE".equals(prevStatus)) {
            Premise premise = premiseDao.findById(existing.getPremiseId())
                    .orElseThrow(() -> new ApiException(404, "Помещение по договору не найдено"));
            if (!"FREE".equals(premise.getStatus())) {
                throw new ApiException(409, "Помещение №" + premise.getRoomNumber() + " недоступно для активации договора (текущий статус: " + premise.getStatus() + ")");
            }
        }

        existing.setStartDate(startStr);
        existing.setEndDate(endStr);
        existing.setMonthlyRent(BillingService.roundMoney(monthlyRent));
        existing.setPaymentTerms(optStr(p, "paymentTerms", existing.getPaymentTerms()));
        existing.setStatus(nextStatus);
        existing.setVersion(version);

        LeaseContract updated = contractDao.update(existing);
        if ("ACTIVE".equals(updated.getStatus())) {
            premiseDao.updateStatus(updated.getPremiseId(), "OCCUPIED");
        } else if ("ACTIVE".equals(prevStatus) && !contractDao.hasActiveContractForPremise(updated.getPremiseId(), updated.getId())) {
            premiseDao.updateStatus(updated.getPremiseId(), "FREE");
        }
        auditService.record(session, "CONTRACT_UPDATE", "LeaseContract", updated.getId(), "Обновлён договор " + updated.getContractNumber() + " (" + updated.getStatus() + ")", ip);
        return ApiResponse.ok("Договор обновлён", updated);
    }

    public ApiResponse terminateContract(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long id = reqLong(p, "id", "ID договора обязателен");
        int version = reqInt(p, "version", "Версия записи обязательна");
        LeaseContract existing = contractDao.findById(id).orElseThrow(() -> new ApiException(404, "Договор не найден"));
        if ("TERMINATED".equals(existing.getStatus())) {
            throw new ApiException(400, "Договор " + existing.getContractNumber() + " уже расторгнут");
        }
        existing.setStatus("TERMINATED");
        existing.setVersion(version);
        LeaseContract updated = contractDao.update(existing);
        if (!contractDao.hasActiveContractForPremise(updated.getPremiseId(), updated.getId())) {
            premiseDao.updateStatus(updated.getPremiseId(), "FREE");
        }

        NotificationItem n = new NotificationItem();
        n.setTargetRole("TENANT");
        n.setTenantId(updated.getTenantId());
        n.setNotifType("SYSTEM");
        n.setTitle("Договор " + updated.getContractNumber() + " расторгнут");
        n.setMessage("Статус договора изменён на «Расторгнут», помещение освобождено.");
        notificationDao.create(n);

        auditService.record(session, "CONTRACT_TERMINATE", "LeaseContract", updated.getId(), "Расторгнут договор " + updated.getContractNumber(), ip);
        return ApiResponse.ok("Договор расторгнут", updated);
    }

    public ApiResponse deleteContract(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        long id = reqLong(req.getParams(), "id", "ID договора обязателен");
        LeaseContract existing = contractDao.findById(id)
                .orElseThrow(() -> new ApiException(404, "Договор не найден"));
        try {
            if (!contractDao.deleteById(id)) {
                throw new ApiException(404, "Договор не найден");
            }
        } catch (SQLIntegrityConstraintViolationException ex) {
            throw new ApiException(409, "Нельзя удалить договор, по которому уже сформированы начисления и платежи. Используйте расторжение договора.");
        }
        if ("ACTIVE".equals(existing.getStatus()) && !contractDao.hasActiveContractForPremise(existing.getPremiseId(), -1L)) {
            premiseDao.updateStatus(existing.getPremiseId(), "FREE");
        }
        auditService.record(session, "CONTRACT_DELETE", "LeaseContract", id, "Удалён договор " + existing.getContractNumber(), ip);
        return ApiResponse.ok("Договор удалён", null);
    }

    private Long requireTenantId(SessionInfo session) {
        if (session.getTenantId() == null) {
            throw new ApiException(403, "Учётная запись не привязана к арендатору");
        }
        return session.getTenantId();
    }

    private void validateMoney(double amount, String fieldName, boolean allowZero) {
        if (allowZero ? amount < 0 : amount <= 0) {
            throw new ApiException(400, fieldName + (allowZero ? " не может быть отрицательной" : " должна быть больше нуля"));
        }
        if (amount > MAX_MONEY_AMOUNT) {
            throw new ApiException(400, fieldName + " не должна превышать 1 000 000 000 ₽");
        }
    }

    private void validatePhone(String phone) {
        if (phone == null || !phone.matches("\\+?[\\d\\s\\-()]{7,25}")) {
            throw new ApiException(400, "Некорректный формат телефона (допустимы цифры, +, пробелы, скобки и дефисы)");
        }
        String digits = phone.replaceAll("\\D", "");
        if (digits.length() < 10 || digits.length() > 15) {
            throw new ApiException(400, "Номер телефона должен содержать от 10 до 15 цифр (например, +7 (812) 123-45-67)");
        }
    }

    private void validateContractDates(String startStr, String endStr) {
        try {
            LocalDate start = LocalDate.parse(startStr.trim());
            LocalDate end = LocalDate.parse(endStr.trim());
            int maxYear = LocalDate.now().getYear() + MAX_CONTRACT_YEARS_AHEAD;
            if (start.getYear() < MIN_CONTRACT_YEAR) {
                throw new ApiException(400, "Год начала договора не может быть раньше " + MIN_CONTRACT_YEAR);
            }
            if (end.getYear() > maxYear) {
                throw new ApiException(400, "Год окончания аренды не может превышать " + maxYear + " (максимальный срок — " + MAX_CONTRACT_YEARS_AHEAD + " лет)");
            }
            if (end.isBefore(start)) {
                throw new ApiException(400, "Дата окончания договора не может быть раньше даты начала");
            }
        } catch (DateTimeParseException ex) {
            throw new ApiException(400, "Некорректный формат даты (ожидается ГГГГ-ММ-ДД)");
        }
    }

    public ApiResponse renewContract(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long id = reqLong(p, "id", "ID договора обязателен");
        int version = reqInt(p, "version", "Версия записи обязательна");
        String newEndDate = reqStr(p, "newEndDate", "Новая дата окончания обязательна");

        LeaseContract existing = contractDao.findById(id).orElseThrow(() -> new ApiException(404, "Договор не найден"));
        if ("TERMINATED".equals(existing.getStatus()) || "DRAFT".equals(existing.getStatus())) {
            throw new ApiException(400, "Продление доступно только для действующих или истёкших договоров");
        }
        validateContractDates(existing.getStartDate(), newEndDate);

        LocalDate prevEnd = LocalDate.parse(existing.getEndDate());
        LocalDate nextEnd = LocalDate.parse(newEndDate);
        if (!nextEnd.isAfter(prevEnd)) {
            throw new ApiException(400, "Новая дата окончания (" + newEndDate + ") должна быть позже текущей (" + existing.getEndDate() + ")");
        }

        if ("EXPIRED".equals(existing.getStatus())) {
            Premise premise = premiseDao.findById(existing.getPremiseId())
                    .orElseThrow(() -> new ApiException(404, "Помещение по договору не найдено"));
            if (!"FREE".equals(premise.getStatus()) && contractDao.hasActiveContractForPremise(existing.getPremiseId(), existing.getId())) {
                throw new ApiException(409, "Помещение №" + premise.getRoomNumber() + " уже занято другим действующим договором");
            }
        }

        double monthlyRent = (p.has("monthlyRent") && !p.get("monthlyRent").isJsonNull())
                ? reqDouble(p, "monthlyRent", "Некорректная арендная плата")
                : existing.getMonthlyRent();
        validateMoney(monthlyRent, "Ежемесячная арендная плата", false);

        existing.setEndDate(nextEnd.toString());
        existing.setMonthlyRent(BillingService.roundMoney(monthlyRent));
        if (p.has("paymentTerms") && !p.get("paymentTerms").isJsonNull()) {
            String terms = optStr(p, "paymentTerms", existing.getPaymentTerms());
            if (!terms.isBlank()) {
                existing.setPaymentTerms(terms);
            }
        }
        existing.setStatus("ACTIVE");
        existing.setVersion(version);

        LeaseContract renewed = contractDao.update(existing);
        premiseDao.updateStatus(renewed.getPremiseId(), "OCCUPIED");

        NotificationItem n = new NotificationItem();
        n.setTargetRole("TENANT");
        n.setTenantId(renewed.getTenantId());
        n.setNotifType("SYSTEM");
        n.setTitle("Договор " + renewed.getContractNumber() + " продлён");
        n.setMessage("Срок действия договора продлён до " + renewed.getEndDate() + ".");
        notificationDao.create(n);

        auditService.record(session, "CONTRACT_RENEW", "LeaseContract", renewed.getId(),
                "Продлён договор " + renewed.getContractNumber() + " до " + renewed.getEndDate(), ip);
        return ApiResponse.ok("Договор аренды продлён до " + renewed.getEndDate(), renewed);
    }

    private String normalizeNullable(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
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
