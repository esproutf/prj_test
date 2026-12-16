package ru.sut.malldocs.model;

/**
 * Запись отдельного платежа (в том числе частичного) по арендному начислению.
 */
public class PaymentTransaction {
    private long id;
    private long chargeId;
    private double amount;
    private String paidDate;
    private String notes;
    private Long recordedBy;
    private String recordedByName;
    private String createdAt;

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public long getChargeId() { return chargeId; }
    public void setChargeId(long chargeId) { this.chargeId = chargeId; }

    public double getAmount() { return amount; }
    public void setAmount(double amount) { this.amount = amount; }

    public String getPaidDate() { return paidDate; }
    public void setPaidDate(String paidDate) { this.paidDate = paidDate; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    public Long getRecordedBy() { return recordedBy; }
    public void setRecordedBy(Long recordedBy) { this.recordedBy = recordedBy; }

    public String getRecordedByName() { return recordedByName; }
    public void setRecordedByName(String recordedByName) { this.recordedByName = recordedByName; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
}
