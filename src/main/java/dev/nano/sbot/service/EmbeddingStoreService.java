package dev.nano.sbot.service;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;
import dev.langchain4j.store.embedding.EmbeddingStore;

/**
 * Service for managing vector embeddings and semantic search operations.
 * Provides similarity search functionality using the langchain4j embedding store.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class EmbeddingStoreService {

    private final EmbeddingStore<TextSegment> embeddingStore;
    private final EmbeddingModel embeddingModel;

  
    public EmbeddingStoreService(EmbeddingStore<TextSegment> embeddingStore, 
                                  EmbeddingModel embeddingModel) {
        this.embeddingStore = embeddingStore;
        this.embeddingModel = embeddingModel;
    }

    /**
     * Search for similar text segments in the embedding store
     */
    public List<String> searchSimilar(String query, int maxResults, double minScore) {
        return searchMatches(query, maxResults, minScore).stream()
            .map(match -> String.format("Score: %.4f | Text: %s",
                match.score(),
                match.embedded().text().substring(0, Math.min(200, match.embedded().text().length())) + "..."))
            .collect(Collectors.toList());
    }

    public List<EmbeddingMatch<TextSegment>> searchMatches(String query, int maxResults, double minScore) {
        Embedding queryEmbedding = embeddingModel.embed(query).content();
        
        EmbeddingSearchRequest searchRequest = EmbeddingSearchRequest.builder()
            .queryEmbedding(queryEmbedding)
            .maxResults(maxResults)
            .minScore(minScore)
            .build();
        
        EmbeddingSearchResult<TextSegment> result = embeddingStore.search(searchRequest);
        return result.matches();
    }

    /**
     * Get statistics about the embedding store
     */
    public String getStoreInfo() {
        // Create a generic embedding to test
        Embedding testEmbedding = embeddingModel.embed("test").content();
        
        EmbeddingSearchRequest searchRequest = EmbeddingSearchRequest.builder()
            .queryEmbedding(testEmbedding)
            .maxResults(Integer.MAX_VALUE)
            .minScore(0.0)
            .build();
        
        EmbeddingSearchResult<TextSegment> result = embeddingStore.search(searchRequest);
        
        return String.format(
            "Embedding Store Info:\n" +
            "- Type: PostgreSQL pgvector\n" +
            "- Approximate Segments: %d\n" +
            "- Embedding Model: AllMiniLmL6V2 (384 dimensions)\n" +
            "- Status: Active",
            result.matches().size()
        );
    }

    /**
     * Get a sample of stored segments
     */
    public List<String> getSampleSegments(int count) {
        Embedding sampleEmbedding = embeddingModel.embed("Spring Boot").content();
        
        EmbeddingSearchRequest searchRequest = EmbeddingSearchRequest.builder()
            .queryEmbedding(sampleEmbedding)
            .maxResults(count)
            .minScore(0.0)
            .build();
        
        EmbeddingSearchResult<TextSegment> result = embeddingStore.search(searchRequest);
        
        return result.matches().stream()
            .map(match -> match.embedded().text().substring(0, Math.min(300, match.embedded().text().length())) + "...")
            .collect(Collectors.toList());
    }
}