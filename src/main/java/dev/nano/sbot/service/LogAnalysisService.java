package dev.nano.sbot.service;

import dev.nano.sbot.constant.Constants;
import dev.nano.sbot.service.TextCleaningService.CleaningOptions;
import dev.nano.sbot.integration.valueedge.service.ValueEdgeService;
import dev.nano.sbot.integration.valueedge.model.ValueEdgeTicket;
import dev.nano.sbot.service.log.LogPatternService;
import dev.nano.sbot.service.log.LogSearchService;
import dev.nano.sbot.service.log.LogPersistenceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.*;
import dev.nano.sbot.service.log.LogFormatDetector;
import dev.nano.sbot.service.log.LogFormatFactory;

import java.time.LocalDateTime;
import java.util.stream.Collectors;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.data.segment.TextSegment;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

/**
 * Service for analyzing log files using AI-powered analysis with comprehensive pattern recognition.
 * 
 * <h2>Pattern Recognition</h2>
 * Identifies common log structures and elements:
 * <ul>
 *   <li>Timestamps and date/time formats</li>
 *   <li>Log severity levels (ERROR, WARN, INFO, DEBUG, FATAL, SEVERE)</li>
 *   <li>Stack traces and exception messages</li>
 *   <li>IP addresses, user IDs, session tokens, request IDs</li>
 *   <li>HTTP status codes, request/response data</li>
 *   <li>Application-specific patterns (database queries, SOAP faults, SSL errors)</li>
 * </ul>
 * 
 * <h2>Contextual Analysis</h2>
 * Builds contextual understanding by:
 * <ul>
 *   <li>Tracking sequences of events across log entries</li>
 *   <li>Identifying causal relationships (cascading errors)</li>
 *   <li>Recognizing which errors are likely related</li>
 *   <li>Distinguishing between routine operations and problematic events</li>
 * </ul>
 * 
 * <h2>Analysis Capabilities</h2>
 * <ul>
 *   <li><b>Summarize:</b> Pull out key events or issues</li>
 *   <li><b>Root cause analysis:</b> Trace errors back to their likely origins</li>
 *   <li><b>Filter and extract:</b> Find specific errors, timeframes, or user sessions</li>
 *   <li><b>Explain errors:</b> Interpret what technical errors mean</li>
 *   <li><b>Identify patterns:</b> Spot recurring issues or anomalies</li>
 *   <li><b>Timeline reconstruction:</b> Show what happened chronologically</li>
 *   <li><b>Recommendations:</b> Suggest fixes for identified problems</li>
 * </ul>
 * 
 * <h2>Integration</h2>
 * Searches in parallel for solutions from:
 * <ul>
 *   <li>Local Knowledge Base (embeddings)</li>
 *   <li>Confluence live search</li>
 *   <li>ValueEdge/ALM Octane defect matching</li>
 * </ul>
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class LogAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(LogAnalysisService.class);

    // ==================== PATTERN RECOGNITION ====================
    // Pre-compiled patterns for high-performance log analysis
    
    // Error code patterns
    private static final Pattern ERROR_CODE_PATTERN = Pattern.compile("(?:Error Code[:\\s]+|error_code_)(\\d+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern OS_ERROR_PATTERN = Pattern.compile("(?:OS Error[:\\s]+|os_error_)(\\d+)",
            Pattern.CASE_INSENSITIVE);
    
    // Performance/latency patterns
    private static final Pattern SLOW_LATENCY_PATTERN = Pattern.compile("slow|latency|response time", Pattern.CASE_INSENSITIVE);
    private static final Pattern SLOW_TIMEOUT_PATTERN = Pattern.compile("slow|timeout|degraded", Pattern.CASE_INSENSITIVE);
    private static final Pattern AUTH_FAILURE_PATTERN = Pattern.compile("failed login|unauthorized|forbidden|invalid credentials", Pattern.CASE_INSENSITIVE);
    
    // iHub-specific error patterns
    private static final Pattern IHUB_SSL_ERROR_PATTERN = Pattern.compile(
            "ssl_error_|could not (?:accept|handshake) ssl|certificate verify failed",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern IHUB_SOAP_ERROR_PATTERN = Pattern.compile(
            "http error|soap http exception|processsoaperror|soap error|faultcode|faultstring",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern IHUB_CONNECTION_PATTERN = Pattern.compile(
            "failed to (?:connect|write|read|call)|connection (?:closed|refused)|error reading from socket",
            Pattern.CASE_INSENSITIVE);
    
    // ENHANCED: Additional pattern recognition for contextual analysis
    // Session/Request tracking patterns
    private static final Pattern SESSION_ID_PATTERN = Pattern.compile(
            "(?:session[_\\-]?id|jsessionid|sid|sess)[=:\\s]?([a-zA-Z0-9\\-_]{8,64})",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern REQUEST_ID_PATTERN = Pattern.compile(
            "(?:request[_\\-]?id|req[_\\-]?id|trace[_\\-]?id|correlation[_\\-]?id|x-request-id)[=:\\s]?([a-zA-Z0-9\\-_]{8,64})",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern USER_ID_PATTERN = Pattern.compile(
            "(?:user[_\\-]?id|uid|user)[=:\\s]?([a-zA-Z0-9@._\\-]{3,64})",
            Pattern.CASE_INSENSITIVE);
    
    // IP address pattern (IPv4)
    private static final Pattern IP_ADDRESS_PATTERN = Pattern.compile(
            "\\b((?:25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.){3}(?:25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\b");
    
    // HTTP status code patterns
    private static final Pattern HTTP_STATUS_PATTERN = Pattern.compile(
            "(?:HTTP[/\\s]?\\d?\\.?\\d?\\s*|status[=:\\s]?|code[=:\\s]?)(\\d{3})\\b",
            Pattern.CASE_INSENSITIVE);
    
    // Stack trace detection
    private static final Pattern STACK_TRACE_PATTERN = Pattern.compile(
            "^\\s*at\\s+[a-zA-Z0-9$_.]+\\([^)]*\\)$|^Caused by:|^\\s+\\.\\.\\.\\s*\\d+\\s*more$",
            Pattern.MULTILINE);
    
    // Database error patterns
    private static final Pattern DB_ERROR_PATTERN = Pattern.compile(
            "sql(?:exception|error)|deadlock|lock timeout|constraint violation|ora-\\d+|mysql error|pg::|connection pool",
            Pattern.CASE_INSENSITIVE);
    
    // Memory/resource patterns  
    private static final Pattern MEMORY_PATTERN = Pattern.compile(
            "out of memory|heap space|gc overhead|memory leak|oom|cannot allocate",
            Pattern.CASE_INSENSITIVE);
    
    // Thread/concurrency patterns
    private static final Pattern THREAD_PATTERN = Pattern.compile(
            "deadlock detected|thread pool|executor rejected|queue full|thread blocked",
            Pattern.CASE_INSENSITIVE);

    private final TextCleaningService textCleaningService;
    private final CentralizedAIService aiService;
    private final EmbeddingStoreService embeddingStoreService;
    private final DocumentIngestionService documentIngestionService;
    private final DocumentContentStore documentContentStore;
    private final ConfluenceManagementService confluenceManagementService;
    private final ValueEdgeService valueEdgeService;
    private final LogPatternService patternService;
    private final LogSearchService searchService;
    private final LogPersistenceService persistenceService;

    public LogAnalysisService(TextCleaningService textCleaningService,
            CentralizedAIService aiService,
            EmbeddingStoreService embeddingStoreService,
            DocumentIngestionService documentIngestionService,
            DocumentContentStore documentContentStore,
            ConfluenceManagementService confluenceManagementService,
            ValueEdgeService valueEdgeService,
            LogPatternService patternService,
            LogSearchService searchService,
            LogPersistenceService persistenceService) {
        this.textCleaningService = textCleaningService;
        this.aiService = aiService;
        this.embeddingStoreService = embeddingStoreService;
        this.documentIngestionService = documentIngestionService;
        this.documentContentStore = documentContentStore;
        this.confluenceManagementService = confluenceManagementService;
        this.valueEdgeService = valueEdgeService;
        this.patternService = patternService;
        this.searchService = searchService;
        this.persistenceService = persistenceService;
    }

    public void analyzeLog(MultipartFile file, List<String> keyPoints, List<String> errors, Map<String, Object> meta) {
        log.info("========== LOG ANALYSIS SERVICE ==========");
        long startTime = System.currentTimeMillis();

        try {
            // Read content
            String content = new String(file.getBytes(), StandardCharsets.UTF_8);
            String[] rawLines = content.split("\r?\n");
            log.info("Read {} raw lines", rawLines.length);

            // PARALLEL PHASE 1: Clean content AND detect format simultaneously
            // Text cleaning and format detection can run in parallel since they work on raw content
            log.info("Starting parallel text cleaning and format detection...");
            
            CompletableFuture<String> cleaningFuture = CompletableFuture.supplyAsync(() -> {
                CleaningOptions options = CleaningOptions.defaultOptions();
                return textCleaningService.cleanText(content, options);
            });
            
            CompletableFuture<LogFormatDetector> detectorFuture = CompletableFuture.supplyAsync(() -> 
                LogFormatFactory.detectFormat(rawLines)
            );
            
            // Wait for both to complete
            String cleanedContent = cleaningFuture.get(10, TimeUnit.SECONDS);
            LogFormatDetector detector = detectorFuture.get(10, TimeUnit.SECONDS);
            
            String[] lines = cleanedContent.split("\r?\n");
            log.info("Cleaned {} lines, detected format: {} ({}ms)", 
                    lines.length, detector.getFormatName(), System.currentTimeMillis() - startTime);

            // Perform analysis (fills meta with results)
            List<Integer> errorIndices = new ArrayList<>();
            analyzeLogLines(lines, keyPoints, errors, meta, detector, errorIndices);

            String issue = (String) meta.getOrDefault("_question", "General log analysis");
            if (issue == null || issue.isBlank()) {
                issue = "General Log Analysis requested";
            }

            // Format context info for the prompt
            String totalLines = String.valueOf(meta.get("totalLines"));
            String timeRange = String.valueOf(meta.get("timeRange"));
            String errorCounts = String.valueOf(meta.get("errorCounts"));

            // Knowledge Base Search (RAG) - Multi-Stage
            log.info("Searching Knowledge Base for relevant patterns (Multi-Stage)...");
            Set<String> searchQueries = new LinkedHashSet<>();
            searchQueries.add(issue);

            // Stage 2: Smart Batch Search for Knowledge Base patterns
            // Strategy: Group similar errors → Search in parallel batches → Early termination
            @SuppressWarnings("unchecked")
            Map<String, Integer> allErrorBuckets = (Map<String, Integer>) meta.get("allErrorBuckets");
            @SuppressWarnings("unchecked")
            Map<String, Integer> topErrors = (Map<String, Integer>) meta.get("topErrors");
            
            // Use full error buckets if available, fallback to topErrors
            Map<String, Integer> errorsToSearch = allErrorBuckets != null ? allErrorBuckets : topErrors;
            
            // SMART GROUPING: Cluster similar errors to reduce search count
            // e.g., 100 unique errors → 15-25 representative groups
            List<Map.Entry<String, Integer>> sortedErrors = new ArrayList<>();
            if (errorsToSearch != null && !errorsToSearch.isEmpty()) {
                // Group similar errors and pick the most frequent representative from each group
                Map<String, Map.Entry<String, Integer>> errorGroups = patternService.groupSimilarErrors(errorsToSearch);
                log.info("Grouped {} unique errors into {} representative patterns", 
                        errorsToSearch.size(), errorGroups.size());
                
                sortedErrors = errorGroups.values().stream()
                        .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                        .collect(Collectors.toList());
            }

            log.info("Firing parallel KB searches for top {} error patterns...", sortedErrors.size());
            List<CompletableFuture<List<EmbeddingMatch<TextSegment>>>> searchFutures = new ArrayList<>();

            // OPTIMIZATION: Start Confluence and ValueEdge searches optimistically in parallel with KB search
            @SuppressWarnings("unchecked")
            Map<String, String> topErrorSamples = (Map<String, String>) meta.get("topErrorSamples");
            String searchKeywords = searchService.extractSearchKeywords(topErrors, topErrorSamples);
            String username = (String) meta.get("_username");
            
            CompletableFuture<List<dev.langchain4j.data.document.Document>> confluenceSearchFuture = null;
            CompletableFuture<List<ValueEdgeTicket>> valueEdgeSearchFuture = null;
            
            if (!searchKeywords.isEmpty()) {
                log.info("Starting optimistic Confluence search in parallel with KB search...");
                confluenceSearchFuture = CompletableFuture.supplyAsync(() -> 
                    confluenceManagementService.searchLiveConfluence(searchKeywords, username)
                );
                
                // Also search ValueEdge for related defects/user stories using error-specific search
                log.info("Starting optimistic ValueEdge search in parallel with KB search...");
                // Build error context with stack traces for better ValueEdge matching
                int totalErrorCount = topErrors.values().stream().mapToInt(Integer::intValue).sum();
                String errorContextForValueEdge = searchService.buildErrorContextForValueEdge(topErrors, topErrorSamples, totalErrorCount);
                final String veSearchContext = errorContextForValueEdge.isEmpty() ? searchKeywords : errorContextForValueEdge;
                valueEdgeSearchFuture = CompletableFuture.supplyAsync(() ->
                    valueEdgeService.searchWorkItemsByError(veSearchContext, 10)
                );
            }

            // SMART BATCH SEARCH: Process errors in batches with early termination
            // Batch 1: High priority (top 10 by frequency) - 2s timeout
            // Batch 2: Medium priority (next 15) - 2s timeout  
            // Batch 3+: Remaining groups - 1s timeout each, stop if enough matches
            final int BATCH_SIZE = 10;
            final int MIN_GOOD_MATCHES = 5; // Stop if we find this many high-quality matches
            final double HIGH_QUALITY_THRESHOLD = 0.85;
            
            int totalErrors = sortedErrors.size();
            int batchCount = (totalErrors + BATCH_SIZE - 1) / BATCH_SIZE;
            log.info("Processing {} error groups in {} batches", totalErrors, batchCount);
            
            for (int batch = 0; batch < batchCount; batch++) {
                int start = batch * BATCH_SIZE;
                int end = Math.min(start + BATCH_SIZE, totalErrors);
                int batchTimeout = (batch == 0) ? 2 : 1; // First batch gets more time
                
                List<Map.Entry<String, Integer>> batchErrors = sortedErrors.subList(start, end);
                
                for (Map.Entry<String, Integer> entry : batchErrors) {
                    String errorLine = entry.getKey();

                    // 1. Full error string search
                    searchFutures.add(
                            CompletableFuture.supplyAsync(() -> embeddingStoreService.searchMatches(errorLine, 3, 0.75)));

                    // 2. Error Code targeted search
                    Matcher codeMatcher = ERROR_CODE_PATTERN.matcher(errorLine);
                    if (codeMatcher.find()) {
                        String codeQuery = "Error Code " + codeMatcher.group(1);
                        searchFutures.add(CompletableFuture
                                .supplyAsync(() -> embeddingStoreService.searchMatches(codeQuery, 2, 0.82)));
                    }

                    // 3. OS Error targeted search
                    Matcher osMatcher = OS_ERROR_PATTERN.matcher(errorLine);
                    if (osMatcher.find()) {
                        String osQuery = "OS Error " + osMatcher.group(1);
                        searchFutures.add(
                                CompletableFuture.supplyAsync(() -> embeddingStoreService.searchMatches(osQuery, 2, 0.82)));
                    }
                }
                
                // Wait for this batch with timeout
                try {
                    CompletableFuture.allOf(searchFutures.toArray(new CompletableFuture[0]))
                            .get(batchTimeout, TimeUnit.SECONDS);
                } catch (Exception e) {
                    log.debug("Batch {} search timeout after {}s, continuing...", batch + 1, batchTimeout);
                }
                
                // Early termination: Check if we have enough high-quality matches
                if (batch > 0) { // Don't skip first batch
                    long goodMatches = searchFutures.stream()
                            .filter(CompletableFuture::isDone)
                            .filter(f -> !f.isCompletedExceptionally())
                            .mapToLong(f -> {
                                try {
                                    return f.get().stream().filter(m -> m.score() > HIGH_QUALITY_THRESHOLD).count();
                                } catch (Exception e) { return 0; }
                            }).sum();
                    
                    if (goodMatches >= MIN_GOOD_MATCHES) {
                        log.info("Found {} high-quality matches after batch {}, skipping remaining {} batches",
                                goodMatches, batch + 1, batchCount - batch - 1);
                        break;
                    }
                }
            }

            // PARALLEL PHASE 2: Run smart truncation IN PARALLEL with KB searches
            // Smart truncation is CPU-bound and doesn't depend on search results
            final String finalCleanedContent = cleanedContent;
            final String[] finalLines = lines;
            final List<Integer> finalErrorIndices = new ArrayList<>(errorIndices);
            CompletableFuture<String> truncationFuture = CompletableFuture.supplyAsync(() -> 
                smartLogTruncate(finalCleanedContent, finalLines, meta, detector, finalErrorIndices)
            );

            // Collect results from completed futures
            long kbSearchStartTime = System.currentTimeMillis();
            log.info("KB searches completed in {}ms", System.currentTimeMillis() - kbSearchStartTime);

            Set<EmbeddingMatch<TextSegment>> uniqueMatches = new HashSet<>();
            for (CompletableFuture<List<EmbeddingMatch<TextSegment>>> future : searchFutures) {
                try {
                    if (future.isDone() && !future.isCompletedExceptionally()) {
                        uniqueMatches.addAll(future.get());
                    }
                } catch (Exception e) {
                    log.warn("Search future failed: {}", e.getMessage());
                }
            }

            // Get truncated content (should be ready by now, runs in parallel with KB searches)
            String promptContent = truncationFuture.get(2, TimeUnit.SECONDS);

            // Track all reference links for explicit inclusion in final response
            // Use a Map to store URL -> formatted link (to deduplicate by URL)
            Map<String, String> allRefLinksMap = new LinkedHashMap<>();

            // --- STAGE 1: LOCAL KNOWLEDGE BASE RESULTS ---
            // uniqueMatches is already populated from the multi-stage search above
            StringBuilder kbContextBuilder = new StringBuilder();

            // Extract unique Confluence URLs from local matches to decide if we need live
            // search
            Set<String> confluenceUrls = uniqueMatches.stream()
                    .map(match -> match.embedded().metadata().getString("source"))
                    .filter(source -> source != null && source.contains("confluence"))
                    .collect(Collectors.toCollection(LinkedHashSet::new));

            // Add local links to our collection (use URL as key to deduplicate)
            confluenceUrls.forEach(url -> allRefLinksMap.putIfAbsent(url, "- " + url));

            boolean needsEnrichment = uniqueMatches.isEmpty()
                    || uniqueMatches.stream().noneMatch(m -> m.score() > 0.85)
                    || confluenceUrls.isEmpty();

            if (!uniqueMatches.isEmpty()) {
                log.info("Found {} local KB matches", uniqueMatches.size());
                String localKbContext = uniqueMatches.stream()
                        .map(match -> {
                            String text = match.embedded().text();
                            String source = match.embedded().metadata().getString("source");
                            return String.format("--- Knowledge Base Match (Similarity: %.2f)%s ---\n%s",
                                    match.score(),
                                    (source != null ? " Source: " + source : ""),
                                    text);
                        })
                        .collect(Collectors.joining("\n\n"));

                // Limit KB context size to prevent context window overflow
                if (localKbContext.length() > 6000) {
                    localKbContext = localKbContext.substring(0, 6000) + "... [truncated]";
                }
                kbContextBuilder.append(localKbContext);

                if (!confluenceUrls.isEmpty()) {
                    kbContextBuilder.append("\n\nRECOMMENDED CONFLUENCE ARTICLES (from Knowledge Base):\n");
                    for (String url : confluenceUrls) {
                        kbContextBuilder.append("- ").append(url).append("\n");
                    }
                }
            }

            // --- STAGE 2: LIVE CONFLUENCE RESULTS (from optimistic parallel search) ---
            if (needsEnrichment && confluenceSearchFuture != null) {
                log.info("Local results insufficient. Waiting for parallel Confluence search (max 3s)...");
                try {
                    // PERFORMANCE: Add 3-second timeout for Confluence search
                    List<dev.langchain4j.data.document.Document> liveDocs = confluenceSearchFuture.get(3, TimeUnit.SECONDS);
                    if (!liveDocs.isEmpty()) {
                        log.info("Found {} live results from Confluence (parallel search)", liveDocs.size());
                        
                        // Filter out duplicates - only add URLs not already in allRefLinksMap
                        List<dev.langchain4j.data.document.Document> uniqueLiveDocs = liveDocs.stream()
                                .filter(doc -> {
                                    String url = doc.metadata().getString("url");
                                    return url != null && !allRefLinksMap.containsKey(url);
                                })
                                .collect(Collectors.toList());
                        
                        if (!uniqueLiveDocs.isEmpty()) {
                            kbContextBuilder.append("\n\n--- LIVE CONFLUENCE SEARCH RESULTS (")
                                    .append(uniqueLiveDocs.size()).append(" new matches in Analytics Space) ---\n");
                            for (dev.langchain4j.data.document.Document liveDoc : uniqueLiveDocs) {
                                String title = liveDoc.metadata().getString("title");
                                String url = liveDoc.metadata().getString("url");
                                String link = "- [" + title + "](" + url + ")";
                                // Use URL as key, formatted link as value (prefer titled link over bare URL)
                                allRefLinksMap.put(url, link);
                                kbContextBuilder.append(link).append("\n");
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("Confluence parallel search failed: {}", e.getMessage());
                }
            } else if (confluenceSearchFuture != null) {
                // Cancel the future if we don't need enrichment (local results were sufficient)
                confluenceSearchFuture.cancel(true);
                log.info("Local KB results sufficient - cancelled parallel Confluence search");
            }

            // --- STAGE 2.5: VALUEEDGE SEARCH RESULTS (from optimistic parallel search) ---
            if (valueEdgeSearchFuture != null) {
                try {
                    // Wait for ValueEdge search with timeout
                    List<ValueEdgeTicket> valueEdgeResults = valueEdgeSearchFuture.get(5, TimeUnit.SECONDS);
                    if (!valueEdgeResults.isEmpty()) {
                        // If only 1 result returned, it's a perfect match
                        boolean isPerfectMatch = valueEdgeResults.size() == 1;
                        log.info("Found {} {} from ValueEdge", 
                                 valueEdgeResults.size(),
                                 isPerfectMatch ? "PERFECT MATCH work item" : "related work items");
                        
                        if (isPerfectMatch) {
                            kbContextBuilder.append("\n\n--- VALUEEDGE RELATED DEFECT ---\n");
                        } else {
                            kbContextBuilder.append("\n\n--- VALUEEDGE RELATED DEFECTS (")
                                    .append(valueEdgeResults.size()).append(" results) ---\n");
                        }
                        
                        int rank = 0;
                        for (ValueEdgeTicket ticket : valueEdgeResults) {
                            rank++;
                            // Simple format: just show ticket link without rank prefix for cleaner output
                            String ticketLink = String.format("- [%s #%s: %s](%s)",
                                    ticket.getStatus() != null ? ticket.getStatus() : "Defect",
                                    ticket.getId(),
                                    ticket.getTitle(),
                                    ticket.getWebUrl() != null ? ticket.getWebUrl() : "#");
                            
                            // Add to reference links map
                            if (ticket.getWebUrl() != null) {
                                allRefLinksMap.putIfAbsent(ticket.getWebUrl(), ticketLink);
                            }
                            
                            kbContextBuilder.append(ticketLink).append("\n");
                            
                            // Include brief description if available
                            if (ticket.getDescription() != null && !ticket.getDescription().isEmpty()) {
                                String briefDesc = ticket.getDescription();
                                if (briefDesc.length() > 200) {
                                    briefDesc = briefDesc.substring(0, 200) + "...";
                                }
                                kbContextBuilder.append("  Summary: ").append(briefDesc).append("\n");
                            }
                            
                            // ENHANCED: Include acceptance criteria for better AI context
                            if (ticket.getAcceptanceCriteria() != null && !ticket.getAcceptanceCriteria().isEmpty()) {
                                String ac = ticket.getAcceptanceCriteria();
                                if (ac.length() > 150) {
                                    ac = ac.substring(0, 150) + "...";
                                }
                                kbContextBuilder.append("  Acceptance Criteria: ").append(ac).append("\n");
                            }
                            
                            // ENHANCED: Include recent comments for resolution hints
                            if (ticket.getComments() != null && !ticket.getComments().isEmpty()) {
                                kbContextBuilder.append("  Recent Comments:\n");
                                ticket.getComments().stream()
                                    .limit(2)
                                    .forEach(c -> {
                                        String commentText = c.getContent() != null ? c.getContent() : "";
                                        if (commentText.length() > 100) {
                                            commentText = commentText.substring(0, 100) + "...";
                                        }
                                        kbContextBuilder.append("    - ").append(commentText).append("\n");
                                    });
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("ValueEdge parallel search failed: {}", e.getMessage());
                }
            }

            // --- STAGE 3: PROMPT SELECTION & AI ANALYSIS ---
            String finalKbContext = kbContextBuilder.toString();
            String prompt;

            if (finalKbContext.isEmpty()) {
                // ULTIMATE FALLBACK: No docs found
                @SuppressWarnings("unchecked")
                Map<String, Integer> counts = (Map<String, Integer>) meta.get("errorCounts");
                int errorTotal = (counts != null)
                        ? (counts.getOrDefault("error", 0) + counts.getOrDefault("critical", 0))
                        : 0;

                boolean hasErrorKeywords = promptContent.toLowerCase().contains("error")
                        || promptContent.toLowerCase().contains("exception")
                        || promptContent.toLowerCase().contains("socket error")
                        || promptContent.toLowerCase().contains("severe")
                        || promptContent.toLowerCase().contains("critical");

                if (errorTotal == 0 && !hasErrorKeywords) {
                    log.info("No errors detected in counts or raw text. Using system health summary prompt.");
                    prompt = String.format(Constants.SYSTEM_HEALTH_LOG_ANALYSIS_PROMPT,
                            totalLines,
                            timeRange,
                            errorCounts,
                            promptContent);
                } else {
                    log.info("Errors detected (Total: {} or Keywords found). Falling back to targeted log summary.",
                            errorTotal);
                    prompt = String.format(Constants.TARGETED_LOG_ANALYSIS_PROMPT,
                            issue,
                            totalLines,
                            timeRange,
                            errorCounts,
                            promptContent);
                }
            } else {
                // RAG Analysis: AI analyzes using the provided context
                log.info("Executing RAG analysis with enriched context.");
                prompt = String.format(Constants.RAG_LOG_ANALYSIS_PROMPT,
                        "Log Analysis Request",
                        totalLines,
                        timeRange,
                        errorCounts,
                        finalKbContext,
                        promptContent);
            }

            // Analyze with AI - this will automatically handle role/persona if username is
            // in meta
            log.info("Starting AI analysis (prompt size: {} chars)...", prompt.length());
            long aiStartTime = System.currentTimeMillis();
            boolean success = aiService.analyzeWithAI(prompt, keyPoints, meta);
            log.info("AI analysis completed in {}ms (success: {})", System.currentTimeMillis() - aiStartTime, success);

            if (success) {
                String aiAnalysis = (String) meta.get("aiAnalysis");
                if (aiAnalysis != null && !allRefLinksMap.isEmpty()) {
                    // Check if links are already cited; if not, append them
                    boolean genericCite = aiAnalysis.contains("confluence.opentext.com");
                    if (!genericCite) {
                        StringBuilder sb = new StringBuilder(aiAnalysis);
                        sb.append("\n\n### 🔗 Reference Links Found\n");
                        // Use the values from the map (formatted links), which are deduplicated by URL
                        allRefLinksMap.values().forEach(l -> sb.append(l).append("\n"));
                        aiAnalysis = sb.toString();
                        meta.put("aiAnalysis", aiAnalysis);
                    }
                }
                // Ensure compatibility with DocumentAnalysisService's expected key
                meta.put("ai_summary", meta.get("aiAnalysis"));
            }

            // Save analysis results to knowledge base for future reference (async - fire and forget)
            String filename = file.getOriginalFilename();
            if (filename != null && success) {
                String aiAnalysis = (String) meta.get("aiAnalysis");
                // Create copies for async execution to avoid concurrency issues
                // MEMORY OPTIMIZATION: Only copy essential fields, not large error samples
                final String finalFilename = filename;
                final String finalAiAnalysis = aiAnalysis;
                final List<String> finalKeyPoints = new ArrayList<>(keyPoints);
                final Map<String, Object> finalMeta = new HashMap<>();
                // Copy only essential metadata for KB storage (avoid copying large topErrorSamples)
                finalMeta.put("errorCounts", meta.get("errorCounts"));
                finalMeta.put("timeRange", meta.get("timeRange"));
                finalMeta.put("topErrors", meta.get("topErrors"));
                finalMeta.put("recommendations", meta.get("recommendations"));
                finalMeta.put("totalLines", meta.get("totalLines"));
                
                // Fire-and-forget: Save to KB asynchronously without blocking response
                CompletableFuture.runAsync(() -> {
                    log.info("Async: Saving analysis to knowledge base...");
                    persistenceService.saveAnalysisToKnowledgeBase(finalFilename, finalAiAnalysis, finalKeyPoints, finalMeta);
                }).exceptionally(ex -> {
                    log.warn("Async save analysis failed: {}", ex.getMessage());
                    return null;
                });
                
                CompletableFuture.runAsync(() -> {
                    log.info("Async: Saving error patterns to knowledge base...");
                    persistenceService.saveErrorPatterns(finalFilename, finalMeta);
                }).exceptionally(ex -> {
                    log.warn("Async save error patterns failed: {}", ex.getMessage());
                    return null;
                });
            }
            
            log.info("========== LOG ANALYSIS COMPLETE in {}ms ==========", System.currentTimeMillis() - startTime);

        } catch (Exception e) {
            log.error("Error analyzing log file", e);
            errors.add("Failed to analyze log file: " + e.getMessage());
        }
    }

    private void analyzeLogLines(String[] lines, List<String> keyPoints, List<String> errors,
            Map<String, Object> meta, LogFormatDetector detector, List<Integer> errorIndices) {
        long analysisStart = System.currentTimeMillis();
        
        int errorCount = 0, warnCount = 0, infoCount = 0;
        int criticalCount = 0;
        int slowCount = 0, timeoutCount = 0;
        int authFailCount = 0;
        int clusterCount = 0, socketErrCount = 0;
        
        // ENHANCED: Contextual analysis counters
        int dbErrorCount = 0, memoryErrorCount = 0, threadErrorCount = 0;
        int stackTraceCount = 0;
        Map<String, Integer> httpStatusCounts = new HashMap<>();
        Set<String> uniqueSessionIds = new HashSet<>();
        Set<String> uniqueRequestIds = new HashSet<>();
        Set<String> uniqueUserIds = new HashSet<>();
        Set<String> uniqueIpAddresses = new HashSet<>();

        // Time range detection
        String firstTs = null, lastTs = null;

        Map<String, Integer> sourceCounts = new HashMap<>();
        Map<String, Integer> errorBuckets = new HashMap<>();
        Map<String, String> errorSamples = new HashMap<>(); // bucketKey -> rawLine
        Map<String, Integer> endpointLatencyIssues = new HashMap<>();
        
        // PERFORMANCE: For very large files, use sampling strategy
        // Always process first 5000 and last 5000 lines fully, sample in between
        final int FULL_SCAN_THRESHOLD = 30000;
        final int HEAD_LINES = 5000;
        final int TAIL_LINES = 5000;
        final int SAMPLE_EVERY = 3; // Sample every 3rd line in middle section
        
        boolean useSampling = lines.length > FULL_SCAN_THRESHOLD;
        if (useSampling) {
            log.info("Large file detected ({} lines). Using sampling strategy for analysis.", lines.length);
        }

        for (int i = 0; i < lines.length; i++) {
            // PERFORMANCE: Skip lines in middle section for very large files (but still catch errors)
            if (useSampling && i >= HEAD_LINES && i < lines.length - TAIL_LINES) {
                // In sampling mode: only process every Nth line OR lines that look like errors
                String quickCheck = lines[i];
                boolean looksLikeError = quickCheck.contains("ERROR") || quickCheck.contains("Exception") 
                        || quickCheck.contains("SEVERE") || quickCheck.contains("FATAL");
                if (!looksLikeError && (i % SAMPLE_EVERY != 0)) {
                    continue; // Skip this line
                }
            }
            
            String line = lines[i];
            Map<String, String> fields = detector.parseLine(line);
            String lower = line.toLowerCase(Locale.ROOT);

            // timestamps
            String ts = fields.get("timestamp");
            if (ts != null) {
                if (firstTs == null)
                    firstTs = ts;
                lastTs = ts;
            }

            // source
            String src = fields.get("source");
            if (src != null) {
                sourceCounts.put(src, sourceCounts.getOrDefault(src, 0) + 1);
            }

            // severity / error detection
            String sev = fields.get("severity");
            boolean isError = false;
            if (sev != null) {
                String sevUpper = sev.toUpperCase();
             // Change 1: Add SEVERE to severity detection
                if (sevUpper.contains("ERROR") || sevUpper.contains("FAIL") || sevUpper.contains("FATAL")
                        || sevUpper.contains("CRITICAL") || sevUpper.contains("EXCEPTION")
                        || sevUpper.contains("SEVERE") || sevUpper.equals("ERR")) {  // <-- ADD SEVERE
                    isError = true;
                }
            }

         // Change 2: Add severe to fallback detection + iHub-specific patterns
            // NOTE: Using pre-compiled patterns for iHub errors (PERFORMANCE optimized)
            if (!isError && (lower.contains("error") || lower.contains("exception") || lower.contains("fail")
                    || lower.contains("severe") || lower.contains("fatal") || lower.contains("critical"))) {
                isError = true;
            }
            
            // iHub-specific error detection using pre-compiled patterns
            if (!isError && (IHUB_SSL_ERROR_PATTERN.matcher(lower).find() ||
                            IHUB_SOAP_ERROR_PATTERN.matcher(lower).find() ||
                            IHUB_CONNECTION_PATTERN.matcher(lower).find())) {
                isError = true;
            }

            if (isError) {
                errorCount++;
                errorIndices.add(i); // Collect for truncation and cascading
             // Change 3: Add SEVERE to critical count
                if (sev != null && (sev.toUpperCase().contains("FATAL") 
                        || sev.toUpperCase().contains("CRITICAL")
                        || sev.toUpperCase().contains("SEVERE"))) {  // <-- ADD SEVERE
                    criticalCount++;
                }
                String key = detector.normalizeErrorKey(line);
                errorBuckets.put(key, errorBuckets.getOrDefault(key, 0) + 1);
                // Keep the first raw sample found for this bucket (preserves casing)
                // Capture error line + next few lines for context (stack traces, messages)
                if (!errorSamples.containsKey(key)) {
                    StringBuilder errorContext = new StringBuilder(line);
                    // Look ahead up to 20 lines for full stack trace and exception details
                    int maxLookAhead = Math.min(i + 20, lines.length);
                    for (int j = i + 1; j < maxLookAhead; j++) {
                        String nextLine = lines[j];
                        String nextLower = nextLine.toLowerCase(Locale.ROOT);
                        // Stop if we hit a new log entry (has timestamp/severity) or empty line
                        Map<String, String> nextFields = detector.parseLine(nextLine);
                        boolean isNewLogEntry = nextFields.get("timestamp") != null 
                                || nextFields.get("severity") != null
                                || nextLine.trim().isEmpty();
                        
                        // Continue if it looks like a continuation (stack trace, "at ", "Caused by:", indented)
                        boolean isContinuation = nextLine.startsWith("\t") 
                                || nextLine.startsWith("    ")
                                || nextLower.trim().startsWith("at ")
                                || nextLower.contains("caused by")
                                || nextLower.contains("exception")
                                || nextLower.contains("faultcode:")    
                                || nextLower.contains("faultstring:")    
                                || nextLower.contains("stacktrace:")     
                                || nextLower.contains(": ")
                                || (nextLine.length() > 0 && !isNewLogEntry);
                        
                        // ENHANCED: Also capture SOAP fault details (common in iHub logs)
                        boolean isSoapFault = nextLower.contains("faultcode") 
                                || nextLower.contains("faultstring")
                                || nextLower.contains("faultactor")
                                || nextLower.contains("<soap:")
                                || nextLower.contains("soap:fault");
                        
                        if ((isContinuation || isSoapFault) && !isNewLogEntry) {
                            errorContext.append(" | ").append(nextLine.trim());
                        } else if (!isSoapFault) {
                            break; // Stop at new log entry (unless it's SOAP fault continuation)
                        }
                    }
                    errorSamples.put(key, errorContext.toString());
                }
            } else if (sev != null) {
                String sevUpper = sev.toUpperCase();
                if (sevUpper.contains("WARN")) {
                    warnCount++;
                } else if (sevUpper.contains("INFO")) {
                    infoCount++;
                }
            }

            // performance / latency hints - OPTIMIZED: Use precompiled patterns
            if (lower.contains("timeout"))
                timeoutCount++;
            if (SLOW_LATENCY_PATTERN.matcher(lower).find())
                slowCount++;
            String endpoint = extractEndpoint(line);
            if (endpoint != null && SLOW_TIMEOUT_PATTERN.matcher(lower).find()) {
                endpointLatencyIssues.put(endpoint, endpointLatencyIssues.getOrDefault(endpoint, 0) + 1);
            }

            // security concerns - OPTIMIZED: Use precompiled pattern
            if (AUTH_FAILURE_PATTERN.matcher(lower).find()) {
                authFailCount++;
            }

            // cluster / networking hints
            if (lower.contains("cluster") || lower.contains("joining cluster")) {
                clusterCount++;
            }
            if (lower.contains("socket") || lower.contains("unable to read data")
                    || lower.contains("connection refused")) {
                socketErrCount++;
            }
            
            // ==================== ENHANCED PATTERN RECOGNITION ====================
            // PERFORMANCE: Only run expensive pattern matching on lines that look relevant
            // These patterns run in parallel with main analysis (no extra passes)
            
            // Database errors (SQL issues, connection pool, deadlocks)
            if (DB_ERROR_PATTERN.matcher(lower).find()) {
                dbErrorCount++;
            }
            
            // Memory/resource issues
            if (MEMORY_PATTERN.matcher(lower).find()) {
                memoryErrorCount++;
            }
            
            // Thread/concurrency issues
            if (THREAD_PATTERN.matcher(lower).find()) {
                threadErrorCount++;
            }
            
            // Stack trace detection
            if (STACK_TRACE_PATTERN.matcher(line).find()) {
                stackTraceCount++;
            }
            
            // HTTP status codes (limit extraction to avoid performance hit)
            if (httpStatusCounts.size() < 20) { // Cap unique status codes tracked
                Matcher httpMatcher = HTTP_STATUS_PATTERN.matcher(line);
                if (httpMatcher.find()) {
                    String status = httpMatcher.group(1);
                    httpStatusCounts.merge(status, 1, Integer::sum);
                }
            }
            
            // Session/Request/User tracking (sample only - limit to 100 unique IDs)
            // This enables contextual understanding without memory explosion
            if (uniqueSessionIds.size() < 100) {
                Matcher sessionMatcher = SESSION_ID_PATTERN.matcher(line);
                if (sessionMatcher.find()) {
                    uniqueSessionIds.add(sessionMatcher.group(1));
                }
            }
            
            if (uniqueRequestIds.size() < 100) {
                Matcher requestMatcher = REQUEST_ID_PATTERN.matcher(line);
                if (requestMatcher.find()) {
                    uniqueRequestIds.add(requestMatcher.group(1));
                }
            }
            
            if (uniqueUserIds.size() < 50) {
                Matcher userMatcher = USER_ID_PATTERN.matcher(line);
                if (userMatcher.find()) {
                    uniqueUserIds.add(userMatcher.group(1));
                }
            }
            
            if (uniqueIpAddresses.size() < 50) {
                Matcher ipMatcher = IP_ADDRESS_PATTERN.matcher(line);
                if (ipMatcher.find()) {
                    uniqueIpAddresses.add(ipMatcher.group());
                }
            }
        }

        // Populate metadata
        meta.put("totalLines", lines.length);
        meta.put("timeRange",
                Map.of("start", firstTs == null ? "unknown" : firstTs, "end", lastTs == null ? "unknown" : lastTs));
        meta.put("sources", topEntries(sourceCounts, 5));
        meta.put("errorCounts",
                Map.of("error", errorCount, "warn", warnCount, "info", infoCount, "critical", criticalCount));
        // Store more errors for comprehensive KB search (was 5, now 20)
        meta.put("topErrors", topEntries(errorBuckets, 20));
        meta.put("allErrorBuckets", errorBuckets); // Keep full error map for thorough analysis
        meta.put("topErrorSamples", errorSamples);
        meta.put("endpointLatencyIssues", topEntries(endpointLatencyIssues, 5));
        meta.put("securityAuthFailures", authFailCount);
        meta.put("timeouts", timeoutCount);
        meta.put("slowPatterns", slowCount);
        
        // ENHANCED: Add contextual analysis metadata
        meta.put("dbErrors", dbErrorCount);
        meta.put("memoryIssues", memoryErrorCount);
        meta.put("threadIssues", threadErrorCount);
        meta.put("stackTraceLines", stackTraceCount);
        meta.put("httpStatusCodes", httpStatusCounts);
        meta.put("uniqueSessions", uniqueSessionIds.size());
        meta.put("uniqueRequests", uniqueRequestIds.size());
        meta.put("uniqueUsers", uniqueUserIds.size());
        meta.put("uniqueIPs", uniqueIpAddresses.size());

        // Key points overview
        keyPoints.add("Analyzed " + lines.length + " log lines. Time range: " + (firstTs == null ? "unknown" : firstTs)
                + " - " + (lastTs == null ? "unknown" : lastTs));
        if (criticalCount > 0)
            keyPoints.add("Critical events: " + criticalCount);
        if (errorCount > 0) {
            keyPoints.add("Errors: " + errorCount + ", Warnings: " + warnCount + ", Info: " + infoCount);
            // Add top unique errors to keyPoints for visibility without cluttering Notes
            if (!errorBuckets.isEmpty()) {
                keyPoints.add("Top occurring errors:");
                topEntries(errorBuckets, 3).forEach((err, count) -> {
                    keyPoints.add(String.format("• %s (%d times)",
                            err.length() > 80 ? err.substring(0, 77) + "..." : err, count));
                });
            }
        }
        if (timeoutCount > 0)
            keyPoints.add("Timeout occurrences: " + timeoutCount);
        if (slowCount > 0)
            keyPoints.add("Slow/latency mentions: " + slowCount);
        if (clusterCount > 0)
            keyPoints.add("Cluster-related events: " + clusterCount);
        if (socketErrCount > 0)
            keyPoints.add("Network/Socket errors detected: " + socketErrCount);
        if (authFailCount > 0)
            keyPoints.add("Security concerns: " + authFailCount + " auth failures.");
        
        // ENHANCED: Contextual analysis key points
        if (dbErrorCount > 0)
            keyPoints.add("Database issues detected: " + dbErrorCount + " (SQL errors, deadlocks, connection issues)");
        if (memoryErrorCount > 0)
            keyPoints.add("Memory issues detected: " + memoryErrorCount + " (OOM, heap space, GC problems)");
        if (threadErrorCount > 0)
            keyPoints.add("Thread/concurrency issues: " + threadErrorCount + " (deadlocks, pool exhaustion)");
        
        // HTTP status code summary (only show error codes 4xx/5xx)
        if (!httpStatusCounts.isEmpty()) {
            long errorStatusCount = httpStatusCounts.entrySet().stream()
                    .filter(e -> e.getKey().startsWith("4") || e.getKey().startsWith("5"))
                    .mapToInt(Map.Entry::getValue)
                    .sum();
            if (errorStatusCount > 0) {
                String errorCodes = httpStatusCounts.entrySet().stream()
                        .filter(e -> e.getKey().startsWith("4") || e.getKey().startsWith("5"))
                        .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                        .limit(5)
                        .map(e -> e.getKey() + "(" + e.getValue() + ")")
                        .collect(Collectors.joining(", "));
                keyPoints.add("HTTP error codes: " + errorCodes);
            }
        }
        
        // Session/request context (helps identify scope of issues)
        if (uniqueSessionIds.size() > 1 || uniqueRequestIds.size() > 1) {
            keyPoints.add(String.format("Request context: %d unique sessions, %d unique request IDs, %d users, %d IPs",
                    uniqueSessionIds.size(), uniqueRequestIds.size(), uniqueUserIds.size(), uniqueIpAddresses.size()));
        }

        // Actionable recommendations
        List<String> recs = new ArrayList<>();
        if (timeoutCount > 0)
            recs.add(
                    "Investigate timeouts: check upstream dependencies, increase client/server timeouts, add retries with backoff.");
        if (!endpointLatencyIssues.isEmpty())
            recs.add(
                    "Optimize slow endpoints: review DB queries, add indexes, cache hot paths, instrument with tracing.");
        if (criticalCount > 0 || errorCount > 0)
            recs.add(
                    "Prioritize critical/error buckets: fix top recurring error signatures, add guards around known failure points.");
        if (authFailCount > 0)
            recs.add("Address security failures: audit login attempts, enforce rate limiting/MFA, verify auth config.");
        
        // ENHANCED: Contextual recommendations
        if (dbErrorCount > 0)
            recs.add("Database issues: check connection pool settings, review slow queries, investigate deadlocks, verify DB connectivity.");
        if (memoryErrorCount > 0)
            recs.add("Memory problems: increase heap size, profile for memory leaks, optimize object retention, tune GC settings.");
        if (threadErrorCount > 0)
            recs.add("Thread issues: review thread pool configurations, check for blocking operations, investigate resource contention.");

        // performance / latency hints
        if (recs.isEmpty())
            recs.add("System appears healthy; add observability alerts for future anomalies.");

        // Cascading Error Detection: Optimized to use pre-calculated indices
        detectCascadingErrors(errorIndices, keyPoints);

        meta.put("recommendations", recs);
        
        log.info("analyzeLogLines completed in {}ms for {} lines ({} errors found)", 
                System.currentTimeMillis() - analysisStart, lines.length, errorCount);
    }

    private void detectCascadingErrors(List<Integer> errorIndices, List<String> keyPoints) {
        if (errorIndices.size() < 10)
            return;

        int windowSize = 100; // line span
        int threshold = 10;
        int maxClusterSize = 0;
        int clusterStartLine = -1;

        for (int i = 0; i < errorIndices.size(); i++) {
            int startIdx = errorIndices.get(i);
            int count = 0;
            // Count how many error indices fall within windowSize lines of startIdx
            for (int j = i; j < errorIndices.size(); j++) {
                if (errorIndices.get(j) - startIdx < windowSize) {
                    count++;
                } else {
                    break;
                }
            }

            if (count > threshold && count > maxClusterSize) {
                maxClusterSize = count;
                clusterStartLine = startIdx;
            }
        }

        if (maxClusterSize > 0) {
            keyPoints.add(String.format("Potential Cascading Error detected: cluster of %d errors found near line %d",
                    maxClusterSize, clusterStartLine + 1));
        }
    }

    private Map<String, Integer> topEntries(Map<String, Integer> map, int limit) {
        return map.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .limit(limit)
                .collect(LinkedHashMap::new, (m, e) -> m.put(e.getKey(), e.getValue()), LinkedHashMap::putAll);
    }

    private String smartLogTruncate(String fullContent, String[] lines, Map<String, Object> meta,
            LogFormatDetector detector, List<Integer> errorIndices) {
        int maxChars = 20000; // Good balance for AI reasoning
        if (fullContent.length() <= maxChars)
            return fullContent;

        StringBuilder sb = new StringBuilder();
        int headChars = 4000;
        int tailChars = 4000;

        // 1. Keep the Head (Startup sequence is usually critical)
        sb.append("--- LOG START (HEAD) ---\n");
        sb.append(fullContent.substring(0, Math.min(fullContent.length(), headChars))).append("\n\n");

        // 2. Keep Context around Errors/Exceptions
        sb.append("--- CRITICAL ERROR CONTEXTS ---\n");
        // Use pre-calculated indices instead of re-scanning everything

        int currentBudget = headChars + tailChars + 500; // buffer
        int lastEnd = -1;

        for (Integer idx : errorIndices) {
            if (currentBudget > maxChars - 1000)
                break;

            // Expand to capture full stack trace
            int start = Math.max(0, idx - 5);
            int end = idx + 10;

            // Smarter end detection: find end of stack trace
            for (int k = idx + 1; k < Math.min(lines.length, idx + 50); k++) {
                String l = lines[k].trim();
                if (l.startsWith("at ") || l.startsWith("... ") || l.contains("\tat ")) {
                    end = k + 1;
                } else {
                    break;
                }
            }
            end = Math.min(lines.length - 1, end);

            // Add Omission Marker if there's a gap
            if (lastEnd != -1 && start > lastEnd) {
                sb.append("\n[... ").append(start - lastEnd).append(" lines omitted ...]\n\n");
            }

            StringBuilder context = new StringBuilder();
            context.append("[Line ").append(idx + 1).append(" context]:\n");
            for (int j = start; j <= end; j++) {
                context.append(lines[j]).append("\n");
            }

            String ctxStr = context.toString();
            sb.append(ctxStr);
            currentBudget += ctxStr.length();
            lastEnd = end;
        }

        // 3. Keep the Tail (Latest state)
        sb.append("\n--- LOG END (TAIL) ---\n");
        sb.append(fullContent.substring(fullContent.length() - Math.min(fullContent.length(), tailChars)));

        return sb.toString();
    }

    private String extractEndpoint(String line) {
        // Try to detect endpoint paths
        int idx = line.indexOf("/");
        if (idx >= 0) {
            String candidate = line.substring(idx).split(" ")[0];
            if (candidate.length() <= 100 && candidate.contains("/") && !candidate.contains("\\")) {
                return candidate;
            }
        }
        return null;
    }
}