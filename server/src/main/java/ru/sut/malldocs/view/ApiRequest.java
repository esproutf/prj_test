package ru.sut.malldocs.view;

import com.google.gson.JsonObject;

/**
 * DTO входящего JSON-запроса от клиента.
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
}
