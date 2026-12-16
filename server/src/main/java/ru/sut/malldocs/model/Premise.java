package ru.sut.malldocs.model;

/**
 * Сущность «Помещение ТРЦ».
 */
public class Premise {
    private long id;
    private String roomNumber;
    private int floor;
    private double areaSqm;
    private String purpose;
    private double baseRatePerSqm;
    private double monthlyRate;
    private String status; // FREE, OCCUPIED, MAINTENANCE
    private int version;

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public String getRoomNumber() { return roomNumber; }
    public void setRoomNumber(String roomNumber) { this.roomNumber = roomNumber; }

    public int getFloor() { return floor; }
    public void setFloor(int floor) { this.floor = floor; }

    public double getAreaSqm() { return areaSqm; }
    public void setAreaSqm(double areaSqm) { this.areaSqm = areaSqm; }

    public String getPurpose() { return purpose; }
    public void setPurpose(String purpose) { this.purpose = purpose; }

    public double getBaseRatePerSqm() { return baseRatePerSqm; }
    public void setBaseRatePerSqm(double baseRatePerSqm) { this.baseRatePerSqm = baseRatePerSqm; }

    public double getMonthlyRate() { return monthlyRate; }
    public void setMonthlyRate(double monthlyRate) { this.monthlyRate = monthlyRate; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }
}
