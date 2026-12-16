package ru.sut.malldocs;

import org.junit.jupiter.api.Test;
import ru.sut.malldocs.model.ChargePayment;
import ru.sut.malldocs.model.LeaseContract;
import ru.sut.malldocs.model.Premise;
import ru.sut.malldocs.service.ReportService;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReportServiceTest {

    @Test
    void buildsOccupancyCsvWithBomAndEscapedValues() {
        ReportService service = new ReportService();
        Premise p = new Premise();
        p.setRoomNumber("101");
        p.setFloor(1);
        p.setAreaSqm(120.5);
        p.setPurpose("Магазин \"Люкс\"");
        p.setBaseRatePerSqm(3000.0);
        p.setMonthlyRate(361500.0);
        p.setStatus("OCCUPIED");

        String csv = service.buildPremiseOccupancyCsv(List.of(p));
        assertTrue(csv.startsWith("\uFEFF"));
        assertTrue(csv.contains("\"Магазин \"\"Люкс\"\"\""));
        assertTrue(csv.contains("361500.00"));
    }

    @Test
    void buildsContractsAndDebtCsvCorrectly() {
        ReportService service = new ReportService();

        LeaseContract c = new LeaseContract();
        c.setContractNumber("ДА-2026/001");
        c.setTenantName("ООО «Тест»");
        c.setPremiseNumber("201");
        c.setPremiseFloor(2);
        c.setStartDate("2026-01-01");
        c.setEndDate("2026-12-31");
        c.setMonthlyRent(150000.0);
        c.setStatus("ACTIVE");

        String contractsCsv = service.buildContractsCsv(List.of(c));
        assertTrue(contractsCsv.contains("\"ДА-2026/001\""));
        assertTrue(contractsCsv.contains("150000.00"));

        ChargePayment cp1 = new ChargePayment();
        cp1.setTenantName("ООО «Тест»");
        cp1.setChargeAmount(100000.0);
        cp1.setPaidAmount(40000.0);
        cp1.setDebtAmount(60000.0);

        ChargePayment cp2 = new ChargePayment();
        cp2.setTenantName("ООО «Тест»");
        cp2.setChargeAmount(50000.0);
        cp2.setPaidAmount(50000.0);
        cp2.setDebtAmount(0.0);

        String debtCsv = service.buildDebtReportCsv(List.of(cp1, cp2));
        assertTrue(debtCsv.contains("\"ООО «Тест»\";150000.00;90000.00;60000.00"));
    }

    @Test
    void csvCellHandlesNullAndQuotes() {
        assertEquals("\"\"", ReportService.csvCell(null));
        assertEquals("\"a\"\"b\"", ReportService.csvCell("a\"b"));
    }
}