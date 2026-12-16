package ru.sut.malldocs;

import org.junit.jupiter.api.Test;
import ru.sut.malldocs.model.ChargePayment;
import ru.sut.malldocs.service.BillingService;
import ru.sut.malldocs.util.ApiException;

import static org.junit.jupiter.api.Assertions.*;

class BillingServiceTest {

    @Test
    void applyPartialAndFullPaymentsUpdatesDebtAndStatus() {
        BillingService service = new BillingService();
        ChargePayment cp = new ChargePayment();
        cp.setChargeAmount(100000.0);
        cp.setPaidAmount(0.0);
        cp.setDebtAmount(100000.0);
        cp.setDueDate("2099-12-31");
        cp.setStatus("UNPAID");

        service.applyPayment(cp, 40000.0, "2026-12-10", "Первый транш");
        assertEquals(40000.0, cp.getPaidAmount(), 0.01);
        assertEquals(60000.0, cp.getDebtAmount(), 0.01);
        assertEquals("PARTIAL", cp.getStatus());

        service.applyPayment(cp, 60000.0, "2026-12-12", "Закрытие счёта");
        assertEquals(100000.0, cp.getPaidAmount(), 0.01);
        assertEquals(0.0, cp.getDebtAmount(), 0.01);
        assertEquals("PAID", cp.getStatus());
    }

    @Test
    void applyOverpaymentThrowsApiException() {
        BillingService service = new BillingService();
        ChargePayment cp = new ChargePayment();
        cp.setChargeAmount(50000.0);
        cp.setPaidAmount(20000.0);
        cp.setDebtAmount(30000.0);
        cp.setDueDate("2099-12-31");

        assertThrows(ApiException.class, () -> service.applyPayment(cp, 35000.0, "2026-12-10", "Переплата"));
    }
}
