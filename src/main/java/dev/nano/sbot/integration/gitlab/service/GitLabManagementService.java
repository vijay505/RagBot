package dev.nano.sbot.integration.gitlab.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.EmbeddingStoreIngestor;
import dev.nano.sbot.integration.valueedge.model.ValueEdgeTicket;
import dev.nano.sbot.integration.valueedge.service.ValueEdgeService;
import dev.nano.sbot.service.DynamicPersonaService;
import dev.nano.sbot.service.TextCleaningService;
import dev.nano.sbot.service.UserProfileService;
import dev.nano.sbot.service.OllamaModelService;

import dev.langchain4j.model.chat.ChatModel;

/**
 * Service for managing GitLab content loading, embedding, and AI-powered analysis.
 * Supports role-based summarization based on user persona.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class GitLabManagementService {

    private static final Logger log = LoggerFactory.getLogger(GitLabManagementService.class);

    private final GitLabDocumentLoader gitLabLoader;
    private final EmbeddingStore<TextSegment> embeddingStore;
    private final EmbeddingModel embeddingModel;
    private final DynamicPersonaService dynamicPersonaService;
    private final UserProfileService userProfileService;
    private final EmbeddingStoreIngestor ingestor;
    private final TextCleaningService textCleaningService;
    private final ValueEdgeService valueEdgeService;
    private final OllamaModelService ollamaModelService;
    private static final int MAX_CONTENT_CHARS = 12000;

    public GitLabManagementService(GitLabDocumentLoader gitLabLoader,
            EmbeddingStore<TextSegment> embeddingStore,
            EmbeddingModel embeddingModel,
            DynamicPersonaService dynamicPersonaService,
            UserProfileService userProfileService,
            TextCleaningService textCleaningService,
            ValueEdgeService valueEdgeService,
            OllamaModelService ollamaModelService) {
        this.gitLabLoader = gitLabLoader;
        this.embeddingStore = embeddingStore;
        this.embeddingModel = embeddingModel;
        this.dynamicPersonaService = dynamicPersonaService;
        this.userProfileService = userProfileService;
        this.textCleaningService = textCleaningService;
        this.valueEdgeService = valueEdgeService;
        this.ollamaModelService = ollamaModelService;
        this.ingestor = EmbeddingStoreIngestor.builder()
                .documentSplitter(DocumentSplitters.recursive(500, 50))
                .embeddingModel(embeddingModel)
                .embeddingStore(embeddingStore)
                .build();
    }

    public Map<String, Object> loadFromUrl(String url, String accessToken, String username) {
        return loadFromUrl(url, accessToken, username, null);
    }

    /**
     * Load GitLab content from URL and add to knowledge base with role-based
     * summarization
     */
    public Map<String, Object> loadFromUrl(String url, String accessToken, String username, String modelId) {
        Map<String, Object> response = new HashMap<>();
        try {
            log.info("Loading GitLab content from URL: {} (user: {})", url, username);
            Document document = gitLabLoader.loadFromUrl(url, accessToken, username);
            String source = document.metadata().getString("source");
            String contentType = document.metadata().getString("content_type");
            String projectPath = document.metadata().getString("project_path");
            log.info("Loaded GitLab {} from project: {}", contentType, projectPath);

            // Ingest into embedding store for RAG (Async to reduce latency for
            // summarization)
            // Includes retry logic to mitigate "Silent Failure" risk
            log.info("Starting async ingestion of GitLab content into embedding store");
            java.util.concurrent.CompletableFuture.runAsync(() -> {
                int maxRetries = 3;
                int attempt = 0;
                while (attempt < maxRetries) {
                    try {
                        ingestDocument(document);
                        log.info("Async ingestion successful for {}", projectPath); // Added success log
                        return; // Success
                    } catch (Exception e) {
                        attempt++;
                        log.warn("Async ingestion attempt {}/{} failed for {}: {}", attempt, maxRetries, projectPath,
                                e.getMessage());
                        if (attempt == maxRetries) {
                            log.error(
                                    "CRITICAL: Failed to ingest GitLab content after {} attempts. Document missing from KB: {}",
                                    maxRetries, projectPath);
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

            // Generate role-based summary immediately (don't wait for ingestion)
            log.info("Generating role-aware summary for GitLab content (user: {}, model: {})",
                    username, modelId != null ? modelId : "default");
            String summary = generateSummary(document, username, modelId);

            response.put("status", "success");
            response.put("message", String.format("Successfully loaded %s from %s and added to knowledge base",
                    contentType, projectPath));
            response.put("summary", summary);
            response.put("projectPath", projectPath);
            response.put("contentType", contentType);
            if ("file".equals(contentType)) {
                response.put("filePath", document.metadata().getString("file_path"));
                response.put("branch", document.metadata().getString("branch"));
            } else if ("wiki".equals(contentType)) {
                response.put("title", document.metadata().getString("title"));
            }
            return response;
        } catch (Exception e) {
            log.error("Failed to load GitLab content: {}", e.getMessage(), e);
            response.put("status", "error");
            response.put("message", "Failed to load GitLab content: " + e.getMessage());
            return response;
        }
    }

    /**
     * Delete embeddings for a specific GitLab URL
     */
    public void deleteUrl(String url) {
        try {
            String source = gitLabLoader.getSourceUrl(url);
            log.info("Deleting embeddings for source: {}", source);

            var filter = dev.langchain4j.store.embedding.filter.MetadataFilterBuilder
                    .metadataKey("source").isEqualTo(source);
            embeddingStore.removeAll(filter);

            log.info("Successfully deleted embeddings for: {}", url);
        } catch (Exception e) {
            log.error("Failed to delete embeddings for url: {}", url, e);
            throw new RuntimeException("Failed to delete embeddings", e);
        }
    }

    /**
     * Load GitLab content for query without storing in embedding store
     */
    public String loadContentForQuery(String url, String accessToken, String username) {
        try {
            log.info("Loading GitLab content for query: {}", url);

            Document document = gitLabLoader.loadFromUrl(url, accessToken, username);
            String content = document.text();

            log.info("Successfully loaded GitLab content ({} chars)", content.length());

            return content;

        } catch (Exception e) {
            log.error("Failed to load GitLab content for query: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to load GitLab content: " + e.getMessage(), e);
        }
    }

    /**
     * Check if URL is a GitLab Merge Request URL
     */
    public boolean isMergeRequestUrl(String url) {
        return gitLabLoader.isMergeRequestUrl(url);
    }

    /**
     * Check if URL is a GitLab Commit URL
     */
    public boolean isCommitUrl(String url) {
        return gitLabLoader.isCommitUrl(url);
    }

    /**
     * Review a GitLab Merge Request using AI (Async)
     * Generates review and posts it as a comment to GitLab
     */
    @org.springframework.scheduling.annotation.Async
    public void processMergeRequestReviewAsync(String url, String accessToken, String username) {
        log.info("Starting Async MR review for URL: {} (user: {})", url, username);
        try {
            Map<String, Object> reviewResult = reviewMergeRequest(url, accessToken, username);
            String reviewContent = (String) reviewResult.get("review");

            if (reviewContent != null && !reviewContent.isEmpty()) {
                // Post to GitLab
                postReviewToGitLab(url, accessToken, reviewContent);
            }
        } catch (Exception e) {
            log.error("Error during async MR review: {}", e.getMessage(), e);
            // Optionally: Try to post error message to GitLab so user knows it failed
            try {
                postReviewToGitLab(url, accessToken, "AI Review Generation Failed: " + e.getMessage());
            } catch (Exception ignored) {
            }
        }
    }

    public void postReviewToGitLab(String url, String accessToken, String reviewContent) {
        log.info("Posting review to GitLab MR: {}", url);
        try {
            // Add header to identify AI review
            String formattedReview = "### Code Review Analysis\n\n" + reviewContent;
            gitLabLoader.postMergeRequestComment(url, accessToken, formattedReview);
        } catch (Exception e) {
            log.error("Failed to post review to GitLab: {}", e.getMessage());
        }
    }

    public Map<String, Object> reviewMergeRequest(String url, String accessToken, String username) {
        return reviewMergeRequest(url, accessToken, username, null);
    }

    /**
     * Review a GitLab Merge Request using AI
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> reviewMergeRequest(String url, String accessToken, String username, String modelId) {
        Map<String, Object> response = new HashMap<>();
        try {
            log.info("Starting MR review for URL: {} (user: {})", url, username);

            // Load MR data
            Map<String, Object> mrData = gitLabLoader.loadMergeRequest(url, accessToken);

            String title = (String) mrData.get("title");
            String author = (String) mrData.get("author");
            String description = (String) mrData.get("description");
            String validChangedLines = (String) mrData.get("validChangedLines");
            List<Map<String, Object>> changes = (List<Map<String, Object>>) mrData.get("changes");

            log.info("Loaded MR '{}' by {} with {} file changes", title, author, changes.size());

            // Value Edge Integration: Extract tickets from description
            StringBuffer valueEdgeContext = new StringBuffer();
            if (description != null && !description.isEmpty()) {
                Set<String> processedIds = new HashSet<>();

                // Strategy 1: Look for explicit IDs (e.g. "Issue 5106323")
                List<String> textIds = valueEdgeService.extractTicketIdsFromText(description);
                log.info("Value Edge - Extracted {} ticket ID(s) from text patterns: {}", textIds.size(), textIds);
                processedIds.addAll(textIds);

                // Strategy 2: Look for Value Edge URLs (e.g. "https://almoctane.../12345")
                List<String> urlIds = valueEdgeService.extractTicketIdsFromUrls(description);
                log.info("Value Edge - Extracted {} ticket ID(s) from URL patterns: {}", urlIds.size(), urlIds);
                processedIds.addAll(urlIds);

                if (processedIds.isEmpty()) {
                    log.info("Value Edge - No ticket IDs found in MR description");
                } else {
                    log.info("Value Edge - Total unique tickets to fetch: {}", processedIds);

                    // Fetch context for all tickets in parallel to optimize latency
                    List<CompletableFuture<Void>> fetchFutures = new ArrayList<>();
                    for (String ticketId : processedIds) {
                        fetchFutures.add(CompletableFuture.runAsync(() -> {
                            try {
                                // Cap context length to prevent overwhelming the LLM
                                if (valueEdgeContext.length() < 10000) {
                                    appendValueEdgeContext(valueEdgeContext, ticketId, null);
                                }
                            } catch (Exception e) {
                                log.warn("Value Edge - Error fetching ticket {}: {}. Continuing review without it.",
                                        ticketId, e.getMessage());
                            }
                        }));
                    }

                    // Wait for all fetches to complete with a global timeout (e.g. 60 seconds)
                    try {
                        CompletableFuture.allOf(fetchFutures.toArray(new CompletableFuture[0]))
                                .get(60, java.util.concurrent.TimeUnit.SECONDS);
                        log.info("Value Edge - Successfully fetched context for all tickets");
                    } catch (Exception e) {
                        log.warn("Value Edge - Timeout or error waiting for ticket context: {}", e.getMessage(), e);
                    }
                }
            } else {
                log.info("Value Edge - MR description is empty, skipping ticket extraction");
            }

            // Build the code changes summary for the prompt
            StringBuilder changesBuilder = new StringBuilder();
            for (Map<String, Object> change : changes) {
                String filePath = (String) change.get("newPath");
                boolean isNew = (boolean) change.get("newFile");
                boolean isDeleted = (boolean) change.get("deletedFile");
                boolean isRenamed = (boolean) change.get("renamedFile");

                String status = isNew ? "[NEW]" : isDeleted ? "[DELETED]" : isRenamed ? "[RENAMED]" : "[MODIFIED]";
                changesBuilder.append(String.format("%s %s\n", status, filePath));

                // Include diff snippet (truncated if too long)
                String diff = (String) change.get("diff");
                if (diff != null && !diff.isEmpty()) {
                    String truncatedDiff = diff.length() > 2000
                            ? diff.substring(0, 2000) + "\n... [diff truncated]"
                            : diff;
                    changesBuilder.append("```diff\n").append(truncatedDiff).append("\n```\n\n");
                }
            }

            // Build the review prompt using the provided template
            String reviewPrompt = buildMergeRequestReviewPrompt(
                    title,
                    author,
                    description != null ? description : "",
                    changesBuilder.toString(),
                    validChangedLines);

            // Append Value Edge context if available
            if (valueEdgeContext.length() > 0) {
                reviewPrompt += "\n\nADDITIONAL CONTEXT FROM LINKED TICKETS:\n" + valueEdgeContext.toString();
                reviewPrompt += "\n\nPlease ensure the implementation aligns with the requirements described in the linked tickets.";
            }

            log.info("Generated review prompt ({} chars)", reviewPrompt.length());

            // Generate AI review using the dedicated system prompt, but append user's
            // persona if available
            log.info("Generating MR review (user: {})", username);

            String systemPrompt = dev.nano.sbot.constant.Constants.GITLAB_MR_REVIEW_SYSTEM_PROMPT;
            var profileOpt = userProfileService.getProfileByUsername(username);

            if (profileOpt.isPresent()) {
                var profile = profileOpt.get();

                // 1. Append Role-Based Context (if exists and is not default)
                if (profile.getRole() != null && !profile.getRole().isEmpty() && !profile.getRole().equals("User")) {
                    systemPrompt += "\n\nCONTEXT: The user reviewing this is a " + profile.getRole() + ". " +
                            "Please highlight issues relevant to this role (e.g., if QA, focus on testability; if DevOps, focus on deployment/config).";
                }

                // 2. Append Custom Persona (if exists) with strong emphasis
                if (profile.getCustomPersona() != null && !profile.getCustomPersona().trim().isEmpty()) {
                    systemPrompt += "\n\n**MANDATORY CUSTOM PERSONA (MUST FOLLOW while keeping the required format):**\n"
                            + profile.getCustomPersona()
                            + "\n\nIMPORTANT: Adapt your tone, focus areas, and perspective to match these custom instructions.";
                }
            }

            String review = dynamicPersonaService.chat(reviewPrompt, systemPrompt,
                    modelId != null ? ollamaModelService.getModel(modelId) : null);

            if (review == null || review.isEmpty()) {
                log.warn("AI review generation returned empty");
                review = generateFallbackReview(mrData);
            }
            // Add Source URL to the top of the review response
            review = "**Source URL:** " + url + "\n\n" + review;


            // Robust verdict extraction: look for approve/reject/changes phrases
            String verdict = "undecided";
            String reviewTrimmed = review.trim();
            String[] lines = reviewTrimmed.split("\\r?\\n");
            for (int i = lines.length - 1; i >= 0; i--) {
                String line = lines[i].trim().toLowerCase();
                if (line.contains("final verdict: approve") || line.contains("decision: approve") || line.equals("approve")) {
                    verdict = "approve";
                    break;
                } else if (line.contains("final verdict: request changes") || line.contains("decision: request changes") || line.contains("request changes") || line.contains("reject") || line.contains("rejected")) {
                    verdict = "reject";
                    break;
                }
            }

            response.put("status", "success");
            response.put("review", review);
            response.put("verdict", verdict);
            response.put("mrTitle", title);
            response.put("mrAuthor", author);
            response.put("projectPath", mrData.get("projectPath"));
            response.put("mrIid", mrData.get("mrIid"));
            response.put("webUrl", mrData.get("webUrl"));
            response.put("changesCount", mrData.get("changesCount"));
            response.put("sourceBranch", mrData.get("sourceBranch"));
            response.put("targetBranch", mrData.get("targetBranch"));

            log.info("MR review completed successfully");
            return response;

        } catch (Exception e) {
            log.error("Failed to review MR: {}", e.getMessage(), e);
            response.put("status", "error");
            response.put("message", "Failed to review Merge Request: " + e.getMessage());
            return response;
        }
    }

    public Map<String, Object> reviewCommit(String url, String accessToken, String username) {
        return reviewCommit(url, accessToken, username, null);
    }

    /**
     * Review a GitLab Commit using AI
     * Analyzes code changes and provides structured feedback as a Senior Developer
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> reviewCommit(String url, String accessToken, String username, String modelId) {
        Map<String, Object> response = new HashMap<>();
        try {
            log.info("Starting Commit review for URL: {} (user: {})", url, username);

            // Load Commit data
            Map<String, Object> commitData = gitLabLoader.loadCommit(url, accessToken);

            String sha = (String) commitData.get("sha");
            String shortId = (String) commitData.get("shortId");
            String author = (String) commitData.get("author");
            String message = (String) commitData.get("message");
            String validChangedLines = (String) commitData.get("validChangedLines");
            List<Map<String, Object>> changes = (List<Map<String, Object>>) commitData.get("changes");

            log.info("Loaded Commit '{}' by {} with {} file changes", shortId, author, changes.size());

            // Build the code changes summary for the prompt
            StringBuilder changesBuilder = new StringBuilder();
            for (Map<String, Object> change : changes) {
                String filePath = (String) change.get("newPath");
                boolean isNew = (boolean) change.get("newFile");
                boolean isDeleted = (boolean) change.get("deletedFile");
                boolean isRenamed = (boolean) change.get("renamedFile");

                String status = isNew ? "[NEW]" : isDeleted ? "[DELETED]" : isRenamed ? "[RENAMED]" : "[MODIFIED]";
                changesBuilder.append(String.format("%s %s\n", status, filePath));

                // Include diff snippet (truncated if too long)
                String diff = (String) change.get("diff");
                if (diff != null && !diff.isEmpty()) {
                    String truncatedDiff = diff.length() > 2000
                            ? diff.substring(0, 2000) + "\n... [diff truncated]"
                            : diff;
                    changesBuilder.append("```diff\n").append(truncatedDiff).append("\n```\n\n");
                }
            }

            // Build files changed list (without diffs)
            StringBuilder filesChangedBuilder = new StringBuilder();
            for (Map<String, Object> change : changes) {
                String filePath = (String) change.get("newPath");
                boolean isNew = (boolean) change.get("newFile");
                boolean isDeleted = (boolean) change.get("deletedFile");
                boolean isRenamed = (boolean) change.get("renamedFile");
                String status = isNew ? "[NEW]" : isDeleted ? "[DELETED]" : isRenamed ? "[RENAMED]" : "[MODIFIED]";
                filesChangedBuilder.append(String.format("%s %s\n", status, filePath));
            }

            // Build the review prompt using the commit review template
            String reviewPrompt = buildCommitReviewPrompt(
                    sha,
                    author,
                    message != null ? message : "",
                    filesChangedBuilder.toString(),
                    changesBuilder.toString(),
                    validChangedLines);

            log.info("Generated commit review prompt ({} chars)", reviewPrompt.length());

            // Generate AI review using the dedicated system prompt, but append user's
            // persona if available
            log.info("Generating Commit review (user: {})", username);

            String systemPrompt = dev.nano.sbot.constant.Constants.GITLAB_COMMIT_REVIEW_SYSTEM_PROMPT;
            var profileOpt = userProfileService.getProfileByUsername(username);

            if (profileOpt.isPresent() && profileOpt.get().getCustomPersona() != null
                    && !profileOpt.get().getCustomPersona().trim().isEmpty()) {
                // Append user's custom persona with strong emphasis
                // BUT keep the system prompt first so the structure/formatting rules are respected.
                systemPrompt += "\n\n**MANDATORY CUSTOM PERSONA (MUST FOLLOW while keeping the required format):**\n"
                        + profileOpt.get().getCustomPersona()
                        + "\n\nIMPORTANT: Adapt your tone, focus areas, and perspective to match these custom instructions.";
            }

            String review = dynamicPersonaService.chat(reviewPrompt, systemPrompt,
                    modelId != null ? ollamaModelService.getModel(modelId) : null);

            if (review == null || review.isEmpty()) {
                log.warn("AI review generation returned empty");
                review = generateCommitFallbackReview(commitData);
            }
            // Add Source URL to the top of the review response if webUrl is available
            String webUrl = (String) commitData.get("webUrl");
            if (webUrl != null && !webUrl.isEmpty()) {
                review = "**Source URL:** " + webUrl + "\n\n" + review;
            } else {
                // Fallback to passed URL if specific webUrl not found in map, though map
                // usually has it
                review = "**Source URL:** " + url + "\n\n" + review;
            }

            response.put("status", "success");
            response.put("review", review);
            response.put("commitSha", sha);
            response.put("commitShortId", shortId);
            response.put("commitAuthor", author);
            response.put("commitMessage", message);
            response.put("projectPath", commitData.get("projectPath"));
            response.put("webUrl", commitData.get("webUrl"));
            response.put("changesCount", commitData.get("changesCount"));

            log.info("Commit review completed successfully");
            return response;

        } catch (Exception e) {
            log.error("Failed to review Commit: {}", e.getMessage(), e);
            response.put("status", "error");
            response.put("message", "Failed to review Commit: " + e.getMessage());
            return response;
        }
    }

    private void appendValueEdgeContext(StringBuffer context, String ticketId, ValueEdgeTicket ticketObj) {
        try {
            ValueEdgeTicket ticket = (ticketObj != null) ? ticketObj : valueEdgeService.getTicket(ticketId);

            // Skip processing if configuration is missing or ticket retrieval failed to
            // avoid LLM hallucinations
            if (ticket.getTitle() != null && (ticket.getTitle().startsWith("[CONFIG_ERROR]")
                    || ticket.getTitle().startsWith("[REQUIREMENT_UNAVAILABLE]"))) {
                context.append("\n\n!! WARNING: Could not retrieve requirements for Ticket ").append(ticketId)
                        .append(". !!\n");
                context.append("Details: ").append(ticket.getDescription()).append("\n");
                return;
            }

            // Collect requirements for length check and optional summarization
            StringBuilder rawBuilder = new StringBuilder();
            rawBuilder.append("ID: ").append(ticketId).append("\n");
            rawBuilder.append("Title: ").append(ticket.getTitle()).append("\n");
            rawBuilder.append("Description: ").append(ticket.getDescription()).append("\n");
            if (ticket.getAcceptanceCriteria() != null) {
                rawBuilder.append("Acceptance Criteria: ").append(ticket.getAcceptanceCriteria()).append("\n");
            }

            List<dev.nano.sbot.integration.valueedge.model.ValueEdgeComment> comments = ticket.getComments();
            if (comments != null && !comments.isEmpty()) {
                rawBuilder.append("Recent Discussions/Comments:\n");
                for (var c : comments) {
                    rawBuilder.append("- [").append(c.getAuthor()).append("]: ").append(c.getContent()).append("\n");
                }
            }
            String rawContext = rawBuilder.toString();

            context.append("\n\n--- Value Edge Ticket Context (ID: ").append(ticketId).append(") ---\n");

            // Smart Summarization: If context is too large (> 4000 chars), use LLM to
            // condense it
            if (rawContext.length() > 4000) {
                log.info("Value Edge - Ticket {} context is large ({} chars). Summarizing...", ticketId,
                        rawContext.length());
                try {
                    String summarized = dynamicPersonaService.chat(rawContext,
                            dev.nano.sbot.constant.Constants.VALUEEDGE_REQUIREMENT_SUMMARIZATION_PROMPT, null);
                    log.info("Value Edge - Summary complete for ticket {}", ticketId);
                    context.append("**Note: Content summarized for length.**\n");
                    context.append(summarized).append("\n");
                } catch (Exception e) {
                    log.warn("Value Edge - Summarization failed for ticket {}, using truncated raw content.", ticketId);
                    context.append(rawContext.substring(0, 3500)).append("\n... [truncated]");
                }
            } else {
                context.append(rawContext);
            }

            if (ticket.getWebUrl() != null) {
                context.append("\nView Ticket: ").append(ticket.getWebUrl()).append("\n");
            }
        } catch (Exception e) {
            log.warn("Failed to fetch/append Value Edge ticket details for ID: {}", ticketId, e);
        }
    }

    /**
     * Build the review prompt for a Merge Request following the Solutions Architect
     * template
     */
    private String buildMergeRequestReviewPrompt(String title, String author, String description,
            String changes, String validChangedLines) {
        return String.format(dev.nano.sbot.constant.Constants.GITLAB_MR_REVIEW_TASK_PROMPT,
                title, author, description, changes, validChangedLines);
    }

    /**
     * Build the review prompt for a Commit following the Senior Developer template
     */
    private String buildCommitReviewPrompt(String sha, String author, String message,
            String filesChanged, String changes, String validChangedLines) {
        return String.format(dev.nano.sbot.constant.Constants.GITLAB_COMMIT_REVIEW_TASK_PROMPT,
                sha, author, message, filesChanged, changes, validChangedLines);
    }

    /**
     * Generate a fallback review if AI fails
     */
    private String generateFallbackReview(Map<String, Object> mrData) {
        return String.format(dev.nano.sbot.constant.Constants.GITLAB_MR_FALLBACK_REVIEW,
                mrData.get("title"),
                mrData.get("author"),
                mrData.get("changesCount"));
    }

    /**
     * Generate a fallback commit review if AI fails
     */
    private String generateCommitFallbackReview(Map<String, Object> commitData) {
        return String.format(dev.nano.sbot.constant.Constants.GITLAB_COMMIT_FALLBACK_REVIEW,
                commitData.get("sha"),
                commitData.get("author"),
                commitData.get("changesCount"));
    }

    /**
     * Ingest document into embedding store for RAG
     */
    private void ingestDocument(Document document) {
        try {
            String source = document.metadata().getString("source");
            removeExistingEmbeddings(source);
            ingestor.ingest(document);
            log.info("Successfully ingested GitLab document into embedding store");
        } catch (Exception e) {
            log.error("Failed to ingest document: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to ingest document into knowledge base", e);
        }
    }

    /**
     * Remove existing embeddings for the source to avoid duplicates
     */
    private void removeExistingEmbeddings(String source) {
        // Note: Removing embeddings by metadata filter may not be supported by all
        // embedding stores.
        // For PGVector and similar stores, you may need to implement custom SQL or use
        // the store's native API.
        // This is a best-effort attempt - if it fails, we log a warning and continue.
        if (source != null && !source.isEmpty()) {
            try {
                // Try using the filter API if available
                // In LangChain4j 1.9.x, use
                // dev.langchain4j.store.embedding.filter.MetadataFilterBuilder
                var filter = dev.langchain4j.store.embedding.filter.MetadataFilterBuilder
                        .metadataKey("source").isEqualTo(source);
                embeddingStore.removeAll(filter);
                log.info("Removed existing embeddings for source: {}", source);
            } catch (UnsupportedOperationException e) {
                log.warn("Embedding store does not support removeAll with filter. Duplicates may exist for source: {}",
                        source);
            } catch (Exception e) {
                log.warn("Failed to remove existing embeddings for source {}: {}", source, e.getMessage());
            }
        }
    }

    /**
     * Generate role-based summary of GitLab content
     */
    private String generateSummary(Document document, String username, String modelId) {
        try {
            String content = document.text();
            String contentType = getMetadataOrDefault(document, "content_type", "content");
            String projectPath = getMetadataOrDefault(document, "project_path", "unknown");

            // Use consistent Smart Truncation (Head + Tail)
            String truncatedContent = textCleaningService.smartTruncate(content, null, MAX_CONTENT_CHARS);

            String promptText = buildSummaryPrompt(contentType, projectPath, truncatedContent);
            log.info("Generating role-aware summary for GitLab content (user: {}, model: {})",
                    username, modelId != null ? modelId : "default");

            ChatModel modelToUse = modelId != null ? ollamaModelService.getModel(modelId) : null;
            String summary = dynamicPersonaService.chatWithPersona(promptText, username, modelToUse);
            if (summary != null && !summary.isEmpty()) {
                log.info("Generated summary ({} chars)", summary.length());
                return summary;
            } else {
                log.warn("AI summary generation returned empty, using fallback");
                return generateFallbackSummary(document);
            }
        } catch (Exception e) {
            log.error("Failed to generate AI summary: {}", e.getMessage(), e);
            return generateFallbackSummary(document);
        }
    }

    /**
     * Helper method to get metadata value with default
     */
    private String getMetadataOrDefault(Document document, String key, String defaultValue) {
        String value = document.metadata().getString(key);
        return value != null ? value : defaultValue;
    }

    /**
     * Generate fallback summary if AI fails
     */
    private String generateFallbackSummary(Document document) {
        String contentType = getMetadataOrDefault(document, "content_type", "content");
        String projectPath = getMetadataOrDefault(document, "project_path", "unknown");
        String content = document.text();

        int wordCount = content.split("\\s+").length;
        int lineCount = content.split("\n").length;

        return String.format(
                "GitLab %s from project '%s' loaded successfully. " +
                        "Contains approximately %d words across %d lines. " +
                        "Content is now available in the knowledge base for queries.",
                contentType, projectPath, wordCount, lineCount);
    }

    /**
     * Build summary prompt with content-type-specific instructions
     */
    private String buildSummaryPrompt(String contentType, String projectPath, String content) {
        return String.format("""
                Create a clear, scannable summary of this %s from %s.

                Use this EXACT structure:

                ##  Purpose
                [1-2 sentences: What does this code do?]

                ##  Key Components
                - [Component 1: brief description]
                - [Component 2: brief description]
                - [Component 3: brief description]

                ##  Technologies
                [Comma-separated list of frameworks, libraries, tools]

                ##  Important Notes
                [1-2 critical things developers should know]

                ##  Quick Actions
                - [Action 1: Something the user can do]
                - [Action 2: Something the user can ask]

                Guidelines:
                - Be concise - each section should be scannable in 5 seconds
                - Focus on WHAT and WHY, not implementation details
                - Use markdown formatting
                - No generic filler text
                - Tailor complexity to the user's role

                Content to summarize:
                %s
                """, contentType, projectPath, content);
    }

    /**
     * Rephrases a lengthy review into a concise comment for GitLab
     */
    public String rephraseForComment(String content, String username) {
        try {
            String userContext = "My role is Solution Architect. ";
            var userOpt = userProfileService.getProfileByUsername(username);
            if (userOpt.isPresent()) {
                var user = userOpt.get();
                if (user.getCustomPersona() != null && !user.getCustomPersona().isEmpty()) {
                    userContext += "**MANDATORY:** Strictly adopt this persona in your response: " + user.getCustomPersona() + ". ";
                }
            }

            String prompt = String.format(
                    """
                    System: You are a Solution Architect reviewing a Merge Request. 
                    Task: Rephrase the provided analysis into a direct, professional GitLab comment.

                    Strict Requirements:
                    1. POV: Write in the FIRST PERSON ("I have reviewed...", "I am approving..."). 
                    2. ARCHITECTURAL JUSTIFICATION: Start by explicitly stating the decision and justifying it from an architectural perspective (e.g., system stability, data integrity, risk mitigation).
                    3. TONE: Authoritative, professional, and high-level. Avoid phrases like "You can approve" or "The summary is."
                    4. STRUCTURE:
                       - **Decision**: (e.g., Approval or Request for Changes)
                       - **Justification**: (Why this meets or fails architectural standards)
                       - **Key Observations**: (Bullet points on null handling, logging, etc.)
                    5. %s

                    Original Content:
                    %s

                    Final Architect Comment:
                    """,
                    userContext, content);

            List<String> models = ollamaModelService.getAvailableModels();
            String modelToUse = models.contains("llama3") ? "llama3" : (models.isEmpty() ? "llama3" : models.get(0));
            dev.langchain4j.model.chat.ChatModel chatModel = ollamaModelService.getModel(modelToUse);

            return (chatModel != null) ? chatModel.chat(prompt) : "Error: No AI model available.";

        } catch (Exception e) {
            log.error("Failed to rephrase content", e);
            return "Error rephrasing: " + e.getMessage();
        }
    }
}
