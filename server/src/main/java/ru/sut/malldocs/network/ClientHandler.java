package ru.sut.malldocs.network;

import ru.sut.malldocs.controller.CommandRouter;
import ru.sut.malldocs.util.ApiException;
import ru.sut.malldocs.util.ServerEventListener;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;
import ru.sut.malldocs.view.JsonView;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Обработчик клиентского TCP-подключения в отдельном потоке пула.
 * Поддерживает HTTP/1.1 + JSON, раздачу статики веб-клиента (HTML/CSS/JS)
 * и прямой обмен JSON-сообщениями по TCP.
 */
public class ClientHandler implements Runnable {
    private static final int DEFAULT_MAX_BODY_BYTES = 32 * 1024 * 1024;
    private static final int MAX_HEADER_LINE_BYTES = 64 * 1024;
    private static final Set<String> ALLOWED_STATIC_EXT = Set.of(".html", ".css", ".js", ".mjs", ".svg", ".png", ".ico");

    private final Socket socket;
    private final CommandRouter router;
    private final Path frontendDir;
    private final int maxBodyBytes;
    private final ServerEventListener listener;

    public ClientHandler(Socket socket, CommandRouter router) {
        this(socket, router, null, DEFAULT_MAX_BODY_BYTES, ServerEventListener.NOOP);
    }

    public ClientHandler(Socket socket, CommandRouter router, int maxBodyBytes) {
        this(socket, router, null, maxBodyBytes, ServerEventListener.NOOP);
    }

    public ClientHandler(Socket socket, CommandRouter router, Path frontendDir, int maxBodyBytes) {
        this(socket, router, frontendDir, maxBodyBytes, ServerEventListener.NOOP);
    }

    public ClientHandler(
            Socket socket,
            CommandRouter router,
            Path frontendDir,
            int maxBodyBytes,
            ServerEventListener listener
    ) {
        this.socket = socket;
        this.router = router;
        this.frontendDir = frontendDir != null ? frontendDir.toAbsolutePath().normalize() : null;
        this.maxBodyBytes = Math.max(1024 * 1024, maxBodyBytes);
        this.listener = listener != null ? listener : ServerEventListener.NOOP;
    }

    @Override
    public void run() {
        String clientIp = socket.getInetAddress().getHostAddress();
        try (Socket s = socket;
             BufferedInputStream in = new BufferedInputStream(s.getInputStream());
             OutputStream out = s.getOutputStream()) {

            s.setSoTimeout(30000);
            String firstLine = readLine(in, maxBodyBytes);
            if (firstLine == null || firstLine.isBlank()) {
                return;
            }

            if (firstLine.trim().startsWith("{")) {
                handleRawTcpJson(firstLine.trim(), out, clientIp);
            } else {
                handleHttpJson(firstLine, in, out, clientIp);
            }
        } catch (ApiException ex) {
            listener.onWarn("ClientHandler", "Некорректный запрос от " + clientIp + ": " + ex.getMessage());
        } catch (IOException ex) {
            listener.onWarn("ClientHandler", "Разрыв соединения с " + clientIp + ": " + ex.getMessage());
        }
    }

    private void handleRawTcpJson(String jsonLine, OutputStream out, String clientIp) throws IOException {
        ApiResponse response;
        try {
            ApiRequest req = JsonView.parseRequest(jsonLine);
            response = router.dispatch(req, clientIp);
        } catch (ApiException ex) {
            response = ApiResponse.error(ex.getStatusCode(), ex.getMessage());
        } catch (RuntimeException ex) {
            response = ApiResponse.error(400, "Ошибка разбора запроса: " + ex.getMessage());
        }
        byte[] payload = (JsonView.toJson(response) + "\n").getBytes(StandardCharsets.UTF_8);
        out.write(payload);
        out.flush();
    }

