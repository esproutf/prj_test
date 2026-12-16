package ru.sut.malldocs.dao;

import ru.sut.malldocs.model.Role;
import ru.sut.malldocs.model.Ticket;
import ru.sut.malldocs.model.TicketComment;
import ru.sut.malldocs.model.User;
import ru.sut.malldocs.util.PasswordUtil;
import ru.sut.malldocs.util.ServerLogger;

import java.sql.SQLException;
import java.util.Optional;

/**
 * Инициализатор начальных учётных записей и демонстрационных обращений при первом запуске сервера.
 */
public final class DataInitializer {
    private DataInitializer() {
    }

    public static void ensureDefaultUsers(UserDao userDao) {
        ensureDefaultData(userDao, null, null);
    }

    public static void ensureDefaultData(UserDao userDao, TenantDao tenantDao, TicketDao ticketDao) {
        try {
            if (userDao.countAll() == 0) {
                createUser(userDao, "admin", "admin123", "Администратор Системы", Role.ADMIN, null);
                createUser(userDao, "staff", "staff123", "Кузнецова Анна Павловна", Role.STAFF, null);

                boolean hasTenant1 = tenantDao == null || tenantDao.findById(1L).isPresent();
                boolean hasTenant2 = tenantDao == null || tenantDao.findById(2L).isPresent();

                if (hasTenant1) {
                    createUser(userDao, "tenant_style", "tenant123", "Соколова Мария (Стиль Маркет)", Role.TENANT, 1L);
                }
                if (hasTenant2) {
                    createUser(userDao, "tenant_coffee", "tenant123", "Волков Дмитрий (Северная Кофейня)", Role.TENANT, 2L);
                }
                ServerLogger.info("DataInitializer", "Созданы начальные учётные записи (admin, staff, tenant_style, tenant_coffee)");
            }

            if (ticketDao != null && tenantDao != null && ticketDao.countAll() == 0) {
                Optional<User> staffOpt = userDao.findByLogin("staff");
                Optional<User> styleOpt = userDao.findByLogin("tenant_style");
                Optional<User> coffeeOpt = userDao.findByLogin("tenant_coffee");

                if (staffOpt.isPresent() && styleOpt.isPresent() && tenantDao.findById(1L).isPresent()) {
                    Ticket t1 = new Ticket();
                    t1.setTenantId(1L);
                    t1.setCreatedByUserId(styleOpt.get().getId());
                    t1.setAssignedStaffId(staffOpt.get().getId());
                    t1.setSubject("Согласование монтажа новой вывески");
                    t1.setDescription("Просим согласовать макет светового короба над входом в павильон 101 согласно дизайн-коду ТРЦ.");
                    t1.setPriority("MEDIUM");
                    t1.setStatus("IN_PROGRESS");
                    Ticket created1 = ticketDao.create(t1);

                    TicketComment c1 = new TicketComment();
                    c1.setTicketId(created1.getId());
                    c1.setAuthorUserId(styleOpt.get().getId());
                    c1.setAuthorName(styleOpt.get().getFullName());
                    c1.setAuthorRole(Role.TENANT.name());
                    c1.setMessage("Приложили обновлённый макет в раздел документов.");
                    ticketDao.addComment(c1);

                    TicketComment c2 = new TicketComment();
                    c2.setTicketId(created1.getId());
                    c2.setAuthorUserId(staffOpt.get().getId());
                    c2.setAuthorName(staffOpt.get().getFullName());
                    c2.setAuthorRole(Role.STAFF.name());
                    c2.setMessage("Заявка принята в работу, передана главному архитектору ТРЦ.");
                    ticketDao.addComment(c2);
                }

                if (staffOpt.isPresent() && coffeeOpt.isPresent() && tenantDao.findById(2L).isPresent()) {
                    Ticket t2 = new Ticket();
                    t2.setTenantId(2L);
                    t2.setCreatedByUserId(coffeeOpt.get().getId());
                    t2.setAssignedStaffId(staffOpt.get().getId());
                    t2.setSubject("Проверка вытяжной вентиляции на кухне");
                    t2.setDescription("Снизилась тяга в вытяжном зонте над кофе-баром, требуется осмотр инженерной службы.");
                    t2.setPriority("HIGH");
                    t2.setStatus("OPEN");
                    ticketDao.create(t2);
                }
            }
        } catch (SQLException ex) {
            ServerLogger.error("DataInitializer", "Не удалось инициализировать начальные данные", ex);
        }
    }

    private static void createUser(UserDao dao, String login, String rawPassword, String fullName, Role role, Long tenantId) throws SQLException {
        User u = new User();
        u.setLogin(login);
        u.setPasswordHash(PasswordUtil.hashPassword(rawPassword));
        u.setFullName(fullName);
        u.setRole(role);
        u.setTenantId(tenantId);
        u.setBlocked(false);
        dao.create(u);
    }
}