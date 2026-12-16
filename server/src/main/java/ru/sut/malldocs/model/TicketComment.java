package ru.sut.malldocs.model;

/**
 * Комментарий в истории обращения арендатора.
 */
public class TicketComment {
    private long id;
    private long ticketId;
    private long authorUserId;
    private String authorName;
    private String authorRole;
    private String message;
    private String createdAt;

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public long getTicketId() { return ticketId; }
    public void setTicketId(long ticketId) { this.ticketId = ticketId; }

    public long getAuthorUserId() { return authorUserId; }
    public void setAuthorUserId(long authorUserId) { this.authorUserId = authorUserId; }

    public String getAuthorName() { return authorName; }
    public void setAuthorName(String authorName) { this.authorName = authorName; }

    public String getAuthorRole() { return authorRole; }
    public void setAuthorRole(String authorRole) { this.authorRole = authorRole; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
}
