package dev.nano.sbot.controller;

import dev.nano.sbot.service.ConversationMemoryService;
import dev.nano.sbot.service.DocumentContentStore;
import dev.nano.sbot.service.HybridSearchService;
import dev.nano.sbot.service.OllamaModelService;
import dev.nano.sbot.service.ResponseCacheService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Controller for monitoring and managing system performance metrics.
 * Provides insights into cache hits, conversation memory, and system health.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@RestController
@RequestMapping("/api/monitor")
@Tag(name = "Monitoring", description = "System monitoring and performance metrics")
public class MonitoringController {

    private final ResponseCacheService responseCacheService;
    private final ConversationMemoryService conversationMemoryService;
    private final DocumentContentStore documentContentStore;
    private final HybridSearchService hybridSearchService;
    private final OllamaModelService ollamaModelService;
    
    @Value("${ollama.model-name:mistral:7b-instruct-v0.3-q2_K}")
    private String defaultModelName;

    public MonitoringController(
            ResponseCacheService responseCacheService,
            ConversationMemoryService conversationMemoryService,
            DocumentContentStore documentContentStore,
            HybridSearchService hybridSearchService,
            OllamaModelService ollamaModelService) {
        this.responseCacheService = responseCacheService;
        this.conversationMemoryService = conversationMemoryService;
        this.documentContentStore = documentContentStore;
        this.hybridSearchService = hybridSearchService;
        this.ollamaModelService = ollamaModelService;
    }

    @Operation(
        summary = "Get system metrics",
        description = "Returns cache statistics, conversation memory stats, and document ingestion info"
    )
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getStats() {
        Map<String, Object> stats = new LinkedHashMap<>();
        
        // Cache stats
        stats.put("cache", responseCacheService.getStats());
        
        // Conversation memory stats
        stats.put("conversationMemory", conversationMemoryService.getStats());
        
        // Document store stats
        Map<String, Object> docStats = new LinkedHashMap<>();
        docStats.put("ingestedDocuments", documentContentStore.getIngestedCount());
        docStats.put("singleSourceMode", documentContentStore.isSingleSource());
        stats.put("documentStore", docStats);
        
        return ResponseEntity.ok(stats);
    }

    @Operation(
        summary = "Get cache statistics",
        description = "Returns detailed cache hit/miss rates and size information"
    )
    @GetMapping("/cache")
    public ResponseEntity<Map<String, Object>> getCacheStats() {
        return ResponseEntity.ok(responseCacheService.getStats());
    }

    @Operation(
        summary = "Clear response cache",
        description = "Invalidates all cached responses. Use after updating documents."
    )
    @PostMapping("/cache/clear")
    public ResponseEntity<Map<String, String>> clearCache() {
        responseCacheService.invalidateAll();
        return ResponseEntity.ok(Map.of(
            "status", "success",
            "message", "Response cache cleared"
        ));
    }

    @Operation(
        summary = "Clear user's cached responses",
        description = "Invalidates cached responses for a specific user"
    )
    @PostMapping("/cache/clear/{username}")
    public ResponseEntity<Map<String, String>> clearUserCache(@PathVariable String username) {
        responseCacheService.invalidateForUser(username);
        return ResponseEntity.ok(Map.of(
            "status", "success",
            "message", "Cache cleared for user: " + username
        ));
    }

    @Operation(
        summary = "Get conversation memory stats",
        description = "Returns information about active conversation sessions"
    )
    @GetMapping("/conversations")
    public ResponseEntity<Map<String, Object>> getConversationStats() {
        return ResponseEntity.ok(conversationMemoryService.getStats());
    }

    @Operation(
        summary = "Clear conversation history",
        description = "Clears conversation history for a specific conversation by ID"
    )
    @PostMapping("/conversations/clear/{conversationId}")
    public ResponseEntity<Map<String, String>> clearConversation(@PathVariable Long conversationId) {
        boolean cleared = conversationMemoryService.clearSessionById(conversationId);
        if (cleared) {
            return ResponseEntity.ok(Map.of(
                "status", "success",
                "message", "Conversation cleared for id: " + conversationId
            ));
        } else {
            return ResponseEntity.ok(Map.of(
                "status", "not_found",
                "message", "No conversation found with id: " + conversationId
            ));
        }
    }

    @Operation(
        summary = "Cleanup expired sessions",
        description = "Removes expired conversation sessions to free memory"
    )
    @PostMapping("/conversations/cleanup")
    public ResponseEntity<Map<String, Object>> cleanupSessions(
        @RequestParam(defaultValue = "30") int days
    ) {
        int removed = conversationMemoryService.cleanupExpiredSessions(days);
        return ResponseEntity.ok(Map.of(
            "status", "success",
            "removedSessions", removed,
            "retentionDays", days
        ));
    }

    @Operation(
        summary = "Get hybrid search statistics",
        description = "Returns statistics about hybrid search (semantic + keyword) performance"
    )
    @GetMapping("/search")
    public ResponseEntity<String> getSearchStats() {
        try {
            String stats = hybridSearchService.getSearchStats();
            return ResponseEntity.ok(stats);
        } catch (Exception e) {
            return ResponseEntity.ok("Hybrid search stats unavailable: " + e.getMessage());
        }
    }

    @Operation(
        summary = "Test hybrid search",
        description = "Test hybrid search with a sample query"
    )
    @PostMapping("/search/test")
    public ResponseEntity<Map<String, Object>> testHybridSearch(
            @RequestParam(defaultValue = "Spring Boot configuration") String query,
            @RequestParam(defaultValue = "3") int maxResults) {
        try {
            var results = hybridSearchService.hybridSearch(query, maxResults, 0.3);
            
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("query", query);
            response.put("resultsFound", results.size());
            response.put("results", results.stream()
                    .map(r -> Map.of(
                            "source", r.getSource(),
                            "combinedScore", r.getCombinedScore(),
                            "semanticScore", r.getSemanticScore(),
                            "keywordScore", r.getKeywordScore(),
                            "preview", r.getText().substring(0, Math.min(150, r.getText().length())) + "..."
                    ))
                    .toList());
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of(
                    "error", "Hybrid search test failed: " + e.getMessage()
            ));
        }
    }

    @Operation(
        summary = "Get AI model information",
        description = "Returns the current LLM model being used for analysis and summarization, plus available models"
    )
    @GetMapping("/ai/model")
    public ResponseEntity<Map<String, Object>> getModelInfo() {
        Map<String, Object> modelInfo = new LinkedHashMap<>();
        modelInfo.put("defaultModel", defaultModelName);
        modelInfo.put("availableModels", ollamaModelService.getAvailableModels());
        return ResponseEntity.ok(modelInfo);
    }
}