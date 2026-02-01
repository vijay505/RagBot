package dev.nano.sbot.configuration;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import dev.nano.sbot.service.DocumentContentStore;
import dev.nano.sbot.service.DocumentIngestionService;
import dev.nano.sbot.service.HybridSearchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class StartupConsistencyCheck implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(StartupConsistencyCheck.class);

    private final DocumentContentStore documentContentStore;
    private final DocumentIngestionService documentIngestionService;
    private final HybridSearchService hybridSearchService;

    public StartupConsistencyCheck(DocumentContentStore documentContentStore,
                                   DocumentIngestionService documentIngestionService,
                                   HybridSearchService hybridSearchService) {
        this.documentContentStore = documentContentStore;
        this.documentIngestionService = documentIngestionService;
        this.hybridSearchService = hybridSearchService;
    }

    @Override
    public void run(String... args) {
        log.info("Running startup consistency check for Knowledge Base...");

        try {
            int docCount = documentContentStore.getIngestedCount();
            if (docCount <= 1) {
                log.info("Single-source mode ({} docs). Skipping consistency check.", docCount);
                return;
            }

            log.info("Multi-source mode detected ({} docs). Verifying vector embeddings...", docCount);

            List<String> indexedFiles = hybridSearchService.getIndexedFilenames();
            List<DocumentContentStore.DocumentEntry> storedDocs = documentContentStore.getAllDocumentEntries();

            int missingCount = 0;
            for (DocumentContentStore.DocumentEntry entry : storedDocs) {
                // Check if the filename is in the list of indexed files
                // Note: This assumes exact filename match. 
                if (!indexedFiles.contains(entry.getSource())) {
                    log.info("Found missing embeddings for document: {}. Triggering re-ingestion...", entry.getSource());
                    
                    Map<String, String> metadataMap = new HashMap<>();
                    metadataMap.put("filename", entry.getSource());
                    metadataMap.put("sourceType", entry.getSourceType());
                    
                    Document doc = Document.from(entry.getContent(), Metadata.from(metadataMap));
                    try {
                        documentIngestionService.ingestDocument(doc);
                        log.info("Successfully re-ingested: {}", entry.getSource());
                        missingCount++;
                    } catch (Exception e) {
                        log.error("Failed to re-ingest document: {}", entry.getSource(), e);
                    }
                }
            }

            if (missingCount > 0) {
                log.info("Consistency check complete. Re-ingested {} missing documents.", missingCount);
            } else {
                log.info("Consistency check complete. All documents are correctly indexed.");
            }
        } catch (Exception e) {
            log.error("Error during consistency check: {}", e.getMessage());
        }
    }
}
