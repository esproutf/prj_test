package ru.sut.malldocs.service;

import ru.sut.malldocs.dao.AuditLogDao;
import ru.sut.malldocs.model.AuditLog;
import ru.sut.malldocs.model.SessionInfo;
import ru.sut.malldocs.util.ServerEventListener;

import java.sql.SQLException;

/**
 * Сервис регистрации действий пользователей в журнале аудита.
 */
public class AuditService {
    private final AuditLogDao auditLogDao;
    private final ServerEventListener listener;

    public AuditService(AuditLogDao auditLogDao) {
        this(auditLogDao, ServerEventListener.NOOP);
    }

    public AuditService(AuditLogDao auditLogDao, ServerEventListener listener) {
        this.auditLogDao = auditLogDao;
        this.listener = listener != null ? listener : ServerEventListener.NOOP;
    }

    public void record(SessionInfo session, String action, String entityType, Long entityId, String details, String ipAddress) {
        AuditLog log = new AuditLog();
        if (session != null) {
            log.setUserId(session.getUserId());
            log.setUserLogin(session.getLogin());
            log.setUserRole(session.getRole().name());
        } else {
            log.setUserLogin("anonymous");
            log.setUserRole("GUEST");
        }
        log.setAction(action);
        log.setEntityType(entityType);
        log.setEntityId(entityId);
        log.setDetails(details);
        log.setIpAddress(ipAddress);
        try {
            auditLogDao.append(log);
        } catch (SQLException ex) {
            listener.onWarn("AuditService", "Не удалось записать событие аудита: " + ex.getMessage());
        }
    }
}