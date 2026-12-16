package ru.sut.malldocs.service;

import ru.sut.malldocs.dao.*;
import ru.sut.malldocs.model.*;
import ru.sut.malldocs.util.OptimisticLockException;

import java.sql.SQLDataException;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Сервис операционной деятельности ТРЦ: арендаторы, помещения, договоры аренды и сводка (слой Model).
 */
public class MallOperationsService {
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

    public MallOperationsService(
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

    public Map<String, Object> dashboardSummary(SessionInfo session) throws ModelException {
        boolean isTenant = session.getRole() == Role.TENANT;
        Long tenantFilter = isTenant ? requireTenantId(session) : null;
        try {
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
            return summary;
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public List<Tenant> listTenants(String search, String category, String status) throws ModelException {
        try {
            return tenantDao.findAll(search, category, status);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public Tenant createTenant(
            SessionInfo session, String organizationName, String inn, String kppRaw,
            String contactPerson, String phone, String email, String businessCategory,
            String statusRaw, String ip
    ) throws ModelException {
        if (!inn.matches("\\d{10}|\\d{12}")) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "ИНН должен содержать 10 цифр (юр. лицо) или 12 цифр (ИП)");
        }
        String kpp = normalizeNullable(kppRaw);
        if (kpp != null && !kpp.matches("\\d{9}")) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "КПП должен содержать 9 цифр");
        }
        validatePhone(phone);

        String status = (statusRaw != null ? statusRaw : "ACTIVE").toUpperCase();
        if (!TENANT_STATUSES.contains(status)) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Недопустимый статус арендатора: " + status);
        }

        Tenant t = new Tenant();
        t.setOrganizationName(organizationName);
        t.setInn(inn);
        t.setKpp(kpp);
        t.setContactPerson(contactPerson);
        t.setPhone(phone);
        t.setEmail(email);
        t.setBusinessCategory(businessCategory);
        t.setStatus(status);

        try {
            Tenant created = tenantDao.create(t);
            auditService.record(session, "TENANT_CREATE", "Tenant", created.getId(), "Добавлен арендатор " + created.getOrganizationName(), ip);
            return created;
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public Tenant updateTenant(
            SessionInfo session, long id, int version, String organizationName, String innOpt,
            boolean hasKpp, String kppOpt, String contactPerson, String phoneOpt,
            String email, String businessCategory, String statusOpt, String ip
    ) throws ModelException {
        try {
            Tenant existing = tenantDao.findById(id)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Арендатор не найден"));

            String inn = innOpt != null ? innOpt : existing.getInn();
            if (!inn.matches("\\d{10}|\\d{12}")) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "ИНН должен содержать 10 или 12 цифр");
            }
            String kpp = hasKpp ? normalizeNullable(kppOpt) : existing.getKpp();
            if (kpp != null && !kpp.matches("\\d{9}")) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "КПП должен содержать 9 цифр");
            }
            String phone = phoneOpt != null ? phoneOpt : existing.getPhone();
            validatePhone(phone);