    private void handleHttpJson(String requestLine, BufferedInputStream in, OutputStream out, String clientIp) throws IOException {
        String[] parts = requestLine.split(" ");
        String method = parts.length > 0 ? parts[0].toUpperCase() : "GET";
        String path = parts.length > 1 ? parts[1] : "/";

        Map<String, String> headers = new HashMap<>();
        String line;
        while ((line = readLine(in, MAX_HEADER_LINE_BYTES)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).trim().toLowerCase(), line.substring(colon + 1).trim());
            }
        }

        if ("OPTIONS".equals(method)) {
            writeNoContentResponse(out);
            return;
        }

        if ("GET".equals(method)) {
            String cleanPath = path.split("\\?")[0];
            if (cleanPath.startsWith("/health")) {
                ApiResponse pingResp = router.dispatch(JsonView.parseRequest("{\"command\":\"PING\"}"), clientIp);
                writeHttpResponse(out, 200, "application/json; charset=UTF-8", JsonView.toJson(pingResp).getBytes(StandardCharsets.UTF_8));
                return;
            }
            if (tryServeStaticFile(cleanPath, out)) {
                return;
            }
            writeHttpResponse(out, 404, "application/json; charset=UTF-8",
                    JsonView.toJson(ApiResponse.error(404, "Ресурс не найден")).getBytes(StandardCharsets.UTF_8));
            return;
        }

        if (!"POST".equals(method)) {
            writeHttpResponse(out, 405, "application/json; charset=UTF-8",
                    JsonView.toJson(ApiResponse.error(405, "Метод " + method + " не поддерживается")).getBytes(StandardCharsets.UTF_8));
            return;
        }

        int contentLength = 0;
        if (headers.containsKey("content-length")) {
            try {
                long parsed = Long.parseLong(headers.get("content-length"));
                if (parsed < 0) {
                    writeJsonError(out, 400, "Некорректный заголовок Content-Length");
                    return;
                }
                if (parsed > maxBodyBytes) {
                    writeJsonError(out, 413, "Превышен максимальный размер тела запроса");
                    return;
                }
                contentLength = (int) parsed;
            } catch (NumberFormatException ex) {
                writeJsonError(out, 400, "Некорректный заголовок Content-Length");
                return;
            }
        }

        String body = "";
        if (contentLength > 0) {
            byte[] bodyBytes = in.readNBytes(contentLength);
            if (bodyBytes.length < contentLength) {
                writeJsonError(out, 400, "Тело запроса передано не полностью");
                return;
            }
            body = new String(bodyBytes, StandardCharsets.UTF_8);
        }

        ApiResponse response;
        try {
            ApiRequest req = JsonView.parseRequest(body);
            response = router.dispatch(req, clientIp);
        } catch (ApiException ex) {
            response = ApiResponse.error(ex.getStatusCode(), ex.getMessage());
        } catch (RuntimeException ex) {
            response = ApiResponse.error(400, "Некорректное JSON-сообщение: " + ex.getMessage());
        }

        writeHttpResponse(out, response.getCode(), "application/json; charset=UTF-8",
                JsonView.toJson(response).getBytes(StandardCharsets.UTF_8));
    }

    private boolean tryServeStaticFile(String cleanPath, OutputStream out) throws IOException {
        if (frontendDir == null || !Files.isDirectory(frontendDir)) {
            return false;
        }
        String rel = ("/".equals(cleanPath) || cleanPath.isBlank()) ? "index.html" : cleanPath.replaceFirst("^/+", "");
        String lower = rel.toLowerCase();
        if (rel.contains("..") || rel.startsWith(".") || lower.startsWith("storage/") || lower.startsWith("target/") || lower.startsWith("src/")) {
            return false;
        }
        boolean allowed = ALLOWED_STATIC_EXT.stream().anyMatch(lower::endsWith);
        if (!allowed) {
            return false;
        }
        Path target = frontendDir.resolve(rel).normalize();
        if (!target.startsWith(frontendDir) || !Files.isRegularFile(target)) {
            return false;
        }
        String contentType = detectContentType(lower);
        byte[] content = Files.readAllBytes(target);
        writeHttpResponse(out, 200, contentType, content);
        return true;
    }

    private String detectContentType(String lowerPath) {
        if (lowerPath.endsWith(".html")) return "text/html; charset=UTF-8";
        if (lowerPath.endsWith(".css")) return "text/css; charset=UTF-8";
        if (lowerPath.endsWith(".js") || lowerPath.endsWith(".mjs")) return "application/javascript; charset=UTF-8";
        if (lowerPath.endsWith(".svg")) return "image/svg+xml";
        if (lowerPath.endsWith(".png")) return "image/png";
        if (lowerPath.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }

    private void writeJsonError(OutputStream out, int code, String msg) throws IOException {
        writeHttpResponse(out, code, "application/json; charset=UTF-8",
                JsonView.toJson(ApiResponse.error(code, msg)).getBytes(StandardCharsets.UTF_8));
    }

    private void writeNoContentResponse(OutputStream out) throws IOException {
        String header = "HTTP/1.1 204 No Content\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Access-Control-Allow-Methods: POST, GET, OPTIONS\r\n" +
                "Access-Control-Allow-Headers: Content-Type, Authorization\r\n" +
                "Access-Control-Allow-Private-Network: true\r\n" +
                "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private void writeHttpResponse(OutputStream out, int statusCode, String contentType, byte[] bodyBytes) throws IOException {
        String statusText = switch (statusCode) {
            case 200 -> "OK";
            case 400 -> "Bad Request";
            case 401 -> "Unauthorized";
            case 403 -> "Forbidden";
            case 404 -> "Not Found";
            case 405 -> "Method Not Allowed";
            case 409 -> "Conflict";
            case 413 -> "Payload Too Large";
            default -> "Internal Server Error";
        };

        StringBuilder header = new StringBuilder();
        header.append("HTTP/1.1 ").append(statusCode).append(' ').append(statusText).append("\r\n");
        header.append("Content-Type: ").append(contentType).append("\r\n");
        header.append("Content-Length: ").append(bodyBytes.length).append("\r\n");
        header.append("Access-Control-Allow-Origin: *\r\n");
        header.append("Access-Control-Allow-Methods: POST, GET, OPTIONS\r\n");
        header.append("Access-Control-Allow-Headers: Content-Type, Authorization\r\n");
        header.append("Access-Control-Allow-Private-Network: true\r\n");
        header.append("Connection: close\r\n\r\n");

        out.write(header.toString().getBytes(StandardCharsets.UTF_8));
        if (bodyBytes.length > 0) {
            out.write(bodyBytes);
        }
        out.flush();
    }

    private String readLine(BufferedInputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                if (buffer.size() >= maxBytes) {
                    throw new ApiException(413, "Превышен максимальный размер строки запроса");
                }
                buffer.write(b);
            }
        }
        if (b == -1 && buffer.size() == 0) {
            return null;
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }
}