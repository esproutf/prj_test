package ru.sut.malldocs.service;

import ru.sut.malldocs.dao.ChargePaymentDao;
import ru.sut.malldocs.dao.ContractDao;
import ru.sut.malldocs.dao.NotificationDao;
import ru.sut.malldocs.model.LeaseContract;
import ru.sut.malldocs.model.NotificationItem;
import ru.sut.malldocs.util.ServerLogger;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Фоновый сервис актуализации статусов договоров, просрочек и уведомлений об окончании аренды.
 */
public class MaintenanceService {
    private final ContractDao contractDao;
    private final ChargePaymentDao chargePaymentDao;
    private final NotificationDao notificationDao;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "malldocs-maintenance");
        t.setDaemon(true);
        return t;
    });

    public MaintenanceService(ContractDao contractDao, ChargePaymentDao chargePaymentDao, NotificationDao notificationDao) {
        this.contractDao = contractDao;
        this.chargePaymentDao = chargePaymentDao;
        this.notificationDao = notificationDao;
    }

    public void start() {
        scheduler.scheduleAtFixedRate(this::runSafe, 0, 15, TimeUnit.MINUTES);
    }

    public void stop() {
        scheduler.shutdown();
    }

    public void runSafe() {
        try {
            int expired = contractDao.expireOutdatedContracts();
            int overdue = chargePaymentDao.markOverdueCharges();
            int createdNotifs = generateContractExpiryNotifications();
            if (expired > 0 || overdue > 0 || createdNotifs > 0) {
                ServerLogger.info("MaintenanceService",
                        "Актуализация: истекло договоров=" + expired + ", просрочено счетов=" + overdue + ", уведомлений=" + createdNotifs);
            }
        } catch (SQLException ex) {
            ServerLogger.warn("MaintenanceService", "Ошибка фоновой актуализации: " + ex.getMessage());
        }
    }

    private int generateContractExpiryNotifications() throws SQLException {
        List<LeaseContract> activeContracts = contractDao.findAll(null, "ACTIVE");
        LocalDate now = LocalDate.now();
        int created = 0;
        for (LeaseContract c : activeContracts) {
            LocalDate end;
            try {
                end = LocalDate.parse(c.getEndDate());
            } catch (DateTimeParseException ex) {
                continue;
            }
            long days = ChronoUnit.DAYS.between(now, end);
            if (days >= 0 && days <= 45) {
                String staffTitle = "Истекает срок договора " + c.getContractNumber();
                if (!notificationDao.existsByTypeAndTitle("CONTRACT_EXPIRY", staffTitle, "STAFF")) {
                    NotificationItem nStaff = new NotificationItem();
                    nStaff.setTargetRole("STAFF");
                    nStaff.setTenantId(c.getTenantId());
                    nStaff.setNotifType("CONTRACT_EXPIRY");
                    nStaff.setTitle(staffTitle);
                    nStaff.setMessage("Срок действия договора с " + c.getTenantName() + " истекает " + c.getEndDate() + ".");
                    notificationDao.create(nStaff);
                    created++;
                }

                String tenantTitle = "Скорое окончание договора " + c.getContractNumber();
                if (!notificationDao.existsByTypeAndTitle("CONTRACT_EXPIRY", tenantTitle, "TENANT")) {
                    NotificationItem nTenant = new NotificationItem();
                    nTenant.setTargetRole("TENANT");
                    nTenant.setTenantId(c.getTenantId());
                    nTenant.setNotifType("CONTRACT_EXPIRY");
                    nTenant.setTitle(tenantTitle);
                    nTenant.setMessage("Срок действия вашего договора аренды истекает " + c.getEndDate() + ". Обратитесь к администрации для продления.");
                    notificationDao.create(nTenant);
                    created++;
                }
            }
        }
        return created;
    }
}
