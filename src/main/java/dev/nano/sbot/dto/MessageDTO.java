package dev.nano.sbot.dto;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class MessageDTO {
    private String role;
    private String content;
    private LocalDateTime timestamp;
    
    public MessageDTO(String role, String content, LocalDateTime timestamp) {
        this.role = role;
        this.content = content;
        this.timestamp = timestamp;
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

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(LocalDateTime timestamp) {
        this.timestamp = timestamp;
    }
}
