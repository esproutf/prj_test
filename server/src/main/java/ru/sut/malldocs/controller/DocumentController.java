package ru.sut.malldocs.controller;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import ru.sut.malldocs.dao.ContractDao;
import ru.sut.malldocs.dao.DocumentDao;
import ru.sut.malldocs.dao.NotificationDao;
import ru.sut.malldocs.dao.TenantDao;
import ru.sut.malldocs.model.*;
import ru.sut.malldocs.service.AuditService;
import ru.sut.malldocs.service.FileStorageService;
import ru.sut.malldocs.util.ApiException;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Контроллер электронного хранилища документации и порционной передачи файлов.
 */
public class DocumentController {
    private final DocumentDao documentDao;
    private final TenantDao tenantDao;
    private final ContractDao contractDao;
    private final FileStorageService fileStorageService;
    private final NotificationDao notificationDao;
    private final AuditService auditService;

    public DocumentController(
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

    public ApiResponse listDocuments(ApiRequest req, SessionInfo session) throws SQLException {
        JsonObject p = req.getParams();
        Long tenantId = session.getRole() == Role.TENANT ? requireTenantId(session) : optLong(p, "tenantId");
        String docType = optStr(p, "docType", null);
        String contractNumber = optStr(p, "contractNumber", null);
        String dateFrom = optStr(p, "dateFrom", null);
        String dateTo = optStr(p, "dateTo", null);
        String search = optStr(p, "search", null);
        return ApiResponse.ok(documentDao.findAll(tenantId, docType, contractNumber, dateFrom, dateTo, search));
    }

    public ApiResponse listVersions(ApiRequest req, SessionInfo session) throws SQLException {
        long documentId = reqLong(req.getParams(), "documentId", "ID документа обязателен");
        DocumentRecord doc = documentDao.findById(documentId)
                .orElseThrow(() -> new ApiException(404, "Документ не найден"));
        if (session.getRole() == Role.TENANT && doc.getTenantId() != requireTenantId(session)) {
            throw new ApiException(403, "Доступ к чужому документу запрещён");
        }
        return ApiResponse.ok(documentDao.findVersions(documentId));
    }

    public ApiResponse initUpload(ApiRequest req, SessionInfo session) throws SQLException {
        JsonObject p = req.getParams();
        String fileName = reqStr(p, "fileName", "Имя файла обязательно");
        String mimeType = optStr(p, "mimeType", "application/octet-stream");
        long totalSize = reqLong(p, "totalSize", "Размер файла обязателен");
        int totalChunks = reqInt(p, "totalChunks", "Количество блоков обязательно");
        String docType = reqStr(p, "docType", "Тип документа обязателен");
        String title = reqStr(p, "title", "Название документа обязательно");
        Long existingDocumentId = optLong(p, "existingDocumentId");
        String comment = optStr(p, "comment", "Первичная загрузка");

        long tenantId;
        if (session.getRole() == Role.TENANT) {
            tenantId = requireTenantId(session);
        } else {
            tenantId = reqLong(p, "tenantId", "Арендатор обязателен");
            tenantDao.findById(tenantId).orElseThrow(() -> new ApiException(404, "Арендатор не найден"));
        }

        if (existingDocumentId != null) {
            DocumentRecord existing = documentDao.findById(existingDocumentId)
                    .orElseThrow(() -> new ApiException(404, "Документ для новой версии не найден"));
            if (session.getRole() == Role.TENANT) {
                if (existing.getTenantId() != tenantId) {
                    throw new ApiException(403, "Нельзя загружать версию чужого документа");
                }
                if (existing.getUploadedBy() != session.getUserId()) {
                    throw new ApiException(403, "Нельзя загружать новую версию документа, размещённого администрацией ТРЦ");
                }
            }
            tenantId = existing.getTenantId();
        }

        Long contractId = optLong(p, "contractId");
        if (contractId != null) {
            LeaseContract contract = contractDao.findById(contractId)
                    .orElseThrow(() -> new ApiException(404, "Указанный договор не найден"));
            if (contract.getTenantId() != tenantId) {
                throw new ApiException(400, "Выбранный договор принадлежит другому арендатору");
            }
        }

        String uploadId = fileStorageService.initUpload(
                fileName, mimeType, totalSize, totalChunks, docType, title, tenantId, contractId, existingDocumentId, comment, session.getUserId()
        );
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("uploadId", uploadId);
        resp.put("totalChunks", totalChunks);
        return ApiResponse.ok("Сессия порционной загрузки открыта", resp);
    }

    public ApiResponse uploadChunk(ApiRequest req, SessionInfo session) {
        JsonObject p = req.getParams();
        String uploadId = reqStr(p, "uploadId", "uploadId обязателен");
        int chunkIndex = reqInt(p, "chunkIndex", "chunkIndex обязателен");
        int chunkSize = reqInt(p, "chunkSize", "chunkSize обязателен");
        String dataBase64 = reqStr(p, "dataBase64", "dataBase64 обязателен");

        int receivedCount = fileStorageService.receiveChunk(uploadId, session.getUserId(), chunkIndex, chunkSize, dataBase64);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("uploadId", uploadId);
        resp.put("chunkIndex", chunkIndex);
        resp.put("receivedChunks", receivedCount);
        return ApiResponse.ok("Блок файла принят", resp);
    }

    public ApiResponse finishUpload(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        String uploadId = reqStr(p, "uploadId", "uploadId обязателен");
        FileStorageService.UploadSession up = fileStorageService.getUploadSession(uploadId);
        if (up.userId != session.getUserId()) {
            throw new ApiException(403, "Нельзя завершить чужую сессию загрузки файла");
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
            auditService.record(session, "DOCUMENT_UPLOAD", "Document", resultDoc.getId(), "Загружен документ " + resultDoc.getTitle() + " (v1)", ip);
        } else {
            DocumentRecord existing = documentDao.findById(up.existingDocumentId)
                    .orElseThrow(() -> new ApiException(404, "Документ не найден"));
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
            auditService.record(session, "DOCUMENT_NEW_VERSION", "Document", resultDoc.getId(), "Загружена версия v" + nextVer + " для " + resultDoc.getTitle(), ip);
        }

        NotificationItem n = new NotificationItem();
        n.setTargetRole(session.getRole() == Role.TENANT ? "STAFF" : "TENANT");
        n.setTenantId(resultDoc.getTenantId());
        n.setNotifType("SYSTEM");
        n.setTitle("Новый документ: " + resultDoc.getTitle());
        n.setMessage("Загружен файл " + resultDoc.getFileName() + " (версия " + resultDoc.getCurrentVersion() + ").");
        notificationDao.create(n);

        return ApiResponse.ok("Документ сохранён в хранилище", resultDoc);
    }

    public ApiResponse downloadChunk(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long documentId = reqLong(p, "documentId", "ID документа обязателен");
        DocumentRecord doc = documentDao.findById(documentId)
                .orElseThrow(() -> new ApiException(404, "Документ не найден"));

        if (session.getRole() == Role.TENANT && doc.getTenantId() != requireTenantId(session)) {
            throw new ApiException(403, "Доступ к чужому документу запрещён");
        }

        int verNum = (p.has("versionNumber") && !p.get("versionNumber").isJsonNull())
                ? reqInt(p, "versionNumber", "Некорректный номер версии")
                : doc.getCurrentVersion();
        long offset = (p.has("offset") && !p.get("offset").isJsonNull()) ? reqLong(p, "offset", "Некорректное смещение") : 0L;
        int chunkSize = (p.has("chunkSize") && !p.get("chunkSize").isJsonNull()) ? reqInt(p, "chunkSize", "Некорректный размер блока") : 65536;

        DocumentVersion ver = documentDao.findVersion(documentId, verNum)
                .orElseThrow(() -> new ApiException(404, "Версия документа не найдена"));

        FileStorageService.DownloadChunkResult chunk = fileStorageService.readChunk(ver.getStoragePath(), offset, chunkSize);
        if (offset == 0) {
            auditService.record(session, "DOCUMENT_DOWNLOAD", "Document", documentId, "Скачивание " + ver.getFileName() + " (v" + verNum + ")", ip);
        }

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("documentId", documentId);
        resp.put("versionNumber", verNum);
        resp.put("fileName", ver.getFileName());
        resp.put("mimeType", doc.getMimeType());
        resp.put("chunkBase64", chunk.chunkBase64);
        resp.put("chunkSize", chunk.chunkSize);
        resp.put("offset", chunk.offset);
        resp.put("totalSize", chunk.totalSize);
        resp.put("hasMore", chunk.hasMore);
        return ApiResponse.ok(resp);
    }

    public ApiResponse updateDocument(ApiRequest req, SessionInfo session, String ip) throws SQLException {
        JsonObject p = req.getParams();
        long id = reqLong(p, "id", "ID документа обязателен");
        int version = reqInt(p, "version", "Версия записи обязательна");
        String title = reqStr(p, "title", "Название документа обязательно");
        String docType = reqStr(p, "docType", "Тип документа обязателен");
        Long contractId = optLong(p, "contractId");

        DocumentRecord existing = documentDao.findById(id)
                .orElseThrow(() -> new ApiException(404, "Документ не найден"));

        if (session.getRole() == Role.TENANT) {
            long tenantId = requireTenantId(session);
            if (existing.getTenantId() != tenantId) {
                throw new ApiException(403, "Нет прав на редактирование чужого документа");
            }
            if (existing.getUploadedBy() != session.getUserId()) {
                throw new ApiException(403, "Нельзя редактировать метаданные документа, размещённого администрацией ТРЦ");
            }
        }

        if (contractId != null) {
            LeaseContract contract = contractDao.findById(contractId)
                    .orElseThrow(() -> new ApiException(404, "Указанный договор не найден"));
            if (contract.getTenantId() != existing.getTenantId()) {
                throw new ApiException(400, "Выбранный договор принадлежит другому арендатору");
            }
        }

        existing.setTitle(title);
        existing.setDocType(docType);
        existing.setContractId(contractId);
        existing.setVersion(version);

        DocumentRecord updated = documentDao.updateMetadata(existing);
        auditService.record(session, "DOCUMENT_UPDATE", "Document", updated.getId(),
                "Обновлены метаданные документа: " + updated.getTitle(), ip);
        return ApiResponse.ok("Метаданные документа обновлены", updated);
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
}
