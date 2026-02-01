package dev.nano.sbot.repository;

import dev.nano.sbot.entity.Message;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for message entity operations.
 * Manages individual messages within conversations.
 * 
 * @author vvarakavi
 * @since 1.0
 */
public interface MessageRepository extends JpaRepository<Message, Long> {
}
