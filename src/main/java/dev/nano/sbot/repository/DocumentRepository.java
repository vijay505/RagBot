package dev.nano.sbot.repository;

import dev.nano.sbot.entity.Document;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Repository for document entity operations.
 * Provides CRUD and custom query methods for document management.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Repository
public interface DocumentRepository extends JpaRepository<Document, Long> {
    Optional<Document> findByFilename(String filename);
    boolean existsByFilename(String filename);
    
    @Query("SELECT CASE WHEN d.fileData IS NOT NULL THEN true ELSE false END FROM Document d WHERE d.id = :id")
    boolean hasFileData(@Param("id") Long id);
}
