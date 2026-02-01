package dev.nano.sbot.service.log;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import dev.nano.sbot.service.DocumentContentStore;
import dev.nano.sbot.service.DocumentIngestionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Service for persisting log analysis results to the knowledge base.
 * 
 * Saves:
 * <ul>
 *   <li>Complete analysis documents with AI insights</li>
 *   <li>Individual error patterns for future matching</li>
 *   <li>Metadata for semantic search retrieval</li>
 * </ul>
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class LogPersistenceService {

    private static final Logger log = LoggerFactory.getLogger(LogPersistenceService.class);

    private final DocumentIngestionService documentIngestionService;
    private final DocumentContentStore documentContentStore;

    public LogPersistenceService(DocumentIngestionService documentIngestionService,
                                  DocumentContentStore documentContentStore) {
        this.documentIngestionService = documentIngestionService;
        this.documentContentStore = documentContentStore;
    }

    /**
     * Save complete analysis to knowledge base asynchronously.
     * 
     * @param filename Original log filename
     * @param aiAnalysis AI-generated analysis text
     * @param keyPoints List of key findings
     * @param meta Analysis metadata including errorCounts, timeRange, topErrors, recommendations
     */
    public void saveAnalysisToKnowledgeBase(String filename, String aiAnalysis, 
                                            List<String> keyPoints, Map<String, Object> meta) {
        try {
            StringBuilder analysisContent = new StringBuilder();
            analysisContent.append("=== Log Analysis: ").append(filename).append(" ===\n\n");

            // Metadata
            analysisContent.append("**Analysis Date:** ").append(LocalDateTime.now()).append("\n");
            analysisContent.append("**Time Range:** ").append(meta.get("timeRange")).append("\n");
            analysisContent.append("**Error Counts:** ").append(meta.get("errorCounts")).append("\n\n");

            // Key findings
            analysisContent.append("## Key Findings\n");
            if (keyPoints != null) {
                keyPoints.forEach(kp -> analysisContent.append("- ").append(kp).append("\n"));
            }
            analysisContent.append("\n");

            // AI analysis
            analysisContent.append("## Root Cause Analysis\n");
            if (aiAnalysis != null) {
                analysisContent.append(aiAnalysis).append("\n\n");
            }

            // Recommendations
            @SuppressWarnings("unchecked")
            List<String> recs = (List<String>) meta.get("recommendations");
            if (recs != null && !recs.isEmpty()) {
                analysisContent.append("## Recommendations\n");
                recs.forEach(rec -> analysisContent.append("- ").append(rec).append("\n"));
            }

            // Create metadata
            Map<String, String> metadata = new HashMap<>();
            metadata.put("source", filename);
            metadata.put("sourceType", "log_analysis");
            metadata.put("timestamp", LocalDateTime.now().toString());
            metadata.put("errorCount", String.valueOf(meta.get("errorCounts")));

            @SuppressWarnings("unchecked")
            Map<String, Integer> topErrors = (Map<String, Integer>) meta.get("topErrors");
            if (topErrors != null) {
                String errorCodes = topErrors.keySet().stream()
                        .limit(5)
                        .collect(Collectors.joining(", "));
                metadata.put("errorCodes", errorCodes);
            }

            // Save to stores
            Document analysisDoc = Document.from(analysisContent.toString(), Metadata.from(metadata));
            String analysisFilename = "LogAnalysis_" + filename + "_" + System.currentTimeMillis() + ".md";
            
            documentContentStore.storeDocument(analysisContent.toString(), analysisFilename, "log_analysis");
            documentIngestionService.ingestDocument(analysisDoc);

            log.info("Saved log analysis to knowledge base: {}", analysisFilename);

        } catch (Exception e) {
            log.warn("Failed to save log analysis to knowledge base: {}", e.getMessage());
        }
    }

    /**
     * Save individual error patterns to knowledge base for future matching.
     * 
     * @param filename Original log filename
     * @param meta Analysis metadata containing topErrors
     */
    public void saveErrorPatterns(String filename, Map<String, Object> meta) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Integer> topErrors = (Map<String, Integer>) meta.get("topErrors");
            if (topErrors == null || topErrors.isEmpty()) {
                return;
            }

            for (Map.Entry<String, Integer> error : topErrors.entrySet()) {
                String errorPattern = String.format(
                        "Error Pattern from %s:\n\n" +
                                "Error: %s\n" +
                                "Occurrences: %d\n" +
                                "Context: %s\n" +
                                "Time Range: %s\n",
                        filename,
                        error.getKey(),
                        error.getValue(),
                        meta.get("errorCounts"),
                        meta.get("timeRange"));

                Map<String, String> errorMetadata = new HashMap<>();
                errorMetadata.put("source", filename);
                errorMetadata.put("sourceType", "error_pattern");
                errorMetadata.put("errorMessage", error.getKey());
                errorMetadata.put("occurrences", String.valueOf(error.getValue()));

                Document errorDoc = Document.from(errorPattern, Metadata.from(errorMetadata));
                documentIngestionService.ingestDocument(errorDoc);
            }

            log.info("Saved {} error patterns to knowledge base", topErrors.size());

        } catch (Exception e) {
            log.warn("Failed to save error patterns: {}", e.getMessage());
        }
    }

    /**
     * Build comprehensive analysis document content.
     */
    public String buildAnalysisDocument(String filename, String aiAnalysis, 
                                        List<String> keyPoints, List<String> errors,
                                        Map<String, Object> meta) {
        StringBuilder doc = new StringBuilder();
        
        doc.append("# Log Analysis Report: ").append(filename).append("\n\n");
        doc.append("**Generated:** ").append(LocalDateTime.now()).append("\n\n");
        
        // Summary
        doc.append("## Summary\n");
        doc.append("- **Total Errors:** ").append(meta.get("errorCounts")).append("\n");
        doc.append("- **Time Range:** ").append(meta.get("timeRange")).append("\n");
        doc.append("- **Log Format:** ").append(meta.getOrDefault("logFormat", "Unknown")).append("\n\n");
        
        // Key findings
        if (keyPoints != null && !keyPoints.isEmpty()) {
            doc.append("## Key Findings\n");
            for (String kp : keyPoints) {
                doc.append("- ").append(kp).append("\n");
            }
            doc.append("\n");
        }
        
        // Top errors
        @SuppressWarnings("unchecked")
        Map<String, Integer> topErrors = (Map<String, Integer>) meta.get("topErrors");
        if (topErrors != null && !topErrors.isEmpty()) {
            doc.append("## Top Errors\n");
            topErrors.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(10)
                .forEach(e -> doc.append("- (").append(e.getValue()).append("x) ")
                                 .append(e.getKey()).append("\n"));
            doc.append("\n");
        }
        
        // AI Analysis
        if (aiAnalysis != null && !aiAnalysis.isEmpty()) {
            doc.append("## AI Analysis\n");
            doc.append(aiAnalysis).append("\n\n");
        }
        
        // Recommendations
        @SuppressWarnings("unchecked")
        List<String> recs = (List<String>) meta.get("recommendations");
        if (recs != null && !recs.isEmpty()) {
            doc.append("## Recommendations\n");
            for (String rec : recs) {
                doc.append("- ").append(rec).append("\n");
            }
        }
        
        return doc.toString();
    }
}
