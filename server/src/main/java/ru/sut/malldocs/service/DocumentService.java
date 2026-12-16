package ru.sut.malldocs.service;

import ru.sut.malldocs.dao.ContractDao;
import ru.sut.malldocs.dao.DocumentDao;
import ru.sut.malldocs.dao.NotificationDao;
import ru.sut.malldocs.dao.TenantDao;
import ru.sut.malldocs.model.*;
import ru.sut.malldocs.util.ApiException;
import ru.sut.malldocs.util.OptimisticLockException;

import java.sql.SQLDataException;
import java.sql.SQLException;
import java.util.List;

/**
 * Сервис электронного хранилища документации и версионирования (слой Model).
 */
public class DocumentService {
    public record DownloadChunkData(
            DocumentRecord document,
            DocumentVersion version,
            FileStorageService.DownloadChunkResult chunk
    ) {
    }

    private final DocumentDao documentDao;
    private final TenantDao tenantDao;
    private final ContractDao contractDao;
    private final FileStorageService fileStorageService;
    private final NotificationDao notificationDao;
    private final AuditService auditService;

    public DocumentService(
            DocumentDao documentDao,
            TenantDao tenantDao,
            ContractDao contractDao,
            FileStorageService fileStorageService,
            NotificationDao notificationDao,
            AuditService auditService
    ) {
        this.documentDao = documentDao;
        this.tenantDao = tenantDao;
        this.contractDao = contractDao;
        this.fileStorageService = fileStorageService;
        this.notificationDao = notificationDao;
        this.auditService = auditService;
    }

