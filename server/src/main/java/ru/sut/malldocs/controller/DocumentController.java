package ru.sut.malldocs.controller;

import ru.sut.malldocs.model.DocumentRecord;
import ru.sut.malldocs.model.ModelException;
import ru.sut.malldocs.model.SessionInfo;
import ru.sut.malldocs.service.DocumentService;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;
import ru.sut.malldocs.view.ResponseView;

/**
 * Контроллер электронного хранилища документации (строгий MVC).
 */
public class DocumentController {
    private final DocumentService service;
    private final ResponseView view;

    public DocumentController(DocumentService service, ResponseView view) {
        this.service = service;
        this.view = view;
    }

    public ApiResponse listDocuments(ApiRequest req, SessionInfo session) throws ModelException {
        return view.ok(service.listDocuments(
                session,
                req.optionalLong("tenantId"),
                req.optionalString("docType", null),
                req.optionalString("contractNumber", null),
                req.optionalString("dateFrom", null),
                req.optionalString("dateTo", null),
                req.optionalString("search", null)
        ));
    }

    public ApiResponse listVersions(ApiRequest req, SessionInfo session) throws ModelException {
        return view.ok(service.listVersions(
                session,
                req.requireLong("documentId", "ID документа обязателен")
        ));
    }

    public ApiResponse initUpload(ApiRequest req, SessionInfo session) throws ModelException {
        int totalChunks = req.requireInt("totalChunks", "Количество блоков обязательно");
        String uploadId = service.initUpload(
                session,
                req.requireString("fileName", "Имя файла обязательно"),
                req.optionalString("mimeType", "application/octet-stream"),
                req.requireLong("totalSize", "Размер файла обязателен"),
                totalChunks,
                req.requireString("docType", "Тип документа обязателен"),
                req.requireString("title", "Название документа обязательно"),
                req.optionalLong("tenantId"),
                req.optionalLong("contractId"),
                req.optionalLong("existingDocumentId"),
                req.optionalString("comment", "Первичная загрузка")
        );
        return view.sendUploadInit(uploadId, totalChunks);
    }

    public ApiResponse uploadChunk(ApiRequest req, SessionInfo session) throws ModelException {
        String uploadId = req.requireString("uploadId", "uploadId обязателен");
        int chunkIndex = req.requireInt("chunkIndex", "chunkIndex обязателен");
        int receivedCount = service.uploadChunk(
                session,
                uploadId,
                chunkIndex,
                req.requireInt("chunkSize", "chunkSize обязателен"),
                req.requireString("dataBase64", "dataBase64 обязателен")
        );
        return view.sendUploadChunk(uploadId, chunkIndex, receivedCount);
    }

    public ApiResponse finishUpload(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        DocumentRecord resultDoc = service.finishUpload(
                session,
                req.requireString("uploadId", "uploadId обязателен"),
                ip
        );
        return view.ok("Документ сохранён в хранилище", resultDoc);
    }

    public ApiResponse downloadChunk(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        DocumentService.DownloadChunkData data = service.downloadChunk(
                session,
                req.requireLong("documentId", "ID документа обязателен"),
                req.optionalInt("versionNumber"),
                req.hasParam("offset") ? req.requireLong("offset", "Некорректное смещение") : 0L,
                req.optionalInt("chunkSize", 65536),
                ip
        );
        return view.sendDownloadChunk(data.document(), data.version(), data.chunk());
    }

    public ApiResponse updateDocument(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        DocumentRecord updated = service.updateDocument(
                session,
                req.requireLong("id", "ID документа обязателен"),
                req.requireInt("version", "Версия записи обязательна"),
                req.requireString("title", "Название документа обязательно"),
                req.requireString("docType", "Тип документа обязателен"),
                req.optionalLong("contractId"),
                ip
        );
        return view.ok("Метаданные документа обновлены", updated);
    }
}
