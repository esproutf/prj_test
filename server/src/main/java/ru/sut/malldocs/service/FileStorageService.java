package ru.sut.malldocs.service;

import ru.sut.malldocs.config.ServerConfig;
import ru.sut.malldocs.util.ApiException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Сервис файлового хранилища с порционной (чанк-ориентированной) передачей и контролем размера.
 */
public class FileStorageService {
    private static final Duration UPLOAD_SESSION_TTL = Duration.ofHours(1);
    private static final int MAX_CHUNKS = 10000;

    private final Path documentsRoot;
    private final long maxUploadBytes;
    private final Map<String, UploadSession> activeUploads = new ConcurrentHashMap<>();

    public static class UploadSession {
        public final String uploadId;
        public final String fileName;
        public final String mimeType;
        public final long totalSize;
        public final int totalChunks;
        public final String docType;
        public final String title;
        public final long tenantId;
        public final Long contractId;
        public final Long existingDocumentId;
        public final String comment;
        public final long userId;
        public final Instant createdAt;
        public final Map<Integer, byte[]> chunks = new ConcurrentHashMap<>();

        public UploadSession(
                String uploadId, String fileName, String mimeType, long totalSize, int totalChunks,
                String docType, String title, long tenantId, Long contractId, Long existingDocumentId,
                String comment, long userId
        ) {
            this.uploadId = uploadId;
            this.fileName = fileName;
            this.mimeType = mimeType;
            this.totalSize = totalSize;
            this.totalChunks = totalChunks;
            this.docType = docType;
            this.title = title;
            this.tenantId = tenantId;
            this.contractId = contractId;
            this.existingDocumentId = existingDocumentId;
            this.comment = comment;
            this.userId = userId;
            this.createdAt = Instant.now();
        }
    }

    public static class StoredFileResult {
        public final String storagePath;
        public final long fileSize;
        public final String sha256;

        public StoredFileResult(String storagePath, long fileSize, String sha256) {
            this.storagePath = storagePath;
            this.fileSize = fileSize;
            this.sha256 = sha256;
        }
    }

    public static class DownloadChunkResult {
        public final String chunkBase64;
        public final int chunkSize;
        public final long offset;
        public final long totalSize;
        public final boolean hasMore;

        public DownloadChunkResult(String chunkBase64, int chunkSize, long offset, long totalSize, boolean hasMore) {
            this.chunkBase64 = chunkBase64;
            this.chunkSize = chunkSize;
            this.offset = offset;
            this.totalSize = totalSize;
            this.hasMore = hasMore;
        }
    }

    public FileStorageService(ServerConfig config) {
        this(config.getStorageDir().resolve("documents"), config.getMaxUploadBytes());
    }

    public FileStorageService(Path documentsRoot, long maxUploadBytes) {
        this.documentsRoot = documentsRoot.toAbsolutePath().normalize();
        this.maxUploadBytes = maxUploadBytes;
        try {
            Files.createDirectories(this.documentsRoot);
        } catch (IOException ex) {
            throw new IllegalStateException("Не удалось инициализировать каталоги файлового хранилища", ex);
        }
    }

    public String initUpload(
            String fileName, String mimeType, long totalSize, int totalChunks,
            String docType, String title, long tenantId, Long contractId, Long existingDocumentId,
            String comment, long userId
    ) {
        Instant expireThreshold = Instant.now().minus(UPLOAD_SESSION_TTL);
        activeUploads.entrySet().removeIf(entry -> entry.getValue().createdAt.isBefore(expireThreshold));

        long effectiveLimit = Math.min(maxUploadBytes, Integer.MAX_VALUE);
        if (totalSize <= 0 || totalSize > effectiveLimit) {
            throw new ApiException(400, "Недопустимый размер файла. Допустимо от 1 байта до " + (effectiveLimit / (1024 * 1024)) + " МБ");
        }
        if (totalChunks <= 0 || totalChunks > MAX_CHUNKS) {
            throw new ApiException(400, "Количество порций файла должно быть от 1 до " + MAX_CHUNKS);
        }
        String uploadId = UUID.randomUUID().toString();
        UploadSession session = new UploadSession(
                uploadId, sanitizeFileName(fileName), mimeType, totalSize, totalChunks,
                docType, title, tenantId, contractId, existingDocumentId, comment, userId
        );
        activeUploads.put(uploadId, session);
        return uploadId;
    }

    public int receiveChunk(String uploadId, long requesterUserId, int chunkIndex, int declaredSize, String dataBase64) {
        UploadSession session = activeUploads.get(uploadId);
        if (session == null) {
            throw new ApiException(404, "Сессия загрузки файла не найдена: " + uploadId);
        }
        if (session.userId != requesterUserId) {
            throw new ApiException(403, "Нет прав на загрузку фрагментов в чужую сессию");
        }
        if (chunkIndex < 0 || chunkIndex >= session.totalChunks) {
            throw new ApiException(400, "Некорректный индекс блока: " + chunkIndex);
        }
        if (declaredSize <= 0 || declaredSize > session.totalSize) {
            throw new ApiException(400, "Некорректный размер блока #" + chunkIndex);
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(dataBase64);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(400, "Ошибка декодирования Base64 блока #" + chunkIndex);
        }
        if (decoded.length != declaredSize) {
            throw new ApiException(400, "Нарушен контроль размера блока #" + chunkIndex + ": ожидалось " + declaredSize + ", получено " + decoded.length);
        }
        synchronized (session) {
            long currentSum = 0;
            for (Map.Entry<Integer, byte[]> e : session.chunks.entrySet()) {
                if (e.getKey() != chunkIndex) {
                    currentSum += e.getValue().length;
                }
            }
            if (currentSum + decoded.length > session.totalSize) {
                throw new ApiException(400, "Суммарный объём блоков превышает заявленный размер файла (" + session.totalSize + " байт)");
            }
            session.chunks.put(chunkIndex, decoded);
            return session.chunks.size();
        }
    }

