package ru.sut.malldocs.view;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import ru.sut.malldocs.util.ApiException;

/**
 * Сериализатор и парсер JSON-сообщений (слой View в архитектуре MVC).
 */
public final class JsonView {
    private static final Gson GSON = new GsonBuilder()
            .serializeNulls()
            .create();

    private static final Gson PRETTY_GSON = new GsonBuilder()
            .serializeNulls()
            .setPrettyPrinting()
            .create();

    private JsonView() {
    }

    public static ApiRequest parseRequest(String json) {
        if (json == null || json.isBlank()) {
            throw new ApiException(400, "Пустое тело запроса");
        }
        try {
            ApiRequest request = GSON.fromJson(json, ApiRequest.class);
            if (request == null || request.getCommand() == null || request.getCommand().isBlank()) {
                throw new ApiException(400, "В запросе отсутствует обязательное поле command");
            }
            return request;
        } catch (JsonSyntaxException ex) {
            throw new ApiException(400, "Некорректный формат JSON: " + ex.getMessage());
        }
    }

    public static String toJson(Object value) {
        return GSON.toJson(value);
    }

    public static String toPrettyJson(Object value) {
        return PRETTY_GSON.toJson(value);
    }

    public static Gson gson() {
        return GSON;
    }
}