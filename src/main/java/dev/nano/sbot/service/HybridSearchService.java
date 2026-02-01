package dev.nano.sbot.service;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.springframework.transaction.annotation.Transactional;

/**
 * Hybrid Search Service combining semantic (embedding) search with keyword (full-text) search.
 * Improves retrieval by capturing both semantic similarity and exact keyword matches.
 * Particularly effective for technical jargon, acronyms, and precise phrase matching.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
@Transactional(readOnly = true)
public class HybridSearchService {

    private static final Logger log = LoggerFactory.getLogger(HybridSearchService.class);

    private final EmbeddingStore<TextSegment> embeddingStore;
    private final EmbeddingModel embeddingModel;
    private final JdbcTemplate jdbcTemplate;

    @Value("${rag.max-results:6}")
    private int defaultMaxResults;

    @Value("${rag.min-score:0.5}")
    private double defaultMinScore;

    @Value("${rag.hybrid.semantic-weight:0.7}")
    private double semanticWeight;

    @Value("${rag.hybrid.keyword-weight:0.3}")
    private double keywordWeight;

    public HybridSearchService(
            EmbeddingStore<TextSegment> embeddingStore,
            EmbeddingModel embeddingModel,
            JdbcTemplate jdbcTemplate) {
        this.embeddingStore = embeddingStore;
        this.embeddingModel = embeddingModel;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Perform hybrid search combining semantic and keyword search.
     * 
     * @param query The search query
     * @param maxResults Maximum number of results to return
     * @param minScore Minimum score threshold (0.0 to 1.0)
     * @return List of HybridSearchResult with combined scores
     */
    public List<HybridSearchResult> hybridSearch(String query, int maxResults, double minScore) {
        log.info("+--- HYBRID SEARCH ---");
        log.info("| Query: {}", query.length() > 100 ? query.substring(0, 100) + "..." : query);
        log.info("| Max Results: {}, Min Score: {}", maxResults, minScore);
        log.info("| Weights - Semantic: {}, Keyword: {}", semanticWeight, keywordWeight);

        // Step 1: Semantic search (embeddings)
        List<SemanticResult> semanticResults = performSemanticSearch(query, maxResults * 2, minScore * 0.8);
        log.info("| Semantic results: {}", semanticResults.size());

        // Step 2: Keyword search (PostgreSQL full-text)
        List<KeywordResult> keywordResults = performKeywordSearch(query, maxResults * 2);
        log.info("| Keyword results: {}", keywordResults.size());

        // Step 3: Merge and score results using Reciprocal Rank Fusion (RRF)
        List<HybridSearchResult> mergedResults = mergeResultsRRF(semanticResults, keywordResults, maxResults);
        
        // Step 4: Filter by minimum score (use a lower effective threshold for hybrid)
        // Since we normalized RRF scores, use a lower threshold for hybrid search
        double effectiveMinScore = Math.min(minScore, 0.3);
        List<HybridSearchResult> filteredResults = mergedResults.stream()
                .filter(r -> r.getCombinedScore() >= effectiveMinScore)
                .collect(Collectors.toList());
        
        // If still no results, return top results without filtering (better than nothing)
        if (filteredResults.isEmpty() && !mergedResults.isEmpty()) {
            log.info("| No results passed minScore={}, returning top {} unfiltered results", effectiveMinScore, Math.min(maxResults, mergedResults.size()));
            filteredResults = mergedResults.stream().limit(maxResults).collect(Collectors.toList());
        }

        log.info("| Final merged results: {}", filteredResults.size());
        
        // Log the content of the top results to verify context retrieval
        for (int i = 0; i < Math.min(5, filteredResults.size()); i++) {
            HybridSearchResult result = filteredResults.get(i);
            String preview = result.getText().replaceAll("\\s+", " ").trim();
            if (preview.length() > 100) preview = preview.substring(0, 100) + "...";
            
            String filename = "unknown";
            if (result.getMetadata() != null && result.getMetadata().containsKey("file_name")) {
                filename = result.getMetadata().get("file_name").toString();
            } else if (result.getMetadata() != null && result.getMetadata().containsKey("filename")) {
                filename = result.getMetadata().get("filename").toString();
            }
            
            log.info("| Result #{}: [Score: {}] [File: {}] {}", i + 1, result.getCombinedScore(), filename, preview);
        }
        
        log.info("+----------------------");

        return filteredResults;
    }

    /**
     * Simplified hybrid search with default parameters
     */
    public List<HybridSearchResult> hybridSearch(String query) {
        return hybridSearch(query, defaultMaxResults, defaultMinScore);
    }

    /**
     * Get just the text content from hybrid search results
     */
    public List<String> hybridSearchText(String query, int maxResults, double minScore) {
        return hybridSearch(query, maxResults, minScore).stream()
                .map(HybridSearchResult::getText)
                .collect(Collectors.toList());
    }

    /**
     * Perform semantic search using embeddings
     */
    private List<SemanticResult> performSemanticSearch(String query, int maxResults, double minScore) {
        try {
            Embedding queryEmbedding = embeddingModel.embed(query).content();

            EmbeddingSearchRequest searchRequest = EmbeddingSearchRequest.builder()
                    .queryEmbedding(queryEmbedding)
                    .maxResults(maxResults)
                    .minScore(minScore)
                    .build();

            EmbeddingSearchResult<TextSegment> result = embeddingStore.search(searchRequest);

            return result.matches().stream()
                    .map(match -> new SemanticResult(
                            match.embeddingId(),
                            match.embedded().text(),
                            match.score(),
                            match.embedded().metadata() != null ? 
                                match.embedded().metadata().toMap() : new HashMap<>()
                    ))
                    .collect(Collectors.toList());
        } catch (Exception e) {
            log.error("Semantic search failed: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Perform keyword search using PostgreSQL full-text search
     */
    private List<KeywordResult> performKeywordSearch(String query, int maxResults) {
        try {
            // Convert query to tsquery format
            // Handle special characters and create OR-based search for flexibility
            String sanitizedQuery = sanitizeForTsQuery(query);
            
            // If query is empty after sanitization, return empty list
            if (sanitizedQuery.isEmpty()) {
                return Collections.emptyList();
            }
            
            // Create a more flexible tsquery: word1 | word2 | word3
            String tsQuery = sanitizedQuery.trim().replaceAll("\\s+", " | ");
            
            String sql = """
                SELECT 
                    embedding_id::text as id,
                    text,
                    metadata,
                    ts_rank_cd(text_search, to_tsquery('english', ?)) as rank
                FROM embeddings
                WHERE text_search @@ to_tsquery('english', ?)
                ORDER BY rank DESC
                LIMIT ?
                """;

            return jdbcTemplate.query(sql, (rs, rowNum) -> {
                String metadataJson = rs.getString("metadata");
                Map<String, Object> metadata = new HashMap<>();
                // Parse JSON metadata if needed
                if (metadataJson != null && !metadataJson.isEmpty()) {
                    // Simple parsing - in production use Jackson
                    metadata.put("raw", metadataJson);
                }
                
                return new KeywordResult(
                        rs.getString("id"),
                        rs.getString("text"),
                        rs.getDouble("rank"),
                        metadata
                );
            }, tsQuery, tsQuery, maxResults);
        } catch (Exception e) {
            log.warn("Keyword search failed (table may not have text_search column): {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Merge results using Reciprocal Rank Fusion (RRF)
     * RRF is a proven technique for combining results from multiple retrieval methods
     * Formula: RRF(d) = Sum 1/(k + rank(d)) where k is a constant (typically 60)
     * 
     * Note: RRF scores are normalized to 0-1 range for compatibility with minScore filtering
     */
    private List<HybridSearchResult> mergeResultsRRF(
            List<SemanticResult> semanticResults,
            List<KeywordResult> keywordResults,
            int maxResults) {
        
        final int K = 60; // RRF constant
        Map<String, HybridSearchResult> resultMap = new LinkedHashMap<>();

        // Calculate max possible RRF score for normalization
        // Max occurs when a doc is rank 1 in both lists
        double maxPossibleRRF = semanticWeight * (1.0 / (K + 1)) + keywordWeight * (1.0 / (K + 1));

        // Process semantic results
        for (int i = 0; i < semanticResults.size(); i++) {
            SemanticResult sr = semanticResults.get(i);
            String key = generateResultKey(sr.getText());
            
            double rrfScore = semanticWeight * (1.0 / (K + i + 1));
            
            final int rank = i;
            resultMap.compute(key, (k, existing) -> {
                if (existing == null) {
                    return new HybridSearchResult(
                            sr.getId(),
                            sr.getText(),
                            sr.getScore(),
                            0.0,
                            rrfScore,
                            sr.getMetadata(),
                            "semantic"
                    );
                } else {
                    existing.setSemanticScore(sr.getScore());
                    existing.setCombinedScore(existing.getCombinedScore() + rrfScore);
                    existing.setSource("hybrid");
                    return existing;
                }
            });
        }

        // Process keyword results
        for (int i = 0; i < keywordResults.size(); i++) {
            KeywordResult kr = keywordResults.get(i);
            String key = generateResultKey(kr.getText());
            
            double rrfScore = keywordWeight * (1.0 / (K + i + 1));
            
            resultMap.compute(key, (k, existing) -> {
                if (existing == null) {
                    return new HybridSearchResult(
                            kr.getId(),
                            kr.getText(),
                            0.0,
                            kr.getRank(),
                            rrfScore,
                            kr.getMetadata(),
                            "keyword"
                    );
                } else {
                    existing.setKeywordScore(kr.getRank());
                    existing.setCombinedScore(existing.getCombinedScore() + rrfScore);
                    existing.setSource("hybrid");
                    return existing;
                }
            });
        }

        // Normalize scores to 0-1 range and use semantic score as tiebreaker
        for (HybridSearchResult result : resultMap.values()) {
            // Normalize RRF score to 0-1
            double normalizedRRF = result.getCombinedScore() / maxPossibleRRF;
            
            // Blend with semantic score for better final ranking
            // Use 70% normalized RRF + 30% semantic score
            double finalScore = 0.7 * normalizedRRF + 0.3 * result.getSemanticScore();
            result.setCombinedScore(finalScore);
        }

        // Sort by combined score and return top results
        return resultMap.values().stream()
                .sorted((a, b) -> Double.compare(b.getCombinedScore(), a.getCombinedScore()))
                .limit(maxResults)
                .collect(Collectors.toList());
    }

    /**
     * Generate a unique key for deduplication based on text content
     */
    private String generateResultKey(String text) {
        // Use first 200 chars normalized for deduplication
        String normalized = text.toLowerCase()
                .replaceAll("\\s+", " ")
                .trim();
        return normalized.substring(0, Math.min(200, normalized.length()));
    }

    /**
     * Sanitize query for PostgreSQL tsquery
     */
    private String sanitizeForTsQuery(String query) {
        // Remove special characters that could break tsquery
        return query.replaceAll("[^a-zA-Z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    /**
     * Get list of filenames currently indexed in the embeddings table
     */
    public List<String> getIndexedFilenames() {
        try {
            // Assuming metadata is stored as JSONB and has a 'filename' key
            // Adjust the query based on your actual metadata structure
            // If metadata is text/json string:
            String sql = "SELECT DISTINCT metadata->>'filename' FROM embeddings WHERE metadata->>'filename' IS NOT NULL";
            return jdbcTemplate.queryForList(sql, String.class);
        } catch (Exception e) {
            log.warn("Failed to retrieve indexed filenames: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Get search statistics
     */
    public String getSearchStats() {
        try {
            Integer totalDocs = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM embeddings", Integer.class);
            Integer indexedDocs = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM embeddings WHERE text_search IS NOT NULL", Integer.class);
            
            return String.format(
                    "Hybrid Search Stats:\n" +
                    "- Total documents: %d\n" +
                    "- Full-text indexed: %d\n" +
                    "- Semantic weight: %.2f\n" +
                    "- Keyword weight: %.2f",
                    totalDocs, indexedDocs, semanticWeight, keywordWeight
            );
        } catch (Exception e) {
            return "Unable to retrieve search stats: " + e.getMessage();
        }
    }

    // ========== Inner Classes ==========

    /**
     * Result from semantic search
     */
    private static class SemanticResult {
        private final String id;
        private final String text;
        private final double score;
        private final Map<String, Object> metadata;

        public SemanticResult(String id, String text, double score, Map<String, Object> metadata) {
            this.id = id;
            this.text = text;
            this.score = score;
            this.metadata = metadata;
        }

        public String getId() { return id; }
        public String getText() { return text; }
        public double getScore() { return score; }
        public Map<String, Object> getMetadata() { return metadata; }
    }

    /**
     * Result from keyword search
     */
    private static class KeywordResult {
        private final String id;
        private final String text;
        private final double rank;
        private final Map<String, Object> metadata;

        public KeywordResult(String id, String text, double rank, Map<String, Object> metadata) {
            this.id = id;
            this.text = text;
            this.rank = rank;
            this.metadata = metadata;
        }

        public String getId() { return id; }
        public String getText() { return text; }
        public double getRank() { return rank; }
        public Map<String, Object> getMetadata() { return metadata; }
    }

    /**
     * Combined hybrid search result
     */
    public static class HybridSearchResult {
        private final String id;
        private final String text;
        private double semanticScore;
        private double keywordScore;
        private double combinedScore;
        private final Map<String, Object> metadata;
        private String source; // "semantic", "keyword", or "hybrid"

        public HybridSearchResult(String id, String text, double semanticScore, 
                                   double keywordScore, double combinedScore,
                                   Map<String, Object> metadata, String source) {
            this.id = id;
            this.text = text;
            this.semanticScore = semanticScore;
            this.keywordScore = keywordScore;
            this.combinedScore = combinedScore;
            this.metadata = metadata;
            this.source = source;
        }

        public String getId() { return id; }
        public String getText() { return text; }
        public double getSemanticScore() { return semanticScore; }
        public double getKeywordScore() { return keywordScore; }
        public double getCombinedScore() { return combinedScore; }
        public Map<String, Object> getMetadata() { return metadata; }
        public String getSource() { return source; }

        public void setSemanticScore(double score) { this.semanticScore = score; }
        public void setKeywordScore(double score) { this.keywordScore = score; }
        public void setCombinedScore(double score) { this.combinedScore = score; }
        public void setSource(String source) { this.source = source; }

        @Override
        public String toString() {
            return String.format("HybridResult[source=%s, combined=%.4f, semantic=%.4f, keyword=%.4f, text=%s...]",
                    source, combinedScore, semanticScore, keywordScore,
                    text.substring(0, Math.min(50, text.length())));
        }
    }
}
