package dev.nano.sbot.integration.valueedge.model;

import java.util.List;

/**
 * Represents a ticket in Value Edge (OpenText).
 */
public class ValueEdgeTicket {
    private String id;
    private String title;
    private String description;
    private String status;
    private String priority;
    private String assignee; // User email or name
    private String acceptanceCriteria;
    private List<ValueEdgeComment> comments;
    private String webUrl;

    public ValueEdgeTicket() {
    }

    public ValueEdgeTicket(String id, String title, String description, String webUrl) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.webUrl = webUrl;
    }

    public String getId() {
        return id;
    }

    public String getAcceptanceCriteria() {
        return acceptanceCriteria;
    }

    public void setAcceptanceCriteria(String acceptanceCriteria) {
        this.acceptanceCriteria = acceptanceCriteria;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getPriority() {
        return priority;
    }

    public void setPriority(String priority) {
        this.priority = priority;
    }

    public String getAssignee() {
        return assignee;
    }

    public void setAssignee(String assignee) {
        this.assignee = assignee;
    }

    public List<ValueEdgeComment> getComments() {
        return comments;
    }

    public void setComments(List<ValueEdgeComment> comments) {
        this.comments = comments;
    }

    public String getWebUrl() {
        return webUrl;
    }

    public void setWebUrl(String webUrl) {
        this.webUrl = webUrl;
    }
}
