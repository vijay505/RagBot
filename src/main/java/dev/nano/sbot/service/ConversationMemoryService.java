package dev.nano.sbot.service;

import dev.nano.sbot.entity.Conversation;
import dev.nano.sbot.entity.Message;
import dev.nano.sbot.repository.ConversationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Service to manage conversation memory for contextual follow-up questions.
 * Persists conversation history to the database and implements conversation limits.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class ConversationMemoryService {

    private static final Logger log = LoggerFactory.getLogger(ConversationMemoryService.class);
    
    // Configuration
    private static final int MAX_CONTEXT_WINDOW = 20; // Number of messages to include in LLM context
    
    // Conversation limits (similar to ChatGPT/Claude)
    private static final int MAX_MESSAGES_PER_CONVERSATION = 100; // Max user+assistant messages per conversation
    private static final int MAX_ESTIMATED_TOKENS_PER_CONVERSATION = 32000; // Approximate token limit
    private static final double CHARS_PER_TOKEN_ESTIMATE = 4.0; // Rough estimate: 1 token ~ 4 chars
    
    private final ConversationRepository conversationRepository;
    private final dev.nano.sbot.repository.MessageRepository messageRepository;

    public ConversationMemoryService(ConversationRepository conversationRepository, dev.nano.sbot.repository.MessageRepository messageRepository) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
    }
    
    /**
     * Record a user message by conversationId (preferred method)
     * @return the conversationId for tracking
     */
    @Transactional
    public Long addUserMessageByConversationId(Long conversationId, String username, String content) {
        Conversation conversation;
        if (conversationId != null) {
            conversation = conversationRepository.findById(conversationId)
                .orElseGet(() -> {
                    log.info("ConversationId {} not found, creating new conversation", conversationId);
                    return createNewConversation(username);
                });
        } else {
            log.info("No conversationId provided, creating new conversation for user: {}", username);
            conversation = createNewConversation(username);
        }
        addMessage(conversation, "user", content);
        return conversation.getId();
    }
    
    /**
     * Record an assistant response by conversationId (preferred method)
     */
    @Transactional
    public void addAssistantMessageByConversationId(Long conversationId, String content) {
        if (conversationId == null) {
            log.warn("Cannot add assistant message without conversationId");
            return;
        }
        conversationRepository.findById(conversationId).ifPresent(conv -> {
            addMessage(conv, "assistant", content);
        });
    }
    
    /**
     * Create a new conversation for a user
     */
    @Transactional
    public Conversation createNewConversation(String username) {
        Conversation c = new Conversation();
        c.setUsername(username);
        c.setLastActivity(LocalDateTime.now());
        Conversation saved = conversationRepository.save(c);
        log.info("Created new conversation with id: {} for user: {}", saved.getId(), username);
        return saved;
    }
    
    private void addMessage(Conversation conversation, String role, String content) {
        Message message = new Message();
        message.setConversation(conversation);
        message.setRole(role);
        message.setContent(content);
        message.setTimestamp(LocalDateTime.now());
        
        // Explicitly save the message
        messageRepository.save(message);
        
        // Update conversation last activity
        conversation.setLastActivity(LocalDateTime.now());
        // Add to list to keep in-memory state consistent (though we reload from DB usually)
        conversation.getMessages().add(message);
        
        conversationRepository.saveAndFlush(conversation);
        log.info("Saved {} message to conversation {}: {} chars", role, conversation.getId(), content.length());
    }
    
    /**
     * Get conversation context by conversationId
     */
    @Transactional(readOnly = true)
    public String getConversationContextByConversationId(Long conversationId) {
        if (conversationId == null) return null;
        Optional<Conversation> conversationOpt = conversationRepository.findById(conversationId);
        return buildContextFromConversation(conversationOpt);
    }
    
    // Context limits for different message types
    private static final int USER_MESSAGE_MAX_CHARS = 500;
    private static final int ASSISTANT_MESSAGE_MAX_CHARS = 3000; // More generous for code reviews
    private static final int TOTAL_CONTEXT_MAX_CHARS = 12000; // Total context limit
    
    private String buildContextFromConversation(Optional<Conversation> conversationOpt) {
        if (conversationOpt.isEmpty() || conversationOpt.get().getMessages().isEmpty()) {
            return null;
        }
        
        Conversation conversation = conversationOpt.get();
        List<Message> messages = conversation.getMessages();
        
        StringBuilder context = new StringBuilder();
        context.append("Previous conversation context:\n");
        
        // Get last N messages for context
        int startIndex = Math.max(0, messages.size() - MAX_CONTEXT_WINDOW);
        
        for (int i = startIndex; i < messages.size(); i++) {
            Message msg = messages.get(i);
            String role = msg.getRole().equals("user") ? "User" : "Assistant";
            String content = msg.getContent();
            
            // Use different truncation limits based on role and content type
            int maxChars = role.equals("User") ? USER_MESSAGE_MAX_CHARS : ASSISTANT_MESSAGE_MAX_CHARS;
            
            // For GitLab reviews, extract key parts instead of simple truncation
            if (content.length() > maxChars) {
                if (isGitLabReview(content)) {
                    content = extractGitLabReviewContext(content, maxChars);
                } else {
                    content = content.substring(0, maxChars) + "...";
                }
            }
            context.append(role).append(": ").append(content).append("\n");
            
            // Check total context size to avoid memory issues
            if (context.length() > TOTAL_CONTEXT_MAX_CHARS) {
                context.append("\n[Earlier context truncated for brevity]\n");
                break;
            }
        }
        
        return context.toString();
    }
    
    /**
     * Check if content is a GitLab code review
     */
    private boolean isGitLabReview(String content) {
        return content.contains("**GitLab Merge Request Code Review**") 
            || content.contains("**GitLab Commit Code Review**")
            || content.contains("## Code Review Summary")
            || content.contains("## Files Changed")
            || content.contains("MR #");
    }
    
    /**
     * Extract key context from GitLab review for follow-up questions
     */
    private String extractGitLabReviewContext(String content, int maxChars) {
        StringBuilder extracted = new StringBuilder();
        
        // Extract the title
        int titleEnd = content.indexOf("\n\n");
        if (titleEnd > 0 && titleEnd < 200) {
            extracted.append(content.substring(0, titleEnd)).append("\n\n");
        }
        
        // Extract key sections: Summary, Files Changed, Issues Found
        String[] keySections = {
            "## Code Review Summary", "## Summary", 
            "## Files Changed", "## Changes Overview",
            "## Issues Found", "## Potential Issues", "## Recommendations",
            "## Security Concerns", "## Performance"
        };
        
        for (String section : keySections) {
            int sectionStart = content.indexOf(section);
            if (sectionStart >= 0) {
                int sectionEnd = findNextSection(content, sectionStart + section.length());
                String sectionContent = content.substring(sectionStart, Math.min(sectionEnd, sectionStart + 800));
                
                if (extracted.length() + sectionContent.length() < maxChars) {
                    extracted.append(sectionContent).append("\n");
                }
            }
        }
        
        // If we couldn't extract structured sections, fall back to smart truncation
        if (extracted.length() < 200) {
            // Take beginning and end (head + tail approach)
            int headSize = maxChars * 2 / 3;
            int tailSize = maxChars / 3;
            extracted = new StringBuilder();
            extracted.append(content.substring(0, Math.min(headSize, content.length())));
            if (content.length() > headSize + tailSize) {
                extracted.append("\n...[content truncated]...\n");
                extracted.append(content.substring(content.length() - tailSize));
            }
        }
        
        return extracted.toString();
    }
    
    /**
     * Find the start of the next markdown section
     */
    private int findNextSection(String content, int fromIndex) {
        int nextH2 = content.indexOf("\n## ", fromIndex);
        int nextH3 = content.indexOf("\n### ", fromIndex);
        int nextEnd = content.length();
        
        if (nextH2 > 0) nextEnd = Math.min(nextEnd, nextH2);
        if (nextH3 > 0) nextEnd = Math.min(nextEnd, nextH3);
        
        return nextEnd;
    }
    
    /**
     * Check if user has an active conversation by conversationId (preferred method)
     */
    @Transactional(readOnly = true)
    public boolean hasActiveConversationById(Long conversationId) {
        if (conversationId == null) return false;
        log.debug("Checking for active conversation with conversationId: {}", conversationId);
        Optional<Conversation> conv = conversationRepository.findById(conversationId);
        if (conv.isEmpty()) {
            log.debug("No conversation found in database for conversationId: {}", conversationId);
            return false;
        }
        boolean hasMessages = !conv.get().getMessages().isEmpty();
        log.debug("Found conversation for conversationId: {}, hasMessages: {}, messageCount: {}", 
                conversationId, hasMessages, conv.get().getMessages().size());
        return hasMessages;
    }
    
    /**
     * Check conversation limit by conversationId (preferred method)
     */
    @Transactional(readOnly = true)
    public boolean isConversationLimitReachedById(Long conversationId) {
        if (conversationId == null) return false;
        return conversationRepository.findById(conversationId)
                .map(this::checkConversationLimit)
                .orElse(false);
    }
    
    private boolean checkConversationLimit(Conversation conv) {
        int messageCount = conv.getMessages().size();
        int estimatedTokens = estimateTokenCount(conv);
        
        boolean limitReached = messageCount >= MAX_MESSAGES_PER_CONVERSATION 
                || estimatedTokens >= MAX_ESTIMATED_TOKENS_PER_CONVERSATION;
        
        if (limitReached) {
            log.info("Conversation limit reached for conversation {}: {} messages, ~{} tokens", 
                    conv.getId(), messageCount, estimatedTokens);
        }
        return limitReached;
    }
    
    /**
     * Get conversation usage statistics by conversationId (preferred method)
     */
    @Transactional(readOnly = true)
    public Map<String, Object> getConversationUsageById(Long conversationId) {
        Map<String, Object> usage = new LinkedHashMap<>();
        
        if (conversationId == null) {
            return usage;
        }
        
        conversationRepository.findById(conversationId).ifPresentOrElse(
                conv -> {
                    int messageCount = conv.getMessages().size();
                    int estimatedTokens = estimateTokenCount(conv);
                    int remainingMessages = Math.max(0, MAX_MESSAGES_PER_CONVERSATION - messageCount);
                    int remainingTokens = Math.max(0, MAX_ESTIMATED_TOKENS_PER_CONVERSATION - estimatedTokens);
                    
                    usage.put("conversationId", conversationId);
                    usage.put("messageCount", messageCount);
                    usage.put("maxMessages", MAX_MESSAGES_PER_CONVERSATION);
                    usage.put("remainingMessages", remainingMessages);
                    usage.put("estimatedTokens", estimatedTokens);
                    usage.put("maxTokens", MAX_ESTIMATED_TOKENS_PER_CONVERSATION);
                    usage.put("remainingTokens", remainingTokens);
                    usage.put("limitReached", messageCount >= MAX_MESSAGES_PER_CONVERSATION 
                            || estimatedTokens >= MAX_ESTIMATED_TOKENS_PER_CONVERSATION);
                    usage.put("usagePercentage", Math.min(100, 
                            Math.max((messageCount * 100) / MAX_MESSAGES_PER_CONVERSATION,
                                    (estimatedTokens * 100) / MAX_ESTIMATED_TOKENS_PER_CONVERSATION)));
                },
                () -> {} // Return empty map if not found
        );
        
        return usage;
    }
    
    /**
     * Estimate token count for a conversation (rough approximation)
     */
    private int estimateTokenCount(Conversation conversation) {
        return (int) conversation.getMessages().stream()
                .mapToInt(msg -> msg.getContent().length())
                .sum() / (int) CHARS_PER_TOKEN_ESTIMATE;
    }
    
    /**
     * Clear conversation by database ID (preferred method)
     */
    @Transactional
    public boolean clearSessionById(Long conversationId) {
        if (conversationId == null) return false;
        if (conversationRepository.existsById(conversationId)) {
            conversationRepository.deleteById(conversationId);
            log.info("Cleared conversation by id: {}", conversationId);
            return true;
        }
        return false;
    }

    /**
     * Clear all expired sessions (conversations older than 30 days).
     * Can be called periodically via scheduled task or manually.
     * @param retentionDays number of days to keep conversations
     * @return number of conversations deleted
     */
    @Transactional
    public int cleanupExpiredSessions(int retentionDays) {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);
        
        // First count how many will be deleted for logging
        long countToDelete = conversationRepository.countByLastActivityBefore(cutoff);
        log.info("Found {} expired conversations (older than {} days) to delete", countToDelete, retentionDays);
        
        if (countToDelete > 0) {
            // Use the custom query that returns the count
            int deleted = conversationRepository.deleteExpiredConversations(cutoff);
            log.info("Successfully deleted {} expired conversations", deleted);
            return deleted;
        }
        return 0;
    }
    
    /**
     * Get session statistics
     */
    public Map<String, Object> getStats() {
        Map<String, Object> stats = new LinkedHashMap<>();
        long count = conversationRepository.count();
        stats.put("activeSessions", count);
        stats.put("maxContextWindow", MAX_CONTEXT_WINDOW);
        return stats;
    }
    
    /**
     * Get conversation by database ID
     */
    @Transactional(readOnly = true)
    public dev.nano.sbot.dto.ConversationDTO getConversationById(Long id) {
        return conversationRepository.findById(id)
            .map(conv -> {
                List<dev.nano.sbot.dto.MessageDTO> messageDTOs = new ArrayList<>();
                for (Message msg : conv.getMessages()) {
                    messageDTOs.add(new dev.nano.sbot.dto.MessageDTO(
                        msg.getRole(),
                        msg.getContent(),
                        msg.getTimestamp()
                    ));
                }
                return new dev.nano.sbot.dto.ConversationDTO(
                    conv.getId(),
                    conv.getLastActivity(),
                    messageDTOs
                );
            })
            .orElse(null);
    }

    /**
     * Get all conversations for a specific user (mapped to DTOs)
     */
    @Transactional(readOnly = true)
    public List<dev.nano.sbot.dto.ConversationDTO> getUserConversations(String username) {
        List<Conversation> conversations;
        if (username != null && !username.isEmpty()) {
            conversations = conversationRepository.findByUsername(username);
        } else {
            // For anonymous or admin, maybe return all? Or just anonymous ones?
            // For now, let's return all if no username provided (backward compatibility)
            conversations = conversationRepository.findAll();
        }
        
        List<dev.nano.sbot.dto.ConversationDTO> dtos = new ArrayList<>();
        
        for (Conversation conv : conversations) {
            List<dev.nano.sbot.dto.MessageDTO> messageDTOs = new ArrayList<>();
            for (Message msg : conv.getMessages()) {
                messageDTOs.add(new dev.nano.sbot.dto.MessageDTO(
                    msg.getRole(),
                    msg.getContent(),
                    msg.getTimestamp()
                ));
            }
            dtos.add(new dev.nano.sbot.dto.ConversationDTO(
                conv.getId(),
                conv.getLastActivity(),
                messageDTOs
            ));
        }
        // Sort by last activity descending
        dtos.sort((a, b) -> b.getLastActivity().compareTo(a.getLastActivity()));
        return dtos;
    }
}
