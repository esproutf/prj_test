package ru.sut.malldocs;

import ru.sut.malldocs.config.ServerConfig;
import ru.sut.malldocs.controller.*;
import ru.sut.malldocs.dao.*;
import ru.sut.malldocs.network.TcpJsonServer;
import ru.sut.malldocs.service.*;
import ru.sut.malldocs.util.ServerLogger;
import ru.sut.malldocs.view.ResponseView;

import java.io.IOException;

/**
 * Точка входа серверного приложения «Торгово-развлекательный центр.
 * Электронное хранилище документации и работа с арендаторами».
 */
public class ServerApplication {
    public static void main(String[] args) {
        ServerConfig config = ServerConfig.fromEnvironment(args);
        DatabaseManager db = new DatabaseManager(config);

        boolean dbReady = db.testConnection();
        if (!dbReady) {
            ServerLogger.warn("ServerApplication", "Предупреждение: БД ещё не доступна. Убедитесь, что MySQL/MariaDB (XAMPP) запущена и выполнена схема sql/schema.sql.");
        }

        // DAO-слой (Model)
        UserDao userDao = new UserDao(db);
        DirectoryDao directoryDao = new DirectoryDao(db);
        TenantDao tenantDao = new TenantDao(db);
        PremiseDao premiseDao = new PremiseDao(db);
        ContractDao contractDao = new ContractDao(db);
        DocumentDao documentDao = new DocumentDao(db);
        ChargePaymentDao chargePaymentDao = new ChargePaymentDao(db);
        TicketDao ticketDao = new TicketDao(db);
        AuditLogDao auditLogDao = new AuditLogDao(db);
        NotificationDao notificationDao = new NotificationDao(db);

        if (dbReady) {
            DataInitializer.ensureDefaultData(userDao, tenantDao, ticketDao);
        }

        // Сервисы бизнес-логики (Model)
        SessionService sessionService = new SessionService();
        AuditService auditService = new AuditService(auditLogDao);
        FileStorageService fileStorageService = new FileStorageService(config);
        BillingService billingService = new BillingService();
        ReportService reportService = new ReportService();
        BackupService backupService = new BackupService(
                config, db, directoryDao, tenantDao, userDao, premiseDao, contractDao, documentDao, chargePaymentDao, ticketDao
        );
        MaintenanceService maintenanceService = new MaintenanceService(contractDao, chargePaymentDao, notificationDao);
        if (dbReady) {
            maintenanceService.start();
        }

        AuthService authService = new AuthService(userDao, sessionService, auditService, config);
        AdminService adminService = new AdminService(
                userDao, tenantDao, directoryDao, auditLogDao, auditService, backupService, sessionService, reportService
        );
        MallOperationsService mallOperationsService = new MallOperationsService(
                tenantDao, premiseDao, contractDao, chargePaymentDao, ticketDao, documentDao, notificationDao, auditService
        );
        DocumentService documentService = new DocumentService(
                documentDao, tenantDao, contractDao, fileStorageService, notificationDao, auditService
        );
        BillingTicketService billingTicketService = new BillingTicketService(
                chargePaymentDao, contractDao, tenantDao, premiseDao, ticketDao, notificationDao, billingService, reportService, auditService
        );

        // Представление (View)
        ResponseView responseView = new ResponseView();

        // Контроллеры (Controller)
        AuthController authController = new AuthController(authService, responseView);
        AdminController adminController = new AdminController(adminService, responseView);
        MallOperationsController mallOperationsController = new MallOperationsController(mallOperationsService, responseView);
        DocumentController documentController = new DocumentController(documentService, responseView);
        BillingTicketController billingTicketController = new BillingTicketController(billingTicketService, responseView);

        CommandRouter router = new CommandRouter(
                sessionService,
                authController,
                adminController,
                mallOperationsController,
                documentController,
                billingTicketController,
                responseView
        );

        TcpJsonServer server = new TcpJsonServer(config, router);
        try {
            server.start();
        } catch (IOException ex) {
            maintenanceService.stop();
            ServerLogger.error("ServerApplication", "Критическая ошибка запуска TCP-сервера", ex);
            System.exit(1);
        }
    }
}
