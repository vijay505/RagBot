package dev.nano.sbot.dto;

import lombok.Data;

/**
 * Response DTO for chat/ask endpoints.
 * Returns both the answer and the conversationId for tracking.
 */
@Data
public class ChatResponse {
    private String answer;
    private Long conversationId;
    
    public ChatResponse(String answer, Long conversationId) {
        this.answer = answer;
        this.conversationId = conversationId;
    }
    
    // For backward compatibility - answer only
    public ChatResponse(String answer) {
        this.answer = answer;
        this.conversationId = null;
    }

    public String getAnswer() {
        return answer;
    }

    public void setAnswer(String answer) {
        this.answer = answer;
    }

    public Long getConversationId() {
        return conversationId;
    }

    public void setConversationId(Long conversationId) {
        this.conversationId = conversationId;
    }
}
