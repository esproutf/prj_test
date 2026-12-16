package ru.sut.malldocs.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Сущность «Начисление и платёж».
 */
public class ChargePayment {
    private long id;
    private long contractId;
    private String contractNumber;
    private long tenantId;
    private String tenantName;
    private String period;
    private double chargeAmount;
    private double paidAmount;
    private double debtAmount;
    private String dueDate;
    private String paidDate;
    private String status; // UNPAID, PARTIAL, PAID, OVERDUE
    private String notes;
    private int version;
    private String createdAt;
    private List<PaymentTransaction> transactions = new ArrayList<>();

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public long getContractId() { return contractId; }
    public void setContractId(long contractId) { this.contractId = contractId; }

    public String getContractNumber() { return contractNumber; }
    public void setContractNumber(String contractNumber) { this.contractNumber = contractNumber; }

    public long getTenantId() { return tenantId; }
    public void setTenantId(long tenantId) { this.tenantId = tenantId; }

    public String getTenantName() { return tenantName; }
    public void setTenantName(String tenantName) { this.tenantName = tenantName; }

    public String getPeriod() { return period; }
    public void setPeriod(String period) { this.period = period; }

    public double getChargeAmount() { return chargeAmount; }
    public void setChargeAmount(double chargeAmount) { this.chargeAmount = chargeAmount; }

    public double getPaidAmount() { return paidAmount; }
    public void setPaidAmount(double paidAmount) { this.paidAmount = paidAmount; }

    public double getDebtAmount() { return debtAmount; }
    public void setDebtAmount(double debtAmount) { this.debtAmount = debtAmount; }

    public String getDueDate() { return dueDate; }
    public void setDueDate(String dueDate) { this.dueDate = dueDate; }

    public String getPaidDate() { return paidDate; }
    public void setPaidDate(String paidDate) { this.paidDate = paidDate; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public List<PaymentTransaction> getTransactions() { return transactions; }
    public void setTransactions(List<PaymentTransaction> transactions) { this.transactions = transactions; }
}
