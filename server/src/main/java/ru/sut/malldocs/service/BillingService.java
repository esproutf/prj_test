package ru.sut.malldocs.service;

import ru.sut.malldocs.model.ChargePayment;
import ru.sut.malldocs.util.ApiException;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * Сервис расчётов по арендным начислениям и платежам.
 */
public class BillingService {
    public static final double MAX_MONEY_AMOUNT = 1_000_000_000.00;

    public ChargePayment applyPayment(ChargePayment current, double paymentDelta, String paidDate, String notes) {
        if (paymentDelta <= 0) {
            throw new ApiException(400, "Сумма платежа должна быть больше нуля");
        }
        if (paymentDelta > MAX_MONEY_AMOUNT) {
            throw new ApiException(400, "Сумма платежа не должна превышать 1 000 000 000 ₽");
        }
        double remaining = Math.max(0.0, roundMoney(current.getChargeAmount() - current.getPaidAmount()));
        if (paymentDelta > remaining + 0.009) {
            double overpay = roundMoney(paymentDelta - remaining);
            throw new ApiException(400, String.format(
                    Locale.US,
                    "Переплата на %.2f ₽: сумма платежа превышает остаток к оплате (%.2f ₽)",
                    overpay,
                    remaining
            ));
        }

        double updatedPaid = roundMoney(current.getPaidAmount() + paymentDelta);
        String resolvedPaidDate;
        if (paidDate == null || paidDate.isBlank()) {
            resolvedPaidDate = LocalDate.now().toString();
        } else {
            try {
                resolvedPaidDate = LocalDate.parse(paidDate.trim()).toString();
            } catch (DateTimeParseException ex) {
                throw new ApiException(400, "Некорректный формат даты оплаты (ожидается ГГГГ-ММ-ДД)");
            }
        }

        double updatedDebt = Math.max(0.0, roundMoney(current.getChargeAmount() - updatedPaid));
        String status = resolveStatus(current.getChargeAmount(), updatedPaid, current.getDueDate());

        current.setPaidAmount(updatedPaid);
        current.setDebtAmount(updatedDebt);
        current.setPaidDate(resolvedPaidDate);
        current.setStatus(status);
        if (notes != null && !notes.isBlank()) {
            current.setNotes(notes);
        }
        return current;
    }

    public static String resolveStatus(double chargeAmount, double paidAmount, String dueDateStr) {
        if (chargeAmount <= 0) {
            throw new ApiException(400, "Сумма начисления должна быть больше нуля");
        }
        double debt = roundMoney(chargeAmount - paidAmount);
        if (debt <= 0.009) {
            return "PAID";
        }
        if (dueDateStr != null && !dueDateStr.isBlank()) {
            try {
                LocalDate due = LocalDate.parse(dueDateStr.trim());
                if (LocalDate.now().isAfter(due)) {
                    return "OVERDUE";
                }
            } catch (DateTimeParseException ex) {
                throw new ApiException(400, "Некорректный формат срока оплаты (ожидается ГГГГ-ММ-ДД)");
            }
        }
        if (paidAmount > 0.009) {
            return "PARTIAL";
        }
        return "UNPAID";
    }

    public static double roundMoney(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
