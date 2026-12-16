package ru.sut.malldocs.controller;

import ru.sut.malldocs.model.ModelException;
import ru.sut.malldocs.model.SessionInfo;
import ru.sut.malldocs.service.AuthService;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;
import ru.sut.malldocs.view.ResponseView;

/**
 * Контроллер аутентификации, смены пароля и проверки соединения (строгий MVC).
 */
public class AuthController {
    private final AuthService authService;
    private final ResponseView view;

    public AuthController(AuthService authService, ResponseView view) {
        this.authService = authService;
        this.view = view;
    }

    public ApiResponse ping() {
        return view.sendPing(authService.getMaxUploadBytes());
    }

    public ApiResponse login(ApiRequest req, String clientIp) throws ModelException {
        String login = req.requireString("login", "Логин обязателен");
        String password = req.requireString("password", "Пароль обязателен");
        AuthService.LoginResult res = authService.login(login, password, clientIp);
        return view.sendLogin(res.token(), res.user(), authService.getMaxUploadBytes());
    }

    public ApiResponse logout(ApiRequest req, SessionInfo session, String clientIp) {
        authService.logout(req.getToken(), session, clientIp);
        return view.ok("Сессия завершена", null);
    }

    public ApiResponse whoAmI(SessionInfo session) throws ModelException {
        return view.sendUser(authService.whoAmI(session));
    }

    public ApiResponse changePassword(ApiRequest req, SessionInfo session, String clientIp) throws ModelException {
        String oldPassword = req.requireString("oldPassword", "Укажите текущий пароль");
        String newPassword = req.requireString("newPassword", "Укажите новый пароль");
        authService.changePassword(session, oldPassword, newPassword, clientIp);
        return view.ok("Пароль успешно изменён", null);
    }
}
