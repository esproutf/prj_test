package ru.sut.malldocs.service;

import ru.sut.malldocs.model.AuditLog;
import ru.sut.malldocs.model.ChargePayment;
import ru.sut.malldocs.model.LeaseContract;
import ru.sut.malldocs.model.Premise;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Сервис формирования аналитических отчётов и экспорта данных в CSV.
 * Все CSV-файлы начинаются с маркера последовательности байтов UTF-8 BOM (\uFEFF)
 * для корректного открытия в Microsoft Excel и сторонних табличных процессорах.
 */
public class ReportService {

    private static class TenantDebtRow {
        final String tenantName;
        double charged;
        double paid;
        double debt;

        TenantDebtRow(String tenantName) {
            this.tenantName = tenantName != null ? tenantName : "Не указан";
        }
    }

    public String buildPremiseOccupancyCsv(List<Premise> premises) {
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Номер помещения;Этаж;Площадь (кв.м);Назначение;Ставка за кв.м;Месячная ставка;Статус\n");
        if (premises != null) {
            for (Premise p : premises) {
                sb.append(csvCell(p.getRoomNumber())).append(';')
                  .append(p.getFloor()).append(';')
                  .append(String.format(Locale.US, "%.2f", p.getAreaSqm())).append(';')
                  .append(csvCell(p.getPurpose())).append(';')
                  .append(String.format(Locale.US, "%.2f", p.getBaseRatePerSqm())).append(';')
                  .append(String.format(Locale.US, "%.2f", p.getMonthlyRate())).append(';')
                  .append(csvCell(p.getStatus())).append('\n');
            }
        }
        return sb.toString();
    }

    public String buildContractsCsv(List<LeaseContract> contracts) {
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Номер договора;Арендатор;Помещение;Этаж;Дата начала;Дата окончания;Арендная плата;Статус\n");
        if (contracts != null) {
            for (LeaseContract c : contracts) {
                sb.append(csvCell(c.getContractNumber())).append(';')
                  .append(csvCell(c.getTenantName())).append(';')
                  .append(csvCell(c.getPremiseNumber())).append(';')
                  .append(c.getPremiseFloor()).append(';')
                  .append(csvCell(c.getStartDate())).append(';')
                  .append(csvCell(c.getEndDate())).append(';')
                  .append(String.format(Locale.US, "%.2f", c.getMonthlyRent())).append(';')
                  .append(csvCell(c.getStatus())).append('\n');
            }
        }
        return sb.toString();
    }

    public String buildDebtReportCsv(List<ChargePayment> charges) {
        Map<Long, TenantDebtRow> byTenant = new LinkedHashMap<>();
        if (charges != null) {
            for (ChargePayment cp : charges) {
                long key = cp.getTenantId();
                TenantDebtRow row = byTenant.computeIfAbsent(
                        key,
                        k -> new TenantDebtRow(cp.getTenantName())
                );
                row.charged += cp.getChargeAmount();
                row.paid += cp.getPaidAmount();
                row.debt += cp.getDebtAmount();
            }
        }

        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Арендатор;Начислено;Оплачено;Остаток задолженности\n");
        for (TenantDebtRow row : byTenant.values()) {
            sb.append(csvCell(row.tenantName)).append(';')
              .append(String.format(Locale.US, "%.2f", row.charged)).append(';')
              .append(String.format(Locale.US, "%.2f", row.paid)).append(';')
              .append(String.format(Locale.US, "%.2f", row.debt)).append('\n');
        }
        return sb.toString();
    }

    public String buildAuditCsv(List<AuditLog> logs) {
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("ID;Время;Пользователь;Роль;Действие;Сущность;ID сущности;Подробности;IP-адрес\n");
        if (logs != null) {
            for (AuditLog log : logs) {
                sb.append(log.getId()).append(';')
                  .append(csvCell(log.getCreatedAt())).append(';')
                  .append(csvCell(log.getUserLogin())).append(';')
                  .append(csvCell(log.getUserRole())).append(';')
                  .append(csvCell(log.getAction())).append(';')
                  .append(csvCell(log.getEntityType())).append(';')
                  .append(log.getEntityId() != null ? log.getEntityId() : "").append(';')
                  .append(csvCell(log.getDetails())).append(';')
                  .append(csvCell(log.getIpAddress())).append('\n');
            }
        }
        return sb.toString();
    }

    public String buildAuditLogCsv(List<AuditLog> logs) {
        return buildAuditCsv(logs);
    }

    public static String csvCell(String value) {
        if (value == null) {
            return "\"\"";
        }
        String escaped = value.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }
}