    public UploadSession getUploadSession(String uploadId) {
        UploadSession session = activeUploads.get(uploadId);
        if (session == null) {
            throw new ApiException(404, "Сессия загрузки не найдена");
        }
        return session;
    }

    public StoredFileResult finalizeUpload(String uploadId, long targetDocFolderId, int versionNumber) {
        return finalizeUpload(uploadId, String.valueOf(targetDocFolderId), versionNumber);
    }

    public StoredFileResult finalizeUpload(String uploadId, String folderKey, int versionNumber) {
        UploadSession session = activeUploads.get(uploadId);
        if (session == null) {
            throw new ApiException(404, "Сессия загрузки не найдена");
        }
        synchronized (session) {
            if (!activeUploads.containsKey(uploadId)) {
                throw new ApiException(404, "Сессия загрузки уже завершена");
            }
            if (session.chunks.size() != session.totalChunks) {
                throw new ApiException(400, "Переданы не все блоки файла: получено " + session.chunks.size() + " из " + session.totalChunks);
            }

            ByteArrayOutputStream assembled = new ByteArrayOutputStream((int) session.totalSize);
            for (int i = 0; i < session.totalChunks; i++) {
                byte[] part = session.chunks.get(i);
                if (part == null) {
                    throw new ApiException(400, "Отсутствует блок #" + i);
                }
                assembled.writeBytes(part);
            }
            byte[] fullBytes = assembled.toByteArray();
            if (fullBytes.length != session.totalSize) {
                throw new ApiException(400, "Нарушен контроль итогового размера файла: ожидалось " + session.totalSize + ", собрано " + fullBytes.length);
            }

            try {
                String safeFolder = sanitizeFileName(folderKey);
                Path folder = documentsRoot.resolve(safeFolder).normalize();
                if (!folder.startsWith(documentsRoot)) {
                    throw new ApiException(400, "Недопустимый каталог хранения документа");
                }
                Files.createDirectories(folder);
                Path targetFile = folder.resolve("v" + versionNumber + "_" + session.fileName).normalize();
                if (!targetFile.startsWith(folder)) {
                    throw new ApiException(400, "Недопустимое имя файла");
                }
                Files.write(targetFile, fullBytes);
                activeUploads.remove(uploadId);
                String sha256 = sha256Hex(fullBytes);
                return new StoredFileResult(targetFile.toString(), fullBytes.length, sha256);
            } catch (IOException ex) {
                throw new ApiException(500, "Ошибка сохранения файла на сервере: " + ex.getMessage());
            }
        }
    }

    public void deleteStoredFileQuietly(String storagePath) {
        if (storagePath == null || storagePath.isBlank()) {
            return;
        }
        try {
            Path path = Path.of(storagePath).toAbsolutePath().normalize();
            if (path.startsWith(documentsRoot)) {
                Files.deleteIfExists(path);
            }
        } catch (IOException ignored) {
        }
    }

    public DownloadChunkResult readChunk(String storagePath, long offset, int chunkSize) {
        Path path = Path.of(storagePath).toAbsolutePath().normalize();
        if (!path.startsWith(documentsRoot)) {
            throw new ApiException(403, "Доступ за пределы файлового хранилища запрещён");
        }
        if (!Files.exists(path)) {
            throw new ApiException(404, "Файл документа отсутствует в хранилище сервера");
        }
        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r")) {
            long totalSize = raf.length();
            if (totalSize == 0 && offset == 0) {
                return new DownloadChunkResult("", 0, 0, 0, false);
            }
            if (offset < 0 || offset >= totalSize) {
                throw new ApiException(400, "Некорректное смещение чтения файла: " + offset);
            }
            int safeChunk = Math.min(Math.max(chunkSize, 1024), 256 * 1024);
            int toRead = (int) Math.min(safeChunk, totalSize - offset);
            byte[] buffer = new byte[toRead];
            raf.seek(offset);
            raf.readFully(buffer);
            boolean hasMore = (offset + toRead) < totalSize;
            return new DownloadChunkResult(
                    Base64.getEncoder().encodeToString(buffer),
                    toRead,
                    offset,
                    totalSize,
                    hasMore
            );
        } catch (IOException ex) {
            throw new ApiException(500, "Ошибка чтения файла: " + ex.getMessage());
        }
    }

    public static String sanitizeFileName(String original) {
        if (original == null || original.isBlank()) {
            return "document.bin";
        }
        String clean = original.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (clean.isEmpty() || ".".equals(clean) || "..".equals(clean)) {
            return "document.bin";
        }
        return clean;
    }

    public static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 недоступен", ex);
        }
    }
}