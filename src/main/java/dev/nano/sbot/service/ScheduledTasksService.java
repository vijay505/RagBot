package dev.nano.sbot.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Scheduled tasks service for automatic maintenance operations.
 * Handles conversation cleanup, cache maintenance, and periodic housekeeping.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
@EnableScheduling
@ConditionalOnProperty(
    name = "sbot.scheduling.enabled",
    havingValue = "true",
    matchIfMissing = true
)
public class ScheduledTasksService {
    private static final Logger log = LoggerFactory.getLogger(ScheduledTasksService.class);

    private final ConversationMemoryService conversationMemoryService;

    @Value("${sbot.cleanup.retention-days:30}")
    private int retentionDays;

    public ScheduledTasksService(ConversationMemoryService conversationMemoryService) {
        this.conversationMemoryService = conversationMemoryService;
    }

    /**
     * Cleanup expired conversations daily.
     * Schedule is configurable via sbot.cleanup.cron (default 2 AM)
     * Can be disabled via sbot.cleanup.enabled=false
     */
    @Scheduled(cron = "${sbot.cleanup.cron:0 0 2 * * *}")
    @ConditionalOnProperty(name = "sbot.cleanup.enabled", havingValue = "true", matchIfMissing = true)
    public void cleanupExpiredConversations() {
        log.info("Starting scheduled cleanup of expired conversations (retention: {} days)...", retentionDays);

        try {
            int removed = conversationMemoryService.cleanupExpiredSessions(retentionDays);
            log.info("Scheduled cleanup completed. Sessions affected: {}", removed);
        } catch (Exception e) {
            log.error("Error during scheduled conversation cleanup: {}", e.getMessage(), e);
        }
    }

    /**
     * Log conversation statistics every 6 hours for monitoring.
     * Runs at minute 0 past every 6th hour.
     * Can be disabled via sbot.stats.enabled=false
     */
    @Scheduled(cron = "${sbot.stats.cron:0 0 */6 * * *}")
    @ConditionalOnProperty(name = "sbot.stats.enabled", havingValue = "true", matchIfMissing = true)
    public void logConversationStats() {
        try {
            var stats = conversationMemoryService.getStats();
            log.info("Conversation stats: activeSessions={}, maxContextWindow={}",
                    stats.get("activeSessions"),
                    stats.get("maxContextWindow"));
        } catch (Exception e) {
            log.warn("Failed to log conversation stats: {}", e.getMessage());
        }
    }
}