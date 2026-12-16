package ru.sut.malldocs;

import org.junit.jupiter.api.Test;
import ru.sut.malldocs.config.ServerConfig;
import ru.sut.malldocs.controller.*;
import ru.sut.malldocs.dao.*;
import ru.sut.malldocs.model.Role;
import ru.sut.malldocs.model.SessionInfo;
import ru.sut.malldocs.model.User;
import ru.sut.malldocs.service.*;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;
import ru.sut.malldocs.view.ResponseView;

import static org.junit.jupiter.api.Assertions.*;

class CommandRouterTest {

    private CommandRouter createRouter(SessionService sessionService) {
        ServerConfig cfg = ServerConfig.fromEnvironment(null);
        DatabaseManager db = new DatabaseManager(cfg);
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

        AuditService auditService = new AuditService(auditLogDao);
        FileStorageService fileStorageService = new FileStorageService(cfg);
        ReportService reportService = new ReportService();
        BackupService backupService = new BackupService(
                cfg, db, directoryDao, tenantDao, userDao, premiseDao, contractDao, documentDao, chargePaymentDao, ticketDao
        );
        ResponseView responseView = new ResponseView();

        return new CommandRouter(
                sessionService,
                new AuthController(new AuthService(userDao, sessionService, auditService, cfg), responseView),
                new AdminController(new AdminService(userDao, tenantDao, directoryDao, auditLogDao, auditService, backupService, sessionService, reportService), responseView),
                new MallOperationsController(new MallOperationsService(tenantDao, premiseDao, contractDao, chargePaymentDao, ticketDao, documentDao, notificationDao, auditService), responseView),
                new DocumentController(new DocumentService(documentDao, tenantDao, contractDao, fileStorageService, notificationDao, auditService), responseView),
                new BillingTicketController(new BillingTicketService(chargePaymentDao, contractDao, tenantDao, premiseDao, ticketDao, notificationDao, new BillingService(), reportService, auditService), responseView),
                responseView
        );
    }

    @Test
    void pingWorksWithoutAuthAndProtectedCommandsRequireSessionAndRole() {
        SessionService sessionService = new SessionService();
        CommandRouter router = createRouter(sessionService);

        ApiRequest pingReq = new ApiRequest();
        pingReq.setCommand("PING");
        ApiResponse pingResp = router.dispatch(pingReq, "127.0.0.1");
        assertEquals(200, pingResp.getCode());

        ApiRequest unauthReq = new ApiRequest();
        unauthReq.setCommand("USER_LIST");
        ApiResponse unauthResp = router.dispatch(unauthReq, "127.0.0.1");
        assertEquals(401, unauthResp.getCode());

        User tenantUser = new User();
        tenantUser.setId(99L);
        tenantUser.setLogin("tenant_test");
        tenantUser.setFullName("Тест Арендатор");
        tenantUser.setRole(Role.TENANT);
        tenantUser.setTenantId(1L);
        SessionInfo session = sessionService.createSession(tenantUser);

        ApiRequest forbiddenReq = new ApiRequest();
        forbiddenReq.setCommand("USER_LIST");
        forbiddenReq.setToken(session.getToken());
        ApiResponse forbiddenResp = router.dispatch(forbiddenReq, "127.0.0.1");
        assertEquals(403, forbiddenResp.getCode());
    }
}
