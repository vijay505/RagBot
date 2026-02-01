package dev.nano.sbot.repository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Repository for vector embedding operations using PostgreSQL pgvector.
 * Provides CRUD operations for embeddings stored with JSONB metadata.
 * Uses native queries as langchain4j doesn't expose delete-by-metadata.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class EmbeddingRepository {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingRepository.class);

    private final JdbcTemplate jdbcTemplate;
    private final String embeddingsTable;

    public EmbeddingRepository(JdbcTemplate jdbcTemplate,
                               @Value("${database.table:embeddings}") String embeddingsTable) {
        this.jdbcTemplate = jdbcTemplate;
        this.embeddingsTable = embeddingsTable;
    }

    /**
     * Delete embeddings by source filename (stored in metadata).
     * @param source The source filename
     * @return Number of deleted rows
     */
    public int deleteBySource(String source) {
        String sql = "DELETE FROM " + embeddingsTable + " WHERE metadata->>'source' = ?";
        int deleted = jdbcTemplate.update(sql, source);
        log.debug("Deleted {} embeddings with source: {}", deleted, source);
        return deleted;
    }

    /**
     * Delete embeddings by source or filename metadata.
     * @param filename The filename to match
     * @return Number of deleted rows
     */
    public int deleteBySourceOrFilename(String filename) {
        String sql = "DELETE FROM " + embeddingsTable + 
                     " WHERE metadata->>'source' = ? OR metadata->>'filename' = ?";
        int deleted = jdbcTemplate.update(sql, filename, filename);
        log.debug("Deleted {} embeddings with source/filename: {}", deleted, filename);
        return deleted;
    }

    /**
     * Delete embeddings by source type (e.g., 'error_pattern', 'log_analysis').
     * @param source The source filename
     * @param sourceType The type of source
     * @return Number of deleted rows
     */
    public int deleteBySourceAndType(String source, String sourceType) {
        String sql = "DELETE FROM " + embeddingsTable + 
                     " WHERE metadata->>'source' = ? AND metadata->>'sourceType' = ?";
        int deleted = jdbcTemplate.update(sql, source, sourceType);
        log.debug("Deleted {} embeddings with source: {} and type: {}", deleted, source, sourceType);
        return deleted;
    }

    /**
     * Delete embeddings where text contains the given pattern.
     * Use sparingly - this is a fallback for when metadata is not set.
     * @param pattern The pattern to search for
     * @return Number of deleted rows
     */
    public int deleteByTextContaining(String pattern) {
        String sql = "DELETE FROM " + embeddingsTable + " WHERE text LIKE ?";
        int deleted = jdbcTemplate.update(sql, "%" + pattern + "%");
        log.debug("Deleted {} embeddings containing text pattern: {}", deleted, pattern);
        return deleted;
    }

    /**
     * Delete all embeddings.
     * @return Number of deleted rows
     */
    public int deleteAll() {
        String sql = "DELETE FROM " + embeddingsTable;
        int deleted = jdbcTemplate.update(sql);
        log.info("Deleted all {} embeddings from store", deleted);
        return deleted;
    }

    /**
     * Count embeddings by source.
     * @param source The source filename
     * @return Count of embeddings
     */
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public int countBySource(String source) {
        String sql = "SELECT COUNT(*) FROM " + embeddingsTable + " WHERE metadata->>'source' = ?";
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, source);
        return count != null ? count : 0;
    }

    /**
     * Count total embeddings.
     * @return Total count
     */
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public int count() {
        String sql = "SELECT COUNT(*) FROM " + embeddingsTable;
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class);
        return count != null ? count : 0;
    }
}
