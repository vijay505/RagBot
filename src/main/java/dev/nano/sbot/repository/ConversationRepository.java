package dev.nano.sbot.repository;

import dev.nano.sbot.entity.Conversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

/**
 * Repository for conversation entity operations.
 * Manages chat conversation persistence and cleanup.
 * 
 * @author vvarakavi
 * @since 1.0
 */
public interface ConversationRepository extends JpaRepository<Conversation, Long> {
    List<Conversation> findByUsername(String username);
    void deleteByLastActivityBefore(java.time.LocalDateTime timestamp);
    
    /**
     * Count conversations older than a given timestamp
     */
    long countByLastActivityBefore(java.time.LocalDateTime timestamp);
    
    /**
     * Delete conversations older than a given timestamp and return count
     */
    @Modifying
    @Query("DELETE FROM Conversation c WHERE c.lastActivity < :cutoff")
    int deleteExpiredConversations(@Param("cutoff") java.time.LocalDateTime cutoff);
}
