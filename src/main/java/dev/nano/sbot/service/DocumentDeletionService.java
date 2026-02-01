package dev.nano.sbot.service;

/**
 * Service interface for document deletion operations.
 * Provides methods to delete documents and their associated embeddings.
 * 
 * @author vvarakavi
 * @since 1.0
 */
public interface DocumentDeletionService {

    /**
     * Delete a document and all its associated embeddings.
     * @param documentId The document ID
     * @return true if deleted successfully
     */
    boolean deleteDocument(Long documentId);

    /**
     * Delete a document by filename and all its associated embeddings.
     * @param filename The document filename
     * @return true if deleted successfully
     */
    boolean deleteDocumentByFilename(String filename);

    /**
     * Clear all documents and embeddings.
     * @return Number of documents deleted
     */
    int clearAll();
}