    public List<DocumentRecord> listDocuments(
            SessionInfo session, Long tenantIdParam, String docType,
            String contractNumber, String dateFrom, String dateTo, String search
    ) throws ModelException {
        Long tenantId = session.getRole() == Role.TENANT ? requireTenantId(session) : tenantIdParam;
        try {
            return documentDao.findAll(tenantId, docType, contractNumber, dateFrom, dateTo, search);
        } catch (ApiException ex) {
            throw mapApi(ex);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public List<DocumentVersion> listVersions(SessionInfo session, long documentId) throws ModelException {
        try {
            DocumentRecord doc = documentDao.findById(documentId)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Документ не найден"));
            if (session.getRole() == Role.TENANT && doc.getTenantId() != requireTenantId(session)) {
                throw new ModelException(ModelException.Reason.FORBIDDEN, "Доступ к чужому документу запрещён");
            }
            return documentDao.findVersions(documentId);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public String initUpload(
            SessionInfo session, String fileName, String mimeType, long totalSize, int totalChunks,
            String docType, String title, Long tenantIdParam, Long contractId,
            Long existingDocumentId, String comment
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
                tenantDao.findById(tenantId)
                        .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Арендатор не найден"));
            }

            if (existingDocumentId != null) {
                DocumentRecord existing = documentDao.findById(existingDocumentId)
                        .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Документ для новой версии не найден"));
                if (session.getRole() == Role.TENANT) {
                    if (existing.getTenantId() != tenantId) {
                        throw new ModelException(ModelException.Reason.FORBIDDEN, "Нельзя загружать версию чужого документа");
                    }
                    if (existing.getUploadedBy() != session.getUserId()) {
                        throw new ModelException(ModelException.Reason.FORBIDDEN,
                                "Нельзя загружать новую версию документа, размещённого администрацией ТРЦ");
                    }
                }
                tenantId = existing.getTenantId();
            }

            if (contractId != null) {
                LeaseContract contract = contractDao.findById(contractId)
                        .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Указанный договор не найден"));
                if (contract.getTenantId() != tenantId) {
                    throw new ModelException(ModelException.Reason.BAD_REQUEST, "Выбранный договор принадлежит другому арендатору");
                }
            }

            return fileStorageService.initUpload(
                    fileName, mimeType, totalSize, totalChunks, docType, title,
                    tenantId, contractId, existingDocumentId, comment, session.getUserId()
            );
        } catch (ApiException ex) {
            throw mapApi(ex);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public int uploadChunk(SessionInfo session, String uploadId, int chunkIndex, int chunkSize, String dataBase64) throws ModelException {
        try {
            return fileStorageService.receiveChunk(uploadId, session.getUserId(), chunkIndex, chunkSize, dataBase64);
        } catch (ApiException ex) {
            throw mapApi(ex);
        }
    }

    public DocumentRecord finishUpload(SessionInfo session, String uploadId, String ip) throws ModelException {
        try {
            FileStorageService.UploadSession up = fileStorageService.getUploadSession(uploadId);
            if (up.userId != session.getUserId()) {
                throw new ModelException(ModelException.Reason.FORBIDDEN, "Нельзя завершить чужую сессию загрузки файла");
            }

            DocumentRecord resultDoc;
            if (up.existingDocumentId == null) {
                FileStorageService.StoredFileResult stored = fileStorageService.finalizeUpload(uploadId, "doc_" + uploadId, 1);

                DocumentRecord doc = new DocumentRecord();
                doc.setDocType(up.docType);
                doc.setTitle(up.title);
                doc.setTenantId(up.tenantId);
                doc.setContractId(up.contractId);
                doc.setFileName(up.fileName);
                doc.setFileSize(stored.fileSize);
                doc.setMimeType(up.mimeType);
                doc.setUploadedBy(session.getUserId());

                DocumentVersion ver = new DocumentVersion();
                ver.setVersionNumber(1);
                ver.setFileName(up.fileName);
                ver.setFileSize(stored.fileSize);
                ver.setStoragePath(stored.storagePath);
                ver.setSha256Hash(stored.sha256);
                ver.setUploadedBy(session.getUserId());
                ver.setComment(up.comment);

                try {
                    resultDoc = documentDao.createDocumentWithInitialVersion(doc, ver);
                } catch (SQLException | RuntimeException ex) {
                    fileStorageService.deleteStoredFileQuietly(stored.storagePath);
                    throw ex;
                }
                auditService.record(session, "DOCUMENT_UPLOAD", "Document", resultDoc.getId(),
                        "Загружен документ " + resultDoc.getTitle() + " (v1)", ip);
            } else {
                DocumentRecord existing = documentDao.findById(up.existingDocumentId)
                        .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Документ не найден"));
                int nextVer = existing.getCurrentVersion() + 1;
                FileStorageService.StoredFileResult stored = fileStorageService.finalizeUpload(uploadId, existing.getId(), nextVer);

                existing.setMimeType(up.mimeType);
                DocumentVersion ver = new DocumentVersion();
                ver.setVersionNumber(nextVer);
                ver.setFileName(up.fileName);
                ver.setFileSize(stored.fileSize);
                ver.setStoragePath(stored.storagePath);
                ver.setSha256Hash(stored.sha256);
                ver.setUploadedBy(session.getUserId());
                ver.setComment(up.comment);

                try {
                    resultDoc = documentDao.addNewVersion(existing, ver);
                } catch (SQLException | RuntimeException ex) {
                    fileStorageService.deleteStoredFileQuietly(stored.storagePath);
                    throw ex;
                }
                auditService.record(session, "DOCUMENT_NEW_VERSION", "Document", resultDoc.getId(),
                        "Загружена версия v" + nextVer + " для " + resultDoc.getTitle(), ip);
            }

            NotificationItem n = new NotificationItem();
            n.setTargetRole(session.getRole() == Role.TENANT ? "STAFF" : "TENANT");
            n.setTenantId(resultDoc.getTenantId());
            n.setNotifType("SYSTEM");
            n.setTitle("Новый документ: " + resultDoc.getTitle());
            n.setMessage("Загружен файл " + resultDoc.getFileName() + " (версия " + resultDoc.getCurrentVersion() + ").");
            notificationDao.create(n);

            return resultDoc;
        } catch (ApiException ex) {
            throw mapApi(ex);
        } catch (OptimisticLockException ex) {
            throw new ModelException(ModelException.Reason.OPTIMISTIC_LOCK, ex.getMessage());
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public DownloadChunkData downloadChunk(
            SessionInfo session, long documentId, Integer versionOpt,
            long offset, int chunkSize, String ip
    ) throws ModelException {
        try {
            DocumentRecord doc = documentDao.findById(documentId)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Документ не найден"));
            if (session.getRole() == Role.TENANT && doc.getTenantId() != requireTenantId(session)) {
                throw new ModelException(ModelException.Reason.FORBIDDEN, "Доступ к чужому документу запрещён");
            }
            int verNum = versionOpt != null ? versionOpt : doc.getCurrentVersion();
            DocumentVersion ver = documentDao.findVersion(documentId, verNum)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Версия документа не найдена"));

            FileStorageService.DownloadChunkResult chunk = fileStorageService.readChunk(ver.getStoragePath(), offset, chunkSize);
            if (offset == 0) {
                auditService.record(session, "DOCUMENT_DOWNLOAD", "Document", documentId,
                        "Скачивание " + ver.getFileName() + " (v" + verNum + ")", ip);
            }
            return new DownloadChunkData(doc, ver, chunk);
        } catch (ApiException ex) {
            throw mapApi(ex);
        } catch (SQLException ex) {
            throw mapSql(ex);
        }
    }

    public DocumentRecord updateDocument(
            SessionInfo session, long id, int version, String title,
            String docType, Long contractId, String ip
    ) throws ModelException {
        try {
            DocumentRecord existing = documentDao.findById(id)
                    .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Документ не найден"));

            if (session.getRole() == Role.TENANT) {
                long tenantId = requireTenantId(session);
                if (existing.getTenantId() != tenantId) {
                    throw new ModelException(ModelException.Reason.FORBIDDEN, "Нет прав на редактирование чужого документа");
                }
                if (existing.getUploadedBy() != session.getUserId()) {
                    throw new ModelException(ModelException.Reason.FORBIDDEN,
                            "Нельзя редактировать метаданные документа, размещённого администрацией ТРЦ");
                }
            }

            if (contractId != null) {
                LeaseContract contract = contractDao.findById(contractId)
                        .orElseThrow(() -> new ModelException(ModelException.Reason.NOT_FOUND, "Указанный договор не найден"));
                if (contract.getTenantId() != existing.getTenantId()) {
                    throw new ModelException(ModelException.Reason.BAD_REQUEST, "Выбранный договор принадлежит другому арендатору");
                }
            }

            existing.setTitle(title);
            existing.setDocType(docType);
            existing.setContractId(contractId);
            existing.setVersion(version);

            DocumentRecord updated = documentDao.updateMetadata(existing);
            auditService.record(session, "DOCUMENT_UPDATE", "Document", updated.getId(),
                    "Обновлены метаданные документа: " + updated.getTitle(), ip);
            return updated;
        } catch (OptimisticLockException ex) {
            throw new ModelException(ModelException.Reason.OPTIMISTIC_LOCK, ex.getMessage());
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
            case 500 -> ModelException.Reason.STORAGE_ERROR;
            default -> ModelException.Reason.BAD_REQUEST;
        };
        return new ModelException(reason, ex.getMessage());
    }

    private ModelException mapSql(SQLException ex) {
        String msg = ex.getMessage() != null ? ex.getMessage() : "";
        if (ex instanceof SQLDataException || msg.contains("Out of range") || msg.contains("Data truncation")
                || (ex.getSQLState() != null && ex.getSQLState().startsWith("22"))) {
            return new ModelException(ModelException.Reason.BAD_REQUEST, "Превышена допустимая длина поля");
        }
        return new ModelException(ModelException.Reason.DATABASE_ERROR, "Ошибка базы данных: " + ex.getMessage());
    }
}