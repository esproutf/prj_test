package ru.sut.malldocs.network;

import ru.sut.malldocs.controller.CommandRouter;
import ru.sut.malldocs.util.ApiException;
import ru.sut.malldocs.util.ServerLogger;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;
import ru.sut.malldocs.view.JsonView;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Обработчик клиентского TCP-подключения в отдельном потоке пула.
 * Поддерживает как HTTP/1.1 + JSON (для браузерного клиента HTML/JS/CSS),
 * так и прямой обмен JSON-сообщениями по TCP.
 */
public class ClientHandler implements Runnable {
    private static final int DEFAULT_MAX_BODY_BYTES = 32 * 1024 * 1024;
    private static final int MAX_HEADER_LINE_BYTES = 64 * 1024;

    private final Socket socket;
    private final CommandRouter router;
    private final int maxBodyBytes;

    public ClientHandler(Socket socket, CommandRouter router) {
        this(socket, router, DEFAULT_MAX_BODY_BYTES);
    }

    public ClientHandler(Socket socket, CommandRouter router, int maxBodyBytes) {
        this.socket = socket;
        this.router = router;
        this.maxBodyBytes = Math.max(1024 * 1024, maxBodyBytes);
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

            if (firstLine.startsWith("{")) {
                handleRawTcpJson(firstLine, out, clientIp);
            } else {
                handleHttpJson(firstLine, in, out, clientIp);
            }
        } catch (ApiException ex) {
            ServerLogger.warn("ClientHandler", "Некорректный запрос от " + clientIp + ": " + ex.getMessage());
        } catch (IOException ex) {
            ServerLogger.warn("ClientHandler", "Разрыв соединения с " + clientIp + ": " + ex.getMessage());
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
            writeHttpResponse(out, 204, "");
            return;
        }

        if ("GET".equals(method)) {
            if (path.startsWith("/health")) {
                ApiResponse pingResp = router.dispatch(JsonView.parseRequest("{\"command\":\"PING\"}"), clientIp);
                writeHttpResponse(out, 200, JsonView.toJson(pingResp));
            } else {
                writeHttpResponse(out, 404, JsonView.toJson(ApiResponse.error(404, "Маршрут не найден. Используйте POST /api")));
            }
            return;
        }

        if (!"POST".equals(method)) {
            writeHttpResponse(out, 405, JsonView.toJson(ApiResponse.error(405, "Метод " + method + " не поддерживается")));
            return;
        }

        int contentLength = 0;
        if (headers.containsKey("content-length")) {
            try {
                long parsed = Long.parseLong(headers.get("content-length"));
                if (parsed < 0) {
                    writeHttpResponse(out, 400, JsonView.toJson(ApiResponse.error(400, "Некорректный заголовок Content-Length")));
                    return;
                }
                if (parsed > maxBodyBytes) {
                    writeHttpResponse(out, 413, JsonView.toJson(ApiResponse.error(413, "Превышен максимальный размер тела запроса")));
                    return;
                }
                contentLength = (int) parsed;
            } catch (NumberFormatException ex) {
                writeHttpResponse(out, 400, JsonView.toJson(ApiResponse.error(400, "Некорректный заголовок Content-Length")));
                return;
            }
        }

        String body = "";
        if (contentLength > 0) {
            byte[] bodyBytes = in.readNBytes(contentLength);
            if (bodyBytes.length < contentLength) {
                writeHttpResponse(out, 400, JsonView.toJson(ApiResponse.error(400, "Тело запроса передано не полностью")));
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

        writeHttpResponse(out, response.getCode(), JsonView.toJson(response));
    }

    private void writeHttpResponse(OutputStream out, int statusCode, String jsonBody) throws IOException {
        byte[] bodyBytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        String statusText = switch (statusCode) {
            case 200 -> "OK";
            case 204 -> "No Content";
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
        header.append("Content-Type: application/json; charset=UTF-8\r\n");
        header.append("Content-Length: ").append(bodyBytes.length).append("\r\n");
        header.append("Access-Control-Allow-Origin: *\r\n");
        header.append("Access-Control-Allow-Methods: POST, GET, OPTIONS\r\n");
        header.append("Access-Control-Allow-Headers: Content-Type, Authorization\r\n");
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