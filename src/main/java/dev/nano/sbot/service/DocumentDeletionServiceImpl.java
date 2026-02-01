package dev.nano.sbot.service;

import dev.nano.sbot.entity.Document;
import dev.nano.sbot.repository.DocumentRepository;
import dev.nano.sbot.repository.EmbeddingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Service responsible for document and embedding deletion operations.
 * Handles cleanup of documents along with their associated embeddings,
 * including special handling for log analysis documents.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class DocumentDeletionServiceImpl implements DocumentDeletionService {

    private static final Logger log = LoggerFactory.getLogger(DocumentDeletionServiceImpl.class);
    private static final String LOG_ANALYSIS_PREFIX = "LogAnalysis_";

    private final DocumentRepository documentRepository;
    private final EmbeddingRepository embeddingRepository;

    public DocumentDeletionServiceImpl(DocumentRepository documentRepository,
                                       EmbeddingRepository embeddingRepository) {
        this.documentRepository = documentRepository;
        this.embeddingRepository = embeddingRepository;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteDocument(Long documentId) {
        Optional<Document> docOpt = documentRepository.findById(documentId);
        if (docOpt.isEmpty()) {
            log.warn("Document not found with id: {}", documentId);
            return false;
        }

        Document doc = docOpt.get();
        String filename = doc.getFilename();
        
        int totalDeleted = deleteAssociatedEmbeddings(filename);
        
        // Delete the document record
        documentRepository.delete(doc);
        log.info("Deleted document: {} (ID: {}) with {} associated embeddings", 
                 filename, documentId, totalDeleted);
        
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteDocumentByFilename(String filename) {
        Optional<Document> docOpt = documentRepository.findByFilename(filename);
        if (docOpt.isEmpty()) {
            log.warn("Document not found with filename: {}", filename);
            return false;
        }
        return deleteDocument(docOpt.get().getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int clearAll() {
        int embeddingsDeleted = embeddingRepository.deleteAll();
        long documentsDeleted = documentRepository.count();
        documentRepository.deleteAll();
        log.info("Cleared {} documents and {} embeddings", documentsDeleted, embeddingsDeleted);
        return (int) documentsDeleted;
    }

    /**
     * Delete all embeddings associated with a document.
     * Handles special cases like log analysis documents.
     */
    private int deleteAssociatedEmbeddings(String filename) {
        int totalDeleted = 0;

        // Delete embeddings by source or filename
        try {
            int deleted = embeddingRepository.deleteBySourceOrFilename(filename);
            totalDeleted += deleted;
            log.debug("Deleted {} embeddings for document: {}", deleted, filename);
        } catch (Exception e) {
            log.warn("Could not delete embeddings by source for {}: {}", filename, e.getMessage());
            // Fallback: try text-based deletion
            try {
                int deleted = embeddingRepository.deleteByTextContaining(filename);
                totalDeleted += deleted;
                log.debug("Deleted {} embeddings (fallback) for document: {}", deleted, filename);
            } catch (Exception e2) {
                log.warn("Fallback embedding deletion also failed: {}", e2.getMessage());
            }
        }

        // Special handling for log analysis documents
        if (isLogAnalysisDocument(filename)) {
            totalDeleted += deleteLogAnalysisRelatedEmbeddings(filename);
        }

        return totalDeleted;
    }

    /**
     * Check if a document is a log analysis result.
     */
    private boolean isLogAnalysisDocument(String filename) {
        return filename != null && filename.startsWith(LOG_ANALYSIS_PREFIX);
    }

    /**
     * Delete embeddings related to a log analysis document.
     * This includes error patterns from the original log file.
     */
    private int deleteLogAnalysisRelatedEmbeddings(String logAnalysisFilename) {
        int totalDeleted = 0;
        
        String originalFilename = extractOriginalLogFilename(logAnalysisFilename);
        if (originalFilename == null || originalFilename.equals(logAnalysisFilename)) {
            return 0;
        }

        try {
            // Delete error patterns for the original log file
            int deletedPatterns = embeddingRepository.deleteBySourceAndType(originalFilename, "error_pattern");
            totalDeleted += deletedPatterns;
            if (deletedPatterns > 0) {
                log.info("Deleted {} error patterns for original log: {}", deletedPatterns, originalFilename);
            }

            // Delete any other embeddings for the original log file
            int deletedOriginal = embeddingRepository.deleteBySource(originalFilename);
            totalDeleted += deletedOriginal;
            if (deletedOriginal > 0) {
                log.info("Deleted {} additional embeddings for original log: {}", deletedOriginal, originalFilename);
            }
        } catch (Exception e) {
            log.warn("Could not delete related embeddings for log analysis: {}", e.getMessage());
        }

        return totalDeleted;
    }

    /**
     * Extract original log filename from LogAnalysis document name.
     * Pattern: LogAnalysis_<original_filename>_<timestamp>.md
     * Example: LogAnalysis_server.log_1706123456789.md -> server.log
     */
    private String extractOriginalLogFilename(String logAnalysisFilename) {
        if (logAnalysisFilename == null || !logAnalysisFilename.startsWith(LOG_ANALYSIS_PREFIX)) {
            return null;
        }

        // Remove "LogAnalysis_" prefix
        String remainder = logAnalysisFilename.substring(LOG_ANALYSIS_PREFIX.length());

        // Remove ".md" suffix if present
        if (remainder.endsWith(".md")) {
            remainder = remainder.substring(0, remainder.length() - 3);
        }

        // Find the last underscore followed by digits (timestamp)
        int lastUnderscore = remainder.lastIndexOf('_');
        if (lastUnderscore > 0) {
            String possibleTimestamp = remainder.substring(lastUnderscore + 1);
            if (possibleTimestamp.matches("\\d{13,}")) {
                return remainder.substring(0, lastUnderscore);
            }
        }

        return remainder;
    }
}
