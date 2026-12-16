package ru.sut.malldocs.model;

/**
 * Сущность «Элемент справочника» (типы документов, назначение помещений, категории арендаторов).
 */
public class DirectoryItem {
    private long id;
    private String dirType;
    private String code;
    private String name;
    private String description;
    private boolean active;
    private int version;

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public String getDirType() { return dirType; }
    public void setDirType(String dirType) { this.dirType = dirType; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }
}
