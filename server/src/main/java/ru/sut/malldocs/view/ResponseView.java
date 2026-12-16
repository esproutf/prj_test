package ru.sut.malldocs.view;

import ru.sut.malldocs.model.DocumentRecord;
import ru.sut.malldocs.model.DocumentVersion;
import ru.sut.malldocs.model.ModelException;
import ru.sut.malldocs.model.User;
import ru.sut.malldocs.service.FileStorageService;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Представление ответов сервера (слой View в MVC, аналог ResponseView в lab7).
 * Формирует безопасные DTO-ответы и преобразует ModelException в коды протокола.
 */
public class ResponseView {

    public ApiResponse ok(Object data) {
        return ApiResponse.ok(data);
    }

    public ApiResponse ok(String message, Object data) {
        return ApiResponse.ok(message, data);
    }

    public ApiResponse sendPing(long maxUploadBytes) {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("server", "MallDocs TCP/JSON Server");
        info.put("status", "READY");
        info.put("maxUploadBytes", maxUploadBytes);
        return ApiResponse.ok("Сервер доступен", info);
    }

    public ApiResponse sendLogin(String token, User user, long maxUploadBytes) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("token", token);
        payload.put("user", UserView.fromModel(user));
        payload.put("maxUploadBytes", maxUploadBytes);
        return ApiResponse.ok("Авторизация выполнена", payload);
    }

    public ApiResponse sendUser(User user) {
        return ApiResponse.ok(UserView.fromModel(user));
    }

    public ApiResponse sendUser(String message, User user) {
        return ApiResponse.ok(message, UserView.fromModel(user));
    }

    public ApiResponse sendUsers(List<User> users) {
        List<UserView> list = users.stream().map(UserView::fromModel).toList();
        return ApiResponse.ok(list);
    }

    public ApiResponse sendCsvFile(String message, String fileName, String csvContent) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("fileName", fileName);
        data.put("csvContent", csvContent);
        return ApiResponse.ok(message, data);
    }

    public ApiResponse sendUploadInit(String uploadId, int totalChunks) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("uploadId", uploadId);
        resp.put("totalChunks", totalChunks);
        return ApiResponse.ok("Сессия порционной загрузки открыта", resp);
    }

    public ApiResponse sendUploadChunk(String uploadId, int chunkIndex, int receivedChunks) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("uploadId", uploadId);
        resp.put("chunkIndex", chunkIndex);
        resp.put("receivedChunks", receivedChunks);
        return ApiResponse.ok("Блок файла принят", resp);
    }

    public ApiResponse sendDownloadChunk(
            DocumentRecord doc,
            DocumentVersion ver,
            FileStorageService.DownloadChunkResult chunk
    ) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("documentId", doc.getId());
        resp.put("versionNumber", ver.getVersionNumber());
        resp.put("fileName", ver.getFileName());
        resp.put("mimeType", doc.getMimeType());
        resp.put("chunkBase64", chunk.chunkBase64);
        resp.put("chunkSize", chunk.chunkSize);
        resp.put("offset", chunk.offset);
        resp.put("totalSize", chunk.totalSize);
        resp.put("hasMore", chunk.hasMore);
        return ApiResponse.ok(resp);
    }

    public ApiResponse sendError(ModelException ex) {
        int code = switch (ex.getReason()) {
            case BAD_REQUEST -> 400;
            case UNAUTHORIZED -> 401;
            case FORBIDDEN -> 403;
            case NOT_FOUND -> 404;
            case CONFLICT, OPTIMISTIC_LOCK -> 409;
            case STORAGE_ERROR, DATABASE_ERROR -> 500;
        };
        return ApiResponse.error(code, ex.getDetail());
    }

    public ApiResponse sendError(int code, String message) {
        return ApiResponse.error(code, message);
    }
}