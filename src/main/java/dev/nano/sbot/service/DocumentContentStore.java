package dev.nano.sbot.service;

import dev.nano.sbot.entity.Document;
import dev.nano.sbot.repository.DocumentRepository;
import dev.nano.sbot.repository.EmbeddingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Service for document content storage and retrieval.
 * Supports single-source optimization for direct LLM analysis
 * and multi-source RAG-based retrieval.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class DocumentContentStore {

    private static final Logger log = LoggerFactory.getLogger(DocumentContentStore.class);
    
    private final DocumentRepository documentRepository;
    private final EmbeddingRepository embeddingRepository;
    private final DocumentDeletionService documentDeletionService;

    public DocumentContentStore(DocumentRepository documentRepository, 
                                EmbeddingRepository embeddingRepository,
                                DocumentDeletionService documentDeletionService) {
        this.documentRepository = documentRepository;
        this.embeddingRepository = embeddingRepository;
        this.documentDeletionService = documentDeletionService;
    }

    public boolean exists(String filename) {
        return documentRepository.existsByFilename(filename);
    }
    
    /**
     * Store a document entry (for single-source direct LLM path)
     */
    @Transactional
    public void storeDocument(String content, String source, String sourceType) {
        storeDocument(content, source, sourceType, null, null);
    }
    
    /**
     * Store a document entry with optional original file data
     */
    @Transactional
    public void storeDocument(String content, String source, String sourceType, byte[] fileData, String mimeType) {
        // Check if document already exists to avoid duplicates
        if (documentRepository.existsByFilename(source)) {
            log.info("Document {} already exists, skipping storage.", source);
            return;
        }

        Document document = new Document();
        document.setFilename(source);
        document.setContent(content);
        document.setContentType(sourceType);
        document.setUploadDate(java.time.LocalDateTime.now());
        // Size is approximate based on content length
        document.setSize(content != null ? content.length() : 0);
        document.setFileData(fileData);
        document.setMimeType(mimeType);
        
        documentRepository.save(document);
        log.info("Stored document for direct LLM analysis: {} (type: {}, hasFileData: {})", 
                 source, sourceType, fileData != null);
    }
    
    /**
     * Increment the ingested document count (for multi-source RAG path)
     * In DB-backed implementation, this is just a no-op or logging, as count is derived from DB.
     */
    public void incrementIngestedCount() {
        // No-op in DB backed store, or we could log
        log.debug("Document ingestion count increment requested (handled by DB)");
    }
    
    /**
     * Get the total number of ingested documents/URLs
     */
    public int getIngestedCount() {
        return (int) documentRepository.count();
    }
    
    /**
     * Check if we're in single-source mode (exactly one document ingested)
     */
    public boolean isSingleSource() {
        return getIngestedCount() == 1;
    }
    
    /**
     * Get the stored single-source content (if available)
     */
    public String getSingleSourceContent() {
        List<Document> docs = documentRepository.findAll();
        if (docs.isEmpty()) {
            return null;
        }
        // If single source, return the first one. If multiple, this method shouldn't be called ideally,
        // but we return the first one as fallback or logic dictates.
        return docs.get(0).getContent();
    }
    
    /**
     * Get the stored single-source metadata
     */
    public DocumentEntry getSingleSourceEntry() {
        List<Document> docs = documentRepository.findAll();
        if (docs.isEmpty()) {
            return null;
        }
        Document doc = docs.get(0);
        log.debug("getSingleSourceEntry returning: {} ({} chars)", doc.getFilename(), doc.getContent() != null ? doc.getContent().length() : 0);
        return new DocumentEntry(doc.getContent(), doc.getFilename(), doc.getContentType());
    }
    
    /**
     * Get all document entries for embedding (used during transition to multi-source mode)
     */
    public List<DocumentEntry> getAllDocumentEntries() {
        return documentRepository.findAll().stream()
                .map(doc -> new DocumentEntry(doc.getContent(), doc.getFilename(), doc.getContentType()))
                .collect(Collectors.toList());
    }

    /**
     * Get all stored documents metadata (lightweight, no content)
     */
    public List<dev.nano.sbot.dto.DocumentDTO> getAllDocumentMetadata() {
        return documentRepository.findAll().stream()
                .map(doc -> new dev.nano.sbot.dto.DocumentDTO(
                    doc.getId(),
                    doc.getFilename(),
                    doc.getContentType(),
                    doc.getSize(),
                    doc.getUploadDate()
                ))
                .collect(Collectors.toList());
    }

    /**
     * Get all stored documents (full content)
     * @deprecated Use getAllDocumentMetadata for lists
     */
    public List<DocumentEntry> getAllDocuments() {
        return documentRepository.findAll().stream()
                .map(doc -> new DocumentEntry(doc.getContent(), doc.getFilename(), doc.getContentType()))
                .collect(Collectors.toList());
    }
    
    /**
     * Clear all stored content and reset counter
     */
    @Transactional
    public void clear() {
        documentRepository.deleteAll();
        log.info("Cleared document content store");
    }
    
    /**
     * Clear the vector embeddings table (pgvector)
     */
    @Transactional
    public void clearEmbeddings() {
        try {
            int deleted = embeddingRepository.deleteAll();
            log.info("Cleared {} embeddings from vector store", deleted);
        } catch (Exception e) {
            log.error("Failed to clear embeddings table: {}", e.getMessage());
            throw new RuntimeException("Failed to clear embeddings", e);
        }
    }
    
    /**
     * Clear both documents and embeddings (full knowledge base reset)
     */
    @Transactional
    public void clearAll() {
        clear();
        clearEmbeddings();
        log.info("Cleared all documents and embeddings from knowledge base");
    }
    
    /**
     * Delete a single document by ID and its embeddings.
     * Delegates to DocumentDeletionService for proper cleanup.
     */
    @Transactional
    public boolean deleteDocument(Long documentId) {
        return documentDeletionService.deleteDocument(documentId);
    }
    
    /**
     * Delete a document by filename and its embeddings.
     * Delegates to DocumentDeletionService for proper cleanup.
     */
    @Transactional
    public boolean deleteDocumentByFilename(String filename) {
        return documentDeletionService.deleteDocumentByFilename(filename);
    }
    
    /**
     * Get statistics about the store
     */
    public String getStoreInfo() {
        int count = getIngestedCount();
        boolean singleSource = isSingleSource();
        
        return String.format(
            "Document Content Store Info:\n" +
            "- Total Ingested: %d\n" +
            "- Mode: %s\n" +
            "- Direct LLM: %s",
            count,
            singleSource ? "Single-source" : "Multi-source",
            singleSource ? "Enabled" : "Disabled (using RAG)"
        );
    }
    
    /**
     * Get document by ID
     */
    public java.util.Optional<Document> getDocumentById(Long id) {
        return documentRepository.findById(id);
    }
    
    /**
     * Get file data for a document by ID (for PDF viewing/download)
     */
    public byte[] getFileData(Long documentId) {
        return documentRepository.findById(documentId)
                .map(Document::getFileData)
                .orElse(null);
    }
    
    /**
     * Check if a document has viewable file data
     */
    public boolean hasFileData(Long documentId) {
        return documentRepository.hasFileData(documentId);
    }
    
    /**
     * Internal class to hold document entry
     */
    public static class DocumentEntry {
        private final String content;
        private final String source;
        private final String sourceType;
        
        public DocumentEntry(String content, String source, String sourceType) {
            this.content = content;
            this.source = source;
            this.sourceType = sourceType;
        }
        
        public String getContent() {
            return content;
        }
        
        public String getSource() {
            return source;
        }
        
        public String getSourceType() {
            return sourceType;
        }
    }
}