            String status = (statusOpt != null ? statusOpt : existing.getStatus()).toUpperCase();
            if (!TENANT_STATUSES.contains(status)) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Недопустимый статус арендатора: " + status);
            }

            if (organizationName != null) existing.setOrganizationName(organizationName);
            existing.setInn(inn);
            existing.setKpp(kpp);
            if (contactPerson != null) existing.setContactPerson(contactPerson);
            existing.setPhone(phone);
            if (email != null) existing.setEmail(email);
            if (businessCategory != null) existing.setBusinessCategory(businessCategory);
            existing.setStatus(status);
            existing.setVersion(version);

            Tenant updated = tenantDao.update(existing);
            auditService.record(session, "TENANT_UPDATE", "Tenant", updated.getId(), "Обновлена карточка арендатора " + updated.getOrganizationName(), ip);
            return updated;
        } catch (OptimisticLockException ex) {
            throw new ModelException(ModelException.Reason.OPTIMISTIC_LOCK, ex.getMessage());
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public void deleteTenant(SessionInfo session, long id, String ip) throws ModelException {
        try {
            Tenant existing = tenantDao.findById(id)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Арендатор не найден"));
            if ("ARCHIVED".equalsIgnoreCase(existing.getStatus())) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST,
                        "Арендатор «" + existing.getOrganizationName() + "» находится в архиве и отсутствует в действующем реестре — удаление невозможно");
            }
            if (!tenantDao.deleteById(id)) {
                throw new ModelException(ModelException.Reason.NOT_FOUND, "Арендатор не найден");
            }
            auditService.record(session, "TENANT_DELETE", "Tenant", id, "Удалён арендатор #" + id, ip);
        } catch (SQLIntegrityConstraintViolationException ex) {
            throw new ModelException(ModelException.Reason.CONFLICT,
                    "Нельзя удалить арендатора, с которым связаны договоры, документы, начисления или обращения. Переведите организацию в архив.");
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public List<Premise> listPremises(Integer floor, String status) throws ModelException {
        try {
            return premiseDao.findAll(floor, status);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public Premise createPremise(
            SessionInfo session, String roomNumber, int floor, double areaSqm,
            String purpose, double baseRate, Double monthlyRateOpt, String statusRaw, String ip
    ) throws ModelException {
        double monthly = monthlyRateOpt != null ? monthlyRateOpt : BillingService.roundMoney(areaSqm * baseRate);
        String status = (statusRaw != null ? statusRaw : "FREE").toUpperCase();

        if (floor < 1 || floor > 50) throw new ModelException(ModelException.Reason.BAD_REQUEST, "Этаж должен быть в диапазоне от 1 до 50");
        if (areaSqm <= 0 || areaSqm > MAX_AREA_SQM) throw new ModelException(ModelException.Reason.BAD_REQUEST, "Площадь помещения должна быть от 0.1 до 100 000 м²");
        validateMoney(baseRate, "Ставка за кв.м", true);
        validateMoney(monthly, "Месячная плата", true);
        if (!PREMISE_STATUSES.contains(status)) throw new ModelException(ModelException.Reason.BAD_REQUEST, "Недопустимый статус помещения: " + status);

        Premise pr = new Premise();
        pr.setRoomNumber(roomNumber);
        pr.setFloor(floor);
        pr.setAreaSqm(areaSqm);
        pr.setPurpose(purpose);
        pr.setBaseRatePerSqm(baseRate);
        pr.setMonthlyRate(monthly);
        pr.setStatus(status);

        try {
            Premise created = premiseDao.create(pr);
            auditService.record(session, "PREMISE_CREATE", "Premise", created.getId(), "Добавлено помещение №" + created.getRoomNumber(), ip);
            return created;
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public Premise updatePremise(
            SessionInfo session, long id, int version, String roomNumberOpt, Integer floorOpt,
            Double areaOpt, String purposeOpt, Double baseRateOpt, Double monthlyOpt,
            String statusOpt, String ip
    ) throws ModelException {
        try {
            Premise existing = premiseDao.findById(id)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Помещение не найдено"));

            int floor = floorOpt != null ? floorOpt : existing.getFloor();
            double area = areaOpt != null ? areaOpt : existing.getAreaSqm();
            double baseRate = baseRateOpt != null ? baseRateOpt : existing.getBaseRatePerSqm();
            double monthly = monthlyOpt != null
                    ? monthlyOpt
                    : ((areaOpt != null || baseRateOpt != null) ? BillingService.roundMoney(area * baseRate) : existing.getMonthlyRate());
            String status = (statusOpt != null ? statusOpt : existing.getStatus()).toUpperCase();

            if (floor < 1 || floor > 50) throw new ModelException(ModelException.Reason.BAD_REQUEST, "Этаж должен быть в диапазоне от 1 до 50");
            if (area <= 0 || area > MAX_AREA_SQM) throw new ModelException(ModelException.Reason.BAD_REQUEST, "Площадь помещения должна быть от 0.1 до 100 000 м²");
            validateMoney(baseRate, "Ставка за кв.м", true);
            validateMoney(monthly, "Месячная плата", true);
            if (!PREMISE_STATUSES.contains(status)) throw new ModelException(ModelException.Reason.BAD_REQUEST, "Недопустимый статус помещения: " + status);

            if (!"OCCUPIED".equals(status) && contractDao.hasActiveContractForPremise(id, -1L)) {
                throw new ModelException(ModelException.Reason.CONFLICT,
                        "Нельзя изменить статус помещения №" + existing.getRoomNumber() + ": по нему действует активный договор аренды");
            }

            if (roomNumberOpt != null) existing.setRoomNumber(roomNumberOpt);
            existing.setFloor(floor);
            existing.setAreaSqm(area);
            if (purposeOpt != null) existing.setPurpose(purposeOpt);
            existing.setBaseRatePerSqm(baseRate);
            existing.setMonthlyRate(monthly);
            existing.setStatus(status);
            existing.setVersion(version);

            Premise updated = premiseDao.update(existing);
            auditService.record(session, "PREMISE_UPDATE", "Premise", updated.getId(), "Обновлено помещение №" + updated.getRoomNumber(), ip);
            return updated;
        } catch (OptimisticLockException ex) {
            throw new ModelException(ModelException.Reason.OPTIMISTIC_LOCK, ex.getMessage());
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public List<LeaseContract> listContracts(SessionInfo session, Long tenantIdParam, String status) throws ModelException {
        Long tenantId = session.getRole() == Role.TENANT ? requireTenantId(session) : tenantIdParam;
        try {
            return contractDao.findAll(tenantId, status);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public LeaseContract createContract(
            SessionInfo session, String contractNumber, long tenantId, long premiseId,
            String startDate, String endDate, double monthlyRent, String paymentTerms,
            String statusRaw, String ip
    ) throws ModelException {
        try {
            tenantDao.findById(tenantId).orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Арендатор не найден"));
            Premise premise = premiseDao.findById(premiseId)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Помещение не найдено"));

            String status = (statusRaw != null ? statusRaw : "ACTIVE").toUpperCase();
            if (!CONTRACT_STATUSES.contains(status)) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Недопустимый статус договора: " + status);
            }
            validateContractDates(startDate, endDate);
            validateMoney(monthlyRent, "Ежемесячная арендная плата", false);

            if ("ACTIVE".equals(status) && !"FREE".equals(premise.getStatus())) {
                throw new ModelException(ModelException.Reason.CONFLICT,
                        "Помещение №" + premise.getRoomNumber() + " недоступно для аренды (текущий статус: " + premise.getStatus() + ")");
            }

            LeaseContract c = new LeaseContract();
            c.setContractNumber(contractNumber);
            c.setTenantId(tenantId);
            c.setPremiseId(premiseId);
            c.setStartDate(startDate);
            c.setEndDate(endDate);
            c.setMonthlyRent(BillingService.roundMoney(monthlyRent));
            c.setPaymentTerms(paymentTerms);
            c.setStatus(status);

            LeaseContract created = contractDao.create(c);
            if ("ACTIVE".equals(created.getStatus())) {
                premiseDao.updateStatus(premiseId, "OCCUPIED");
            }
            auditService.record(session, "CONTRACT_CREATE", "LeaseContract", created.getId(), "Оформлен договор " + created.getContractNumber(), ip);
            return created;
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public LeaseContract updateContract(
            SessionInfo session, long id, int version, String startOpt, String endOpt,
            Double rentOpt, String termsOpt, String statusOpt, String ip
    ) throws ModelException {
        try {
            LeaseContract existing = contractDao.findById(id)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Договор не найден"));
            String prevStatus = existing.getStatus();

            String startStr = startOpt != null ? startOpt : existing.getStartDate();
            String endStr = endOpt != null ? endOpt : existing.getEndDate();
            validateContractDates(startStr, endStr);

            double monthlyRent = rentOpt != null ? rentOpt : existing.getMonthlyRent();
            validateMoney(monthlyRent, "Ежемесячная арендная плата", false);

            String nextStatus = (statusOpt != null ? statusOpt : existing.getStatus()).toUpperCase();
            if (!CONTRACT_STATUSES.contains(nextStatus)) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Недопустимый статус договора: " + nextStatus);
            }

            if ("ACTIVE".equals(nextStatus) && !"ACTIVE".equals(prevStatus)) {
                Premise premise = premiseDao.findById(existing.getPremiseId())
                        .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Помещение по договору не найдено"));
                if (!"FREE".equals(premise.getStatus())) {
                    throw new ModelException(ModelException.Reason.CONFLICT,
                            "Помещение №" + premise.getRoomNumber() + " недоступно для активации договора (текущий статус: " + premise.getStatus() + ")");
                }
            }

            existing.setStartDate(startStr);
            existing.setEndDate(endStr);
            existing.setMonthlyRent(BillingService.roundMoney(monthlyRent));
            if (termsOpt != null) existing.setPaymentTerms(termsOpt);
            existing.setStatus(nextStatus);
            existing.setVersion(version);

            LeaseContract updated = contractDao.update(existing);
            if ("ACTIVE".equals(updated.getStatus())) {
                premiseDao.updateStatus(updated.getPremiseId(), "OCCUPIED");
            } else if ("ACTIVE".equals(prevStatus) && !contractDao.hasActiveContractForPremise(updated.getPremiseId(), updated.getId())) {
                premiseDao.updateStatus(updated.getPremiseId(), "FREE");
            }
            auditService.record(session, "CONTRACT_UPDATE", "LeaseContract", updated.getId(),
                    "Обновлён договор " + updated.getContractNumber() + " (" + updated.getStatus() + ")", ip);
            return updated;
        } catch (OptimisticLockException ex) {
            throw new ModelException(ModelException.Reason.OPTIMISTIC_LOCK, ex.getMessage());
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public LeaseContract renewContract(
            SessionInfo session, long id, int version, String newEndDate,
            Double rentOpt, String termsOpt, String ip
    ) throws ModelException {
        try {
            LeaseContract existing = contractDao.findById(id)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Договор не найден"));
            if ("TERMINATED".equals(existing.getStatus()) || "DRAFT".equals(existing.getStatus())) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Продление доступно только для действующих или истёкших договоров");
            }
            validateContractDates(existing.getStartDate(), newEndDate);

            LocalDate prevEnd = LocalDate.parse(existing.getEndDate());
            LocalDate nextEnd = LocalDate.parse(newEndDate);
            if (!nextEnd.isAfter(prevEnd)) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST,
                        "Новая дата окончания (" + newEndDate + ") должна быть позже текущей (" + existing.getEndDate() + ")");
            }

            if ("EXPIRED".equals(existing.getStatus())) {
                Premise premise = premiseDao.findById(existing.getPremiseId())
                        .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Помещение по договору не найдено"));
                if (!"FREE".equals(premise.getStatus()) && contractDao.hasActiveContractForPremise(existing.getPremiseId(), existing.getId())) {
                    throw new ModelException(ModelException.Reason.CONFLICT,
                            "Помещение №" + premise.getRoomNumber() + " уже занято другим действующим договором");
                }
            }

            double monthlyRent = rentOpt != null ? rentOpt : existing.getMonthlyRent();
            validateMoney(monthlyRent, "Ежемесячная арендная плата", false);

            existing.setEndDate(nextEnd.toString());
            existing.setMonthlyRent(BillingService.roundMoney(monthlyRent));
            if (termsOpt != null && !termsOpt.isBlank()) {
                existing.setPaymentTerms(termsOpt);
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
            return renewed;
        } catch (OptimisticLockException ex) {
            throw new ModelException(ModelException.Reason.OPTIMISTIC_LOCK, ex.getMessage());
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public LeaseContract terminateContract(SessionInfo session, long id, int version, String ip) throws ModelException {
        try {
            LeaseContract existing = contractDao.findById(id)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Договор не найден"));
            if ("TERMINATED".equals(existing.getStatus())) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Договор " + existing.getContractNumber() + " уже расторгнут");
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
            return updated;
        } catch (OptimisticLockException ex) {
            throw new ModelException(ModelException.Reason.OPTIMISTIC_LOCK, ex.getMessage());
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public void deleteContract(SessionInfo session, long id, String ip) throws ModelException {
        try {
            LeaseContract existing = contractDao.findById(id)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Договор не найден"));
            if (!contractDao.deleteById(id)) {
                throw new ModelException(ModelException.Reason.NOT_FOUND, "Договор не найден");
            }
            if ("ACTIVE".equals(existing.getStatus()) && !contractDao.hasActiveContractForPremise(existing.getPremiseId(), -1L)) {
                premiseDao.updateStatus(existing.getPremiseId(), "FREE");
            }
            auditService.record(session, "CONTRACT_DELETE", "LeaseContract", id, "Удалён договор " + existing.getContractNumber(), ip);
        } catch (SQLIntegrityConstraintViolationException ex) {
            throw new ModelException(ModelException.Reason.CONFLICT,
                    "Нельзя удалить договор, по которому уже сформированы начисления и платежи. Используйте расторжение договора.");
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

    private void validateMoney(double amount, String fieldName, boolean allowZero) throws ModelException {
        if (allowZero ? amount < 0 : amount <= 0) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, fieldName + (allowZero ? " не может быть отрицательной" : " должна быть больше нуля"));
        }
        if (amount > MAX_MONEY_AMOUNT) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, fieldName + " не должна превышать 1 000 000 000 ₽");
        }
    }

    private void validatePhone(String phone) throws ModelException {
        if (phone == null || !phone.matches("\\+?[\\d\\s\\-()]{7,25}")) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Некорректный формат телефона (допустимы цифры, +, пробелы, скобки и дефисы)");
        }
        String digits = phone.replaceAll("\\D", "");
        if (digits.length() < 10 || digits.length() > 15) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Номер телефона должен содержать от 10 до 15 цифр (например, +7 (812) 123-45-67)");
        }
    }

    private void validateContractDates(String startStr, String endStr) throws ModelException {
        try {
            LocalDate start = LocalDate.parse(startStr.trim());
            LocalDate end = LocalDate.parse(endStr.trim());
            int maxYear = LocalDate.now().getYear() + MAX_CONTRACT_YEARS_AHEAD;
            if (start.getYear() < MIN_CONTRACT_YEAR) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Год начала договора не может быть раньше " + MIN_CONTRACT_YEAR);
            }
            if (end.getYear() > maxYear) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Год окончания аренды не может превышать " + maxYear + " (максимальный срок — " + MAX_CONTRACT_YEARS_AHEAD + " лет)");
            }
            if (end.isBefore(start)) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Дата окончания договора не может быть раньше даты начала");
            }
        } catch (DateTimeParseException ex) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Некорректный формат даты (ожидается ГГГГ-ММ-ДД)");
        }
    }

    private String normalizeNullable(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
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