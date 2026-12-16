package ru.sut.malldocs;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.sut.malldocs.service.FileStorageService;
import ru.sut.malldocs.util.ApiException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class FileStorageServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void uploadsAndReadsFileInChunksWithSha256Check() {
        byte[] part1 = "Hello, ".getBytes(StandardCharsets.UTF_8);
        byte[] part2 = "MallDocs!".getBytes(StandardCharsets.UTF_8);
        byte[] full = "Hello, MallDocs!".getBytes(StandardCharsets.UTF_8);

        FileStorageService service = new FileStorageService(tempDir, 25L * 1024L * 1024L);
        String uploadId = service.initUpload(
                "../secret?.pdf", "application/pdf", full.length, 2,
                "Договор аренды", "Тест", 1L, null, null, "v1", 10L
        );

        assertEquals(1, service.receiveChunk(uploadId, 10L, 0, part1.length, Base64.getEncoder().encodeToString(part1)));
        assertEquals(2, service.receiveChunk(uploadId, 10L, 1, part2.length, Base64.getEncoder().encodeToString(part2)));

        FileStorageService.StoredFileResult stored = service.finalizeUpload(uploadId, "test_doc_" + uploadId, 1);
        assertEquals(full.length, stored.fileSize);
        assertEquals(FileStorageService.sha256Hex(full), stored.sha256);
        assertTrue(Path.of(stored.storagePath).startsWith(tempDir.toAbsolutePath().normalize()));

        FileStorageService.DownloadChunkResult chunk = service.readChunk(stored.storagePath, 0, 1024);
        assertArrayEquals(full, Base64.getDecoder().decode(chunk.chunkBase64));
        assertFalse(chunk.hasMore);
    }

    @Test
    void rejectsOversizedChunkOrForeignSession() {
        FileStorageService service = new FileStorageService(tempDir, 25L * 1024L * 1024L);
        String uploadId = service.initUpload(
                "doc.txt", "text/plain", 5, 1,
                "Переписка", "Тест", 1L, null, null, "v1", 1L
        );

        byte[] tooBig = "123456".getBytes(StandardCharsets.UTF_8);
        String b64 = Base64.getEncoder().encodeToString(tooBig);

        assertThrows(ApiException.class, () -> service.receiveChunk(uploadId, 2L, 0, 6, b64));
        assertThrows(ApiException.class, () -> service.receiveChunk(uploadId, 1L, 0, 6, b64));
    }
}
