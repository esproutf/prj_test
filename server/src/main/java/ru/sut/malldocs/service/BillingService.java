package ru.sut.malldocs.service;

import ru.sut.malldocs.model.ChargePayment;
import ru.sut.malldocs.util.ApiException;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * Сервис расчётов по арендным начислениям и платежам.
 */
public class BillingService {

    public ChargePayment applyPayment(ChargePayment current, double paymentDelta, String paidDate, String notes) {
        if (paymentDelta <= 0) {
            throw new ApiException(400, "Сумма платежа должна быть больше нуля");
        }
        double updatedPaid = roundMoney(current.getPaidAmount() + paymentDelta);
        if (updatedPaid > current.getChargeAmount() + 0.01) {
            throw new ApiException(400, "Сумма оплаты превышает сумму начисления");
        }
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
