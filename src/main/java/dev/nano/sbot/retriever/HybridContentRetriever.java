package dev.nano.sbot.retriever;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import dev.nano.sbot.service.HybridSearchService;
import dev.nano.sbot.service.HybridSearchService.HybridSearchResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * ContentRetriever implementation that uses hybrid search (semantic + keyword).
 * This retriever combines embedding-based similarity search with PostgreSQL full-text search
 * for improved retrieval quality.
 */
public class HybridContentRetriever implements ContentRetriever {

    private static final Logger log = LoggerFactory.getLogger(HybridContentRetriever.class);

    private final HybridSearchService hybridSearchService;
    private final ContentRetriever fallbackRetriever;
    private final int maxResults;
    private final double minScore;
    private final boolean hybridEnabled;

    public HybridContentRetriever(
            HybridSearchService hybridSearchService,
            ContentRetriever fallbackRetriever,
            int maxResults,
            double minScore,
            boolean hybridEnabled) {
        this.hybridSearchService = hybridSearchService;
        this.fallbackRetriever = fallbackRetriever;
        this.maxResults = maxResults;
        this.minScore = minScore;
        this.hybridEnabled = hybridEnabled;
    }

    @Override
    public List<Content> retrieve(Query query) {
        String queryText = query.text();
        
        if (!hybridEnabled) {
            log.debug("Hybrid search disabled, using fallback retriever");
            return fallbackRetriever.retrieve(query);
        }

        try {
            log.info("Performing hybrid search for query: {}", 
                    queryText.length() > 80 ? queryText.substring(0, 80) + "..." : queryText);

            List<HybridSearchResult> results = hybridSearchService.hybridSearch(
                    queryText, maxResults, minScore);

            if (results.isEmpty()) {
                log.info("No hybrid results found, falling back to semantic-only search with lower threshold");
                // Try fallback with a lower score threshold
                List<Content> fallbackResults = fallbackRetriever.retrieve(query);
                if (fallbackResults.isEmpty()) {
                    log.warn("Both hybrid and semantic search returned no results for query: {}", queryText);
                }
                return fallbackResults;
            }

            // Convert HybridSearchResults to Content objects
            List<Content> contents = results.stream()
                    .map(this::toContent)
                    .collect(Collectors.toList());

            // Log retrieval summary
            long semanticCount = results.stream().filter(r -> "semantic".equals(r.getSource())).count();
            long keywordCount = results.stream().filter(r -> "keyword".equals(r.getSource())).count();
            long hybridCount = results.stream().filter(r -> "hybrid".equals(r.getSource())).count();
            
            log.info("Hybrid retrieval complete: {} total ({} semantic, {} keyword, {} hybrid)",
                    contents.size(), semanticCount, keywordCount, hybridCount);

            // Log individual results at debug level
            contents.forEach(content -> {
                log.debug("Retrieved: {}", 
                        content.textSegment().text().substring(0, 
                                Math.min(100, content.textSegment().text().length())) + "...");
            });

            return contents;

        } catch (Exception e) {
            log.error("Hybrid search failed, falling back to semantic search: {}", e.getMessage());
            return fallbackRetriever.retrieve(query);
        }
    }

    /**
     * Convert HybridSearchResult to LangChain4j Content
     */
    private Content toContent(HybridSearchResult result) {
        // Build metadata including search scores
        Metadata metadata = Metadata.from(Map.of(
                "search_type", result.getSource(),
                "semantic_score", String.valueOf(result.getSemanticScore()),
                "keyword_score", String.valueOf(result.getKeywordScore()),
                "combined_score", String.valueOf(result.getCombinedScore())
        ));

        // Add original metadata if present
        if (result.getMetadata() != null) {
            result.getMetadata().forEach((key, value) -> {
                if (value != null && !"raw".equals(key)) {
                    metadata.put(key, value.toString());
                }
            });
        }

        TextSegment segment = TextSegment.from(result.getText(), metadata);
        return Content.from(segment);
    }

    /**
     * Builder for HybridContentRetriever
     */
    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private HybridSearchService hybridSearchService;
        private ContentRetriever fallbackRetriever;
        private int maxResults = 6;
        private double minScore = 0.5;
        private boolean hybridEnabled = true;

        public Builder hybridSearchService(HybridSearchService service) {
            this.hybridSearchService = service;
            return this;
        }

        public Builder fallbackRetriever(ContentRetriever retriever) {
            this.fallbackRetriever = retriever;
            return this;
        }

        public Builder maxResults(int maxResults) {
            this.maxResults = maxResults;
            return this;
        }

        public Builder minScore(double minScore) {
            this.minScore = minScore;
            return this;
        }

        public Builder hybridEnabled(boolean enabled) {
            this.hybridEnabled = enabled;
            return this;
        }

        public HybridContentRetriever build() {
            if (hybridSearchService == null) {
                throw new IllegalStateException("HybridSearchService is required");
            }
            if (fallbackRetriever == null) {
                throw new IllegalStateException("Fallback ContentRetriever is required");
            }
            return new HybridContentRetriever(
                    hybridSearchService, fallbackRetriever, maxResults, minScore, hybridEnabled);
        }
    }
}
