package ru.sut.malldocs.view;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import ru.sut.malldocs.model.ModelException;

/**
 * DTO входящего JSON-запроса от клиента с типизированным извлечением параметров.
 */
public class ApiRequest {
    private String command;
    private String token;
    private JsonObject params;

    public String getCommand() {
        return command;
    }

    public void setCommand(String command) {
        this.command = command;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public JsonObject getParams() {
        return params != null ? params : new JsonObject();
    }

    public void setParams(JsonObject params) {
        this.params = params;
    }

    public boolean hasParam(String key) {
        JsonObject p = getParams();
        return p.has(key) && !p.get(key).isJsonNull();
    }

    public String requireString(String key, String message) throws ModelException {
        JsonObject p = getParams();
        if (!p.has(key) || p.get(key).isJsonNull()) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, message);
        }
        try {
            String val = p.get(key).getAsString().trim();
            if (val.isBlank()) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, message);
            }
            return val;
        } catch (RuntimeException ex) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, message);
        }
    }

    public String optionalString(String key, String defaultValue) throws ModelException {
        JsonObject p = getParams();
        if (!p.has(key) || p.get(key).isJsonNull()) {
            return defaultValue;
        }
        try {
            return p.get(key).getAsString().trim();
        } catch (RuntimeException ex) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Некорректное строковое значение поля " + key);
        }
    }

    public long requireLong(String key, String message) throws ModelException {
        JsonObject p = getParams();
        if (!p.has(key) || p.get(key).isJsonNull()) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, message);
        }
        try {
            return p.get(key).getAsLong();
        } catch (RuntimeException ex) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, message);
        }
    }

    public Long optionalLong(String key) throws ModelException {
        JsonElement el = getParams().get(key);
        if (el == null || el.isJsonNull()) {
            return null;
        }
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString() && el.getAsString().isBlank()) {
            return null;
        }
        try {
            return el.getAsLong();
        } catch (RuntimeException ex) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Некорректное числовое значение поля " + key);
        }
    }

    public int requireInt(String key, String message) throws ModelException {
        JsonObject p = getParams();
        if (!p.has(key) || p.get(key).isJsonNull()) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, message);
        }
        try {
            return p.get(key).getAsInt();
        } catch (RuntimeException ex) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, message);
        }
    }

    public Integer optionalInt(String key) throws ModelException {
        JsonElement el = getParams().get(key);
        if (el == null || el.isJsonNull()) {
            return null;
        }
        try {
            return el.getAsInt();
        } catch (RuntimeException ex) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Некорректное целое значение поля " + key);
        }
    }

    public int optionalInt(String key, int defaultValue) throws ModelException {
        Integer val = optionalInt(key);
        return val != null ? val : defaultValue;
    }

    public double requireDouble(String key, String message) throws ModelException {
        JsonObject p = getParams();
        if (!p.has(key) || p.get(key).isJsonNull()) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, message);
        }
        try {
            double val = p.get(key).getAsDouble();
            if (Double.isNaN(val) || Double.isInfinite(val)) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, message);
            }
            return val;
        } catch (RuntimeException ex) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, message);
        }
    }

    public Double optionalDouble(String key) throws ModelException {
        JsonElement el = getParams().get(key);
        if (el == null || el.isJsonNull()) {
            return null;
        }
        try {
            double val = el.getAsDouble();
            if (Double.isNaN(val) || Double.isInfinite(val)) {
                throw new ModelException(ModelException.Reason.BAD_REQUEST, "Некорректное числовое значение поля " + key);
            }
            return val;
        } catch (RuntimeException ex) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Некорректное числовое значение поля " + key);
        }
    }

    public boolean optionalBoolean(String key, boolean defaultValue) throws ModelException {
        Boolean val = optionalBooleanObject(key);
        return val != null ? val : defaultValue;
    }

    public Boolean optionalBooleanObject(String key) throws ModelException {
        JsonElement el = getParams().get(key);
        if (el == null || el.isJsonNull()) {
            return null;
        }
        try {
            return el.getAsBoolean();
        } catch (RuntimeException ex) {
            throw new ModelException(ModelException.Reason.BAD_REQUEST, "Некорректное логическое значение поля " + key);
        }
    }
}
