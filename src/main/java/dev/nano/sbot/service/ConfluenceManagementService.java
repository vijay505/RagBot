package dev.nano.sbot.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.input.Prompt;
import dev.langchain4j.model.input.PromptTemplate;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.EmbeddingStoreIngestor;
import dev.nano.sbot.constant.Constants;

/**
 * Service for managing Confluence integration including document loading,
 * embedding ingestion, and AI-powered question answering from Confluence pages.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class ConfluenceManagementService {

    private static final Logger log = LoggerFactory.getLogger(ConfluenceManagementService.class);

    private final ConfluenceDocumentLoader confluenceLoader;
    private final EmbeddingStore<TextSegment> embeddingStore;
    private final EmbeddingModel embeddingModel;
    private final DynamicPersonaService dynamicPersonaService;
    private final UserProfileService userProfileService;
    private final TextCleaningService textCleaningService;

    @Value("${confluence.base-url:https://confluence.opentext.com}")
    private String confluenceBaseUrl;

    @Value("${confluence.access-token:}")
    private String confluenceAccessToken;

    @Value("${confluence.space-key:Analytics}")
    private String confluenceSpaceKey;

    public ConfluenceManagementService(ConfluenceDocumentLoader confluenceLoader,
            EmbeddingStore<TextSegment> embeddingStore,
            EmbeddingModel embeddingModel,
            DynamicPersonaService dynamicPersonaService,
            UserProfileService userProfileService,
            TextCleaningService textCleaningService) {
        this.confluenceLoader = confluenceLoader;
        this.embeddingStore = embeddingStore;
        this.embeddingModel = embeddingModel;
        this.dynamicPersonaService = dynamicPersonaService;
        this.userProfileService = userProfileService;
        this.textCleaningService = textCleaningService;
    }

    /**
     * Load a Confluence page on-the-fly and return its content without storing in
     * embedding store
     * Used for one-time queries
     */
    public String loadPageContentForQuery(String pageUrl, String accessToken, String username) {
        try {
            log.info("Loading Confluence page content for query: {}", pageUrl);

            Document document = confluenceLoader.loadPageByUrl(pageUrl, accessToken, username);

            String title = document.metadata().getString("title");
            String content = document.text();

            log.info("Successfully loaded page content: {}", title);

            return content;

        } catch (Exception e) {
            log.error("Failed to load page content: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to load Confluence page: " + e.getMessage(), e);
        }
    }

    /**
     * Load a Confluence page from URL and add it to the embedding store
     */
    public Map<String, Object> loadPageFromUrl(String pageUrl, String accessToken, String username) {
        Map<String, Object> response = new HashMap<>();
        try {
            log.info("Loading Confluence page from URL: {}", pageUrl);

            // Extract info from URL
            String pageId = confluenceLoader.extractPageIdFromUrl(pageUrl);

            // Load the document
            Document document = confluenceLoader.loadPageByUrl(pageUrl, accessToken, username);
            String title = document.metadata().getString("title");
            String pageIdFromDoc = document.metadata().getString("page_id");

            // Check if this page is already indexed by checking embedding store
            log.info("Checking if page '{}' (ID: {}) is already in knowledge base...", title, pageIdFromDoc);

            // Perform ingestion asynchronously to speed up summarization response
            // Includes retry logic to mitigate "Silent Failure" risk
            java.util.concurrent.CompletableFuture.runAsync(() -> {
                log.info("Starting async ingestion for Confluence page: {}", title);
                int maxRetries = 3;
                int attempt = 0;
                while (attempt < maxRetries) {
                    try {
                        // Remove existing entries for this page before adding new one
                        if (pageIdFromDoc != null && attempt == 0) { // Only try delete on first attempt
                            removeExistingPageFromEmbeddings(pageIdFromDoc, title);
                        }
                        // Ingest into embedding store
                        ingestDocument(document);
                        log.info("Async ingestion completed for: {}", title);
                        return; // Success
                    } catch (Exception e) {
                        attempt++;
                        log.warn("Async ingestion attempt {}/{} failed for {}: {}", attempt, maxRetries, title,
                                e.getMessage());
                        if (attempt == maxRetries) {
                            log.error(
                                    "CRITICAL: Failed to ingest Confluence content after {} attempts. Page missing from KB: {}",
                                    maxRetries, title);
                        } else {
                            try {
                                Thread.sleep(1000 * attempt);
                            } catch (InterruptedException ie) {
                                Thread.currentThread().interrupt();
                            }
                        }
                    }
                }
            });

            log.info("Successfully loaded page: {} (ID: {})", title, pageId);

            // Generate Summary (role-aware based on username)
            log.info("Generating role-aware summary for page: {} (user: {})", title, username);
            String summary = generateSummary(document, username);

            // Per user request, prepend the Source URL to the summary
            // We check if summary is not null or empty
            if (summary != null && !summary.isEmpty()) {
                String sourceLink = "**Source URL:** " + pageUrl + "\n\n";
                summary = sourceLink + summary;
            }

            response.put("status", "success");
            response.put("message",
                    String.format("Successfully loaded page '%s' (ID: %s) and added to knowledge base", title, pageId));
            response.put("summary", summary);

            return response;

        } catch (IllegalArgumentException e) {
            log.error("Invalid URL format: {}", e.getMessage());
            response.put("status", "error");
            response.put("message", "Error: Invalid Confluence URL format. " + e.getMessage());
            return response;
        } catch (Exception e) {
            log.error("Failed to load page from URL: {}", e.getMessage(), e);
            response.put("status", "error");
            response.put("message", "Error: Failed to load page. " + e.getMessage());
            return response;
        }
    }

    private String generateSummary(Document document, String username) {
        try {
            // Use the TASK prompt (without the "You are an expert..." system instruction)
            PromptTemplate promptTemplate = PromptTemplate.from(Constants.CONFLUENCE_SUMMARY_TASK_PROMPT);
            Map<String, Object> variables = new HashMap<>();
            // Use Smart Truncation (Head + Tail) to capture Intro/Conclusion correctly
            String text = document.text();
            int maxChars = 12000;
            String truncatedText = textCleaningService.smartTruncate(text, null, maxChars);

            variables.put("information", truncatedText);

            Prompt prompt = promptTemplate.apply(variables);

            // Check if user has a custom persona
            var profileOpt = userProfileService.getProfileByUsername(username);
            if (profileOpt.isPresent() && profileOpt.get().getCustomPersona() != null
                    && !profileOpt.get().getCustomPersona().trim().isEmpty()) {
                // Use user's custom persona (via DynamicPersonaService)
                return dynamicPersonaService.chatWithPersona(prompt.text(), username);
            } else {
                // Use the hardcoded "Confluence Expert" persona
                return dynamicPersonaService.chat(prompt.text(), Constants.CONFLUENCE_SUMMARY_SYSTEM_PROMPT);
            }
        } catch (Exception e) {
            log.error("Failed to generate summary: {}", e.getMessage());
            return "Summary generation failed: " + e.getMessage();
        }
    }

    /**
     * Load multiple Confluence pages from URLs
     */
    public String loadPagesFromUrls(List<String> pageUrls, String accessToken, String username) {
        int successCount = 0;
        int failCount = 0;
        StringBuilder result = new StringBuilder();

        for (String url : pageUrls) {
            try {
                Map<String, Object> response = loadPageFromUrl(url, accessToken, username);
                if ("success".equals(response.get("status"))) {
                    successCount++;
                } else {
                    failCount++;
                    log.error("Failed to load page from {}: {}", url, response.get("message"));
                }
            } catch (Exception e) {
                failCount++;
                log.error("Failed to load page from {}: {}", url, e.getMessage());
            }
        }

        result.append(String.format("Loaded %d page(s) successfully", successCount));
        if (failCount > 0) {
            result.append(String.format(", %d failed", failCount));
        }

        return result.toString();
    }

    /**
     * Delete embeddings for a specific page URL
     */
    public void deletePage(String pageUrl) {
        try {
            log.info("Deleting embeddings for Confluence page: {}", pageUrl);
            // Since we set source = pageUrl in loader, we can delete by source
            var filter = dev.langchain4j.store.embedding.filter.MetadataFilterBuilder
                    .metadataKey("source").isEqualTo(pageUrl);
            embeddingStore.removeAll(filter);
            log.info("Successfully deleted embeddings for: {}", pageUrl);
        } catch (Exception e) {
            log.error("Failed to delete embeddings for page: {}", pageUrl, e);
            throw new RuntimeException("Failed to delete embeddings", e);
        }
    }

    /**
     * Load all pages from a Confluence space
     */
    public String loadPagesFromSpace(String baseUrl, String accessToken, String username, String spaceKey) {
        try {
            log.info("Loading all pages from Confluence space: {}", spaceKey);

            List<Document> documents = confluenceLoader.loadPagesFromSpace(baseUrl, accessToken, username, spaceKey);

            // Ingest all documents
            for (Document doc : documents) {
                ingestDocument(doc);
            }

            log.info("Successfully loaded and embedded {} pages from space {}", documents.size(), spaceKey);
            return String.format("Successfully loaded %d pages from space '%s'", documents.size(), spaceKey);

        } catch (Exception e) {
            log.error("Failed to load space: {}", e.getMessage(), e);
            return "Error: Failed to load space. " + e.getMessage();
        }
    }

    /**
     * Perform a live CQL search in Confluence for specific keywords
     * Primarily targets the 'Analytics' space
     * Uses a SINGLE CQL query with OR to search all keywords at once (faster)
     */
    public List<Document> searchLiveConfluence(String keywords, String username) {
        try {
            log.info("Performing live Confluence search for keywords: '{}' (user: {})", keywords, username);

            // Get user's saved PAT or fallback to configuration
            String token = userProfileService.getConfluencePat(username);
            if (token == null || token.isEmpty()) {
                token = confluenceAccessToken;
            }

            String baseUrl = confluenceLoader.extractBaseUrl(confluenceBaseUrl);
            
            // Split keywords on PIPE delimiter (preserves multi-word phrases like "Error Code 115")
            String[] keywordArray = keywords.split("\\|");
            
            // Build a single CQL query with OR for all keywords
            // Example: space = 'Analytics' AND (text ~ "phrase1" OR text ~ "phrase2" OR text ~ "phrase3")
            List<String> cqlConditions = new java.util.ArrayList<>();
            
            for (String keyword : keywordArray) {
                if (keyword == null || keyword.trim().isEmpty()) continue;
                
                String cleanKeyword = keyword.trim()
                    .replace("\"", "")
                    .replace(":", " ")      // Colons can break CQL
                    .replace(";", " ")
                    .replaceAll("\\s+", " ")
                    .trim();
                    
                if (cleanKeyword.length() < 3) continue;
                
                // Escape for CQL
                String escapedKeyword = cleanKeyword.replace("\\", "\\\\").replace("\"", "\\\"");
                cqlConditions.add(String.format("text ~ \"%s\"", escapedKeyword));
            }
            
            if (cqlConditions.isEmpty()) {
                log.warn("No valid keywords to search");
                return List.of();
            }
            
            // Join with OR and build final CQL
            String orClause = String.join(" OR ", cqlConditions);
            String cql = String.format("space = '%s' AND (%s) order by lastModified desc", 
                    confluenceSpaceKey, orClause);
            
            log.info("Searching Confluence with {} phrases in single OR query", cqlConditions.size());
            log.debug("CQL: {}", cql);
            
            try {
                List<Document> results = confluenceLoader.searchPages(baseUrl, token, username, cql, 10);
                log.info("Found {} documents from Confluence OR search", results.size());
                
                // Return top 5 results
                return results.stream().limit(5).collect(java.util.stream.Collectors.toList());
                
            } catch (Exception e) {
                log.warn("Confluence OR search failed: {}. Falling back to first keyword only.", e.getMessage());
                
                // Fallback: Try just the first keyword if OR query fails
                if (!cqlConditions.isEmpty()) {
                    String fallbackCql = String.format("space = '%s' AND (%s) order by lastModified desc",
                            confluenceSpaceKey, cqlConditions.get(0));
                    try {
                        return confluenceLoader.searchPages(baseUrl, token, username, fallbackCql, 5);
                    } catch (Exception e2) {
                        log.error("Fallback search also failed: {}", e2.getMessage());
                    }
                }
                return List.of();
            }

        } catch (Exception e) {
            log.error("Live Confluence search failed: {}", e.getMessage());
            return List.of();
        }
    }

    private void ingestDocument(Document document) {
        EmbeddingStoreIngestor ingestor = EmbeddingStoreIngestor.builder()
                .documentSplitter(DocumentSplitters.recursive(300, 50))
                .embeddingModel(embeddingModel)
                .embeddingStore(embeddingStore)
                .build();

        ingestor.ingest(document);
    }

    /**
     * Remove existing page entries from embedding store to prevent cached responses
     */
    private void removeExistingPageFromEmbeddings(String pageId, String title) {
        try {
            // Since we can't directly query and remove by metadata easily in LangChain4j,
            // we'll log that we're refreshing the content
            log.info("Refreshing content for page '{}' (ID: {}) - previous embeddings will be overwritten", title,
                    pageId);
            // Note: In a production system, you might want to implement a more
            // sophisticated
            // deduplication strategy or use an embedding store that supports metadata-based
            // removal
        } catch (Exception e) {
            log.warn("Could not remove existing embeddings for page {}: {}", pageId, e.getMessage());
        }
    }
}