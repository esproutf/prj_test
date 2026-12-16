package ru.sut.malldocs.controller;

import ru.sut.malldocs.model.*;
import ru.sut.malldocs.service.MallOperationsService;
import ru.sut.malldocs.view.ApiRequest;
import ru.sut.malldocs.view.ApiResponse;
import ru.sut.malldocs.view.ResponseView;

/**
 * Контроллер операционной деятельности ТРЦ (строгий MVC).
 */
public class MallOperationsController {
    private final MallOperationsService service;
    private final ResponseView view;

    public MallOperationsController(MallOperationsService service, ResponseView view) {
        this.service = service;
        this.view = view;
    }

    public ApiResponse dashboardSummary(SessionInfo session) throws ModelException {
        return view.ok(service.dashboardSummary(session));
    }

    public ApiResponse listTenants(ApiRequest req) throws ModelException {
        return view.ok(service.listTenants(
                req.optionalString("search", null),
                req.optionalString("category", null),
                req.optionalString("status", null)
        ));
    }

    public ApiResponse createTenant(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        Tenant created = service.createTenant(
                session,
                req.requireString("organizationName", "Наименование организации обязательно"),
                req.requireString("inn", "ИНН обязателен"),
                req.optionalString("kpp", null),
                req.requireString("contactPerson", "Контактное лицо обязательно"),
                req.requireString("phone", "Телефон обязателен"),
                req.requireString("email", "E-mail обязателен"),
                req.requireString("businessCategory", "Категория бизнеса обязательна"),
                req.optionalString("status", "ACTIVE"),
                ip
        );
        return view.ok("Карточка арендатора создана", created);
    }

    public ApiResponse updateTenant(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        Tenant updated = service.updateTenant(
                session,
                req.requireLong("id", "ID арендатора обязателен"),
                req.requireInt("version", "Версия записи обязательна"),
                req.optionalString("organizationName", null),
                req.optionalString("inn", null),
                req.hasParam("kpp"),
                req.optionalString("kpp", null),
                req.optionalString("contactPerson", null),
                req.optionalString("phone", null),
                req.optionalString("email", null),
                req.optionalString("businessCategory", null),
                req.optionalString("status", null),
                ip
        );
        return view.ok("Карточка арендатора обновлена", updated);
    }

    public ApiResponse deleteTenant(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        service.deleteTenant(session, req.requireLong("id", "ID арендатора обязателен"), ip);
        return view.ok("Арендатор удалён", null);
    }

    public ApiResponse listPremises(ApiRequest req) throws ModelException {
        return view.ok(service.listPremises(
                req.optionalInt("floor"),
                req.optionalString("status", null)
        ));
    }

    public ApiResponse createPremise(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        Premise created = service.createPremise(
                session,
                req.requireString("roomNumber", "Номер помещения обязателен"),
                req.requireInt("floor", "Этаж обязателен"),
                req.requireDouble("areaSqm", "Площадь обязательна"),
                req.requireString("purpose", "Назначение обязательно"),
                req.requireDouble("baseRatePerSqm", "Ставка за кв.м обязательна"),
                req.optionalDouble("monthlyRate"),
                req.optionalString("status", "FREE"),
                ip
        );
        return view.ok("Помещение добавлено", created);
    }

    public ApiResponse updatePremise(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        Premise updated = service.updatePremise(
                session,
                req.requireLong("id", "ID помещения обязателен"),
                req.requireInt("version", "Версия записи обязательна"),
                req.optionalString("roomNumber", null),
                req.optionalInt("floor"),
                req.optionalDouble("areaSqm"),
                req.optionalString("purpose", null),
                req.optionalDouble("baseRatePerSqm"),
                req.optionalDouble("monthlyRate"),
                req.optionalString("status", null),
                ip
        );
        return view.ok("Помещение обновлено", updated);
    }

    public ApiResponse listContracts(ApiRequest req, SessionInfo session) throws ModelException {
        return view.ok(service.listContracts(
                session,
                req.optionalLong("tenantId"),
                req.optionalString("status", null)
        ));
    }

    public ApiResponse createContract(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        LeaseContract created = service.createContract(
                session,
                req.requireString("contractNumber", "Номер договора обязателен"),
                req.requireLong("tenantId", "Выберите арендатора"),
                req.requireLong("premiseId", "Выберите помещение"),
                req.requireString("startDate", "Дата начала обязательна"),
                req.requireString("endDate", "Дата окончания обязательна"),
                req.requireDouble("monthlyRent", "Арендная плата обязательна"),
                req.requireString("paymentTerms", "Порядок расчётов обязателен"),
                req.optionalString("status", "ACTIVE"),
                ip
        );
        return view.ok("Договор аренды оформлен", created);
    }

    public ApiResponse updateContract(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        LeaseContract updated = service.updateContract(
                session,
                req.requireLong("id", "ID договора обязателен"),
                req.requireInt("version", "Версия записи обязательна"),
                req.optionalString("startDate", null),
                req.optionalString("endDate", null),
                req.optionalDouble("monthlyRent"),
                req.optionalString("paymentTerms", null),
                req.optionalString("status", null),
                ip
        );
        return view.ok("Договор обновлён", updated);
    }

    public ApiResponse renewContract(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        LeaseContract renewed = service.renewContract(
                session,
                req.requireLong("id", "ID договора обязателен"),
                req.requireInt("version", "Версия записи обязательна"),
                req.requireString("newEndDate", "Новая дата окончания обязательна"),
                req.optionalDouble("monthlyRent"),
                req.optionalString("paymentTerms", null),
                ip
        );
        return view.ok("Договор аренды продлён до " + renewed.getEndDate(), renewed);
    }

    public ApiResponse terminateContract(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        LeaseContract updated = service.terminateContract(
                session,
                req.requireLong("id", "ID договора обязателен"),
                req.requireInt("version", "Версия записи обязательна"),
                ip
        );
        return view.ok("Договор расторгнут", updated);
    }

    public ApiResponse deleteContract(ApiRequest req, SessionInfo session, String ip) throws ModelException {
        service.deleteContract(session, req.requireLong("id", "ID договора обязателен"), ip);
        return view.ok("Договор удалён", null);
    }
}
