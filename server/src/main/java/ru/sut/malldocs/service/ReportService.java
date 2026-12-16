package ru.sut.malldocs.service;

import ru.sut.malldocs.model.ChargePayment;
import ru.sut.malldocs.model.LeaseContract;
import ru.sut.malldocs.model.Premise;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Сервис формирования аналитических отчётов и экспорта в CSV.
 */
public class ReportService {

    public String buildPremiseOccupancyCsv(List<Premise> premises) {
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Номер помещения;Этаж;Площадь (кв.м);Назначение;Ставка за кв.м;Месячная ставка;Статус\n");
        for (Premise p : premises) {
            sb.append(csvCell(p.getRoomNumber())).append(';')
              .append(p.getFloor()).append(';')
              .append(String.format(java.util.Locale.US, "%.2f", p.getAreaSqm())).append(';')
              .append(csvCell(p.getPurpose())).append(';')
              .append(String.format(java.util.Locale.US, "%.2f", p.getBaseRatePerSqm())).append(';')
              .append(String.format(java.util.Locale.US, "%.2f", p.getMonthlyRate())).append(';')
              .append(csvCell(p.getStatus())).append('\n');
        }
        return sb.toString();
    }

    public String buildContractsCsv(List<LeaseContract> contracts) {
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Номер договора;Арендатор;Помещение;Этаж;Дата начала;Дата окончания;Арендная плата;Статус\n");
        for (LeaseContract c : contracts) {
            sb.append(csvCell(c.getContractNumber())).append(';')
              .append(csvCell(c.getTenantName())).append(';')
              .append(csvCell(c.getPremiseNumber())).append(';')
              .append(c.getPremiseFloor()).append(';')
              .append(csvCell(c.getStartDate())).append(';')
              .append(csvCell(c.getEndDate())).append(';')
              .append(String.format(java.util.Locale.US, "%.2f", c.getMonthlyRent())).append(';')
              .append(csvCell(c.getStatus())).append('\n');
        }
        return sb.toString();
    }

    public String buildDebtReportCsv(List<ChargePayment> charges) {
        Map<String, double[]> byTenant = new LinkedHashMap<>();
        for (ChargePayment cp : charges) {
            double[] agg = byTenant.computeIfAbsent(cp.getTenantName(), k -> new double[3]);
            agg[0] += cp.getChargeAmount();
            agg[1] += cp.getPaidAmount();
            agg[2] += cp.getDebtAmount();
        }
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Арендатор;Начислено;Оплачено;Остаток задолженности\n");
        for (Map.Entry<String, double[]> entry : byTenant.entrySet()) {
            double[] v = entry.getValue();
            sb.append(csvCell(entry.getKey())).append(';')
              .append(String.format(java.util.Locale.US, "%.2f", v[0])).append(';')
              .append(String.format(java.util.Locale.US, "%.2f", v[1])).append(';')
              .append(String.format(java.util.Locale.US, "%.2f", v[2])).append('\n');
        }
        return sb.toString();
    }

    public static String csvCell(String value) {
        if (value == null) {
            return "\"\"";
        }
        String escaped = value.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }
}
