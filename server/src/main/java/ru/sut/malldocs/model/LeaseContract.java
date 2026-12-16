package ru.sut.malldocs.model;

/**
 * Сущность «Договор аренды».
 */
public class LeaseContract {
    private long id;
    private String contractNumber;
    private long tenantId;
    private String tenantName;
    private long premiseId;
    private String premiseNumber;
    private int premiseFloor;
    private String startDate;
    private String endDate;
    private double monthlyRent;
    private String paymentTerms;
    private String status; // DRAFT, ACTIVE, EXPIRED, TERMINATED
    private int version;
    private String createdAt;

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public String getContractNumber() { return contractNumber; }
    public void setContractNumber(String contractNumber) { this.contractNumber = contractNumber; }

    public long getTenantId() { return tenantId; }
    public void setTenantId(long tenantId) { this.tenantId = tenantId; }

    public String getTenantName() { return tenantName; }
    public void setTenantName(String tenantName) { this.tenantName = tenantName; }

    public long getPremiseId() { return premiseId; }
    public void setPremiseId(long premiseId) { this.premiseId = premiseId; }

    public String getPremiseNumber() { return premiseNumber; }
    public void setPremiseNumber(String premiseNumber) { this.premiseNumber = premiseNumber; }

    public int getPremiseFloor() { return premiseFloor; }
    public void setPremiseFloor(int premiseFloor) { this.premiseFloor = premiseFloor; }

    public String getStartDate() { return startDate; }
    public void setStartDate(String startDate) { this.startDate = startDate; }

    public String getEndDate() { return endDate; }
    public void setEndDate(String endDate) { this.endDate = endDate; }

    public double getMonthlyRent() { return monthlyRent; }
    public void setMonthlyRent(double monthlyRent) { this.monthlyRent = monthlyRent; }

    public String getPaymentTerms() { return paymentTerms; }
    public void setPaymentTerms(String paymentTerms) { this.paymentTerms = paymentTerms; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
}
