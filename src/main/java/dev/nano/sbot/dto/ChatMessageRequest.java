package dev.nano.sbot.dto;

public class ChatMessageRequest {
    private String role;
    private String content;
    private String username;

    public ChatMessageRequest() {
    }

    public ChatMessageRequest(String role, String content, String username) {
        this.role = role;
        this.content = content;
        this.username = username;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }
}
