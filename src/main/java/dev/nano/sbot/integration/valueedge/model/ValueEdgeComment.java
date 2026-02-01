package dev.nano.sbot.integration.valueedge.model;

import java.time.Instant;

/**
 * Represents a comment on a Value Edge ticket.
 */
public class ValueEdgeComment {
    private String id;
    private String author;
    private String content;
    private Instant createdAt;

    public ValueEdgeComment() {
    }

    public ValueEdgeComment(String author, String content, Instant createdAt) {
        this.author = author;
        this.content = content;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getAuthor() {
        return author;
    }

    public void setAuthor(String author) {
        this.author = author;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
