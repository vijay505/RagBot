package dev.nano.sbot.integration.gitlab.controller;

import dev.nano.sbot.integration.gitlab.service.GitLabManagementService;
import dev.nano.sbot.service.ConversationMemoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.parameters.RequestBody;

import java.util.Map;

/**
 * Controller for GitLab integration operations.
 * Provides endpoints for loading and analyzing GitLab content with role-based summarization.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@RestController
@RequestMapping("/admin/gitlab")
@Tag(name = "GitLab Integration", description = "Load GitLab repository content for analysis and RAG")
public class GitLabController {

    private static final Logger log = LoggerFactory.getLogger(GitLabController.class);

    private final GitLabManagementService gitLabService;
    private final ConversationMemoryService conversationMemoryService;

    public GitLabController(GitLabManagementService gitLabService,
            ConversationMemoryService conversationMemoryService) {
        this.gitLabService = gitLabService;
        this.conversationMemoryService = conversationMemoryService;
    }

    /**
     * Load GitLab content from URL
     * Supports:
     * - Repository URLs (loads README)
     * - Direct file URLs
     * - Wiki page URLs
     */
    @Operation(summary = "Load GitLab repository content", description = "Load content from GitLab (README, files, wiki pages) and add to knowledge base. "
            +
            "Generates role-based summary based on username. " +
            "Requires GitLab Personal Access Token for private repositories.", requestBody = @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(example = """
                    {
                      "url": "https://gitlab.com/namespace/project",
                      "accessToken": "glpat-xxxxxxxxxxxxxxxxxxxx",
                      "username": "john.doe"
                    }
                    """))))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Content loaded successfully", content = @Content),
            @ApiResponse(responseCode = "400", description = "Invalid request", content = @Content),
            @ApiResponse(responseCode = "401", description = "Authentication failed", content = @Content),
            @ApiResponse(responseCode = "404", description = "Resource not found", content = @Content),
            @ApiResponse(responseCode = "500", description = "Server error", content = @Content)
    })
    @PostMapping("/load-page")
    public ResponseEntity<Map<String, Object>> loadPage(
            @org.springframework.web.bind.annotation.RequestBody Map<String, Object> request) {

        log.info("=== GITLAB LOAD REQUEST ===");
        log.info("Request body: {}", request);

        String url = (String) request.get("url");
        String accessToken = (String) request.get("accessToken");
        String username = (String) request.get("username");

        Long conversationId = null;
        Object convIdObj = request.get("conversationId");
        if (convIdObj != null) {
            try {
                conversationId = Long.valueOf(convIdObj.toString());
            } catch (NumberFormatException e) {
                log.warn("Invalid conversationId format: {}", convIdObj);
            }
        }

        log.info("URL: {}", url);
        log.info("Access Token: {}", accessToken != null ? "[PROVIDED]" : "[NULL]");
        log.info("Username: {}", username);
        log.info("ConversationId: {}", conversationId);

        // Validate URL
        if (url == null || url.trim().isEmpty()) {
            log.warn("Request rejected: URL is null or empty");
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error", "message", "GitLab URL is required"));
        }

        // Validate it's a GitLab URL
        if (!isGitLabUrl(url)) {
            log.warn("Request rejected: Not a GitLab URL: {}", url);
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error", "message",
                            "URL must be a GitLab URL (gitlab.com or self-hosted GitLab)"));
        }

        try {
            String modelId = (String) request.get("model");
            // Load content and get role-based summary
            Map<String, Object> result = gitLabService.loadFromUrl(url, accessToken, username, modelId);

            if ("error".equals(result.get("status"))) {
                // Check if it's an authentication error
                String errorMessage = (String) result.get("message");
                if (errorMessage != null && (errorMessage.contains("Authentication") || errorMessage.contains("401")
                        || errorMessage.contains("403"))) {
                    return ResponseEntity.status(401).body(result);
                }
                if (errorMessage != null && errorMessage.contains("README file not found")) {
                    // Do not return 404, let the service handle and return partial data if possible
                    // Optionally, log or add a warning to the response if needed
                }
                return ResponseEntity.status(500).body(result);
            }

            // Success case: Add to conversation memory so follow-up questions work
            String summary = (String) result.get("summary");
            if (summary != null) {
                String userMsg = "Please load and analyze this GitLab URL: " + url;
                // Add synthetic interaction to memory
                Long activeConvId = conversationMemoryService.addUserMessageByConversationId(conversationId, username,
                        userMsg);
                conversationMemoryService.addAssistantMessageByConversationId(activeConvId, summary);
                // Return the conversationId to the client
                result.put("conversationId", activeConvId);
            }

            return ResponseEntity.ok(result);

        } catch (Exception e) {
            log.error("Failed to load GitLab content: {}", e.getMessage(), e);

            String errorMessage = e.getMessage();
            if (errorMessage != null && (errorMessage.contains("Authentication") || errorMessage.contains("401")
                    || errorMessage.contains("403"))) {
                return ResponseEntity.status(401)
                        .body(Map.of(
                                "status", "error",
                                "message",
                                "Authentication failed. Please provide a valid GitLab Personal Access Token."));
            }
            return ResponseEntity.status(500)
                    .body(Map.of(
                            "status", "error",
                            "message", "Failed to load GitLab content: " + e.getMessage()));
        }
    }

    /**
     * Delete GitLab content from knowledge base matches by URL
     */
    @Operation(summary = "Delete GitLab content", description = "Remove GitLab content from knowledge base (embeddings) by URL.")
    @PostMapping("/delete")
    public ResponseEntity<Map<String, Object>> deletePage(
            @org.springframework.web.bind.annotation.RequestBody Map<String, String> request) {
        log.info("=== GITLAB DELETE REQUEST ===");
        String url = request.get("url");
        if (url == null || url.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", "URL is required"));
        }
        try {
            gitLabService.deleteUrl(url);
            return ResponseEntity
                    .ok(Map.of("status", "success", "message", "Successfully deleted embeddings for URL: " + url));
        } catch (Exception e) {
            log.error("Failed to delete embeddings for URL: " + url, e);
            return ResponseEntity.status(500)
                    .body(Map.of("status", "error", "message", "Failed to delete: " + e.getMessage()));
        }
    }

    /**
     * Check if URL is a GitLab URL
     */
    private boolean isGitLabUrl(String url) {
        if (url == null) {
            return false;
        }
        String lowerUrl = url.toLowerCase();
        // gitlab.com or self-hosted GitLab (common patterns)
        return lowerUrl.contains("gitlab") ||
                lowerUrl.matches("https?://[^/]+/[^/]+/[^/]+.*") &&
                        (lowerUrl.contains("/-/blob/") || lowerUrl.contains("/-/wikis/") ||
                                lowerUrl.contains("/-/merge_requests/") ||
                                lowerUrl.matches("https?://[^/]+/[^/]+/[^/]+/?$"));
    }

    /**
     * Review a GitLab Merge Request
     * Analyzes code changes and provides AI-powered review feedback
     */
    @Operation(summary = "Review GitLab Merge Request", description = "Analyze a GitLab Merge Request and provide AI-powered code review feedback. "
            +
            "Reviews code quality, security, performance, and maintainability. " +
            "Requires GitLab Personal Access Token for private repositories.", requestBody = @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(example = """
                    {
                      "url": "https://gitlab.com/namespace/project/-/merge_requests/123",
                      "accessToken": "glpat-xxxxxxxxxxxxxxxxxxxx",
                      "username": "john.doe"
                    }
                    """))))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Review generated successfully", content = @Content),
            @ApiResponse(responseCode = "400", description = "Invalid request", content = @Content),
            @ApiResponse(responseCode = "401", description = "Authentication failed", content = @Content),
            @ApiResponse(responseCode = "404", description = "Merge Request not found", content = @Content),
            @ApiResponse(responseCode = "500", description = "Server error", content = @Content)
    })
    @PostMapping("/review-mr")
    public ResponseEntity<Map<String, Object>> reviewMergeRequest(
            @org.springframework.web.bind.annotation.RequestBody Map<String, Object> request) {

        log.info("=== GITLAB MR REVIEW REQUEST ===");
        log.info("Request body: {}", request);

        String url = (String) request.get("url");
        String accessToken = (String) request.get("accessToken");
        String username = (String) request.get("username");

        Long conversationId = null;
        Object convIdObj = request.get("conversationId");
        if (convIdObj != null) {
            try {
                conversationId = Long.valueOf(convIdObj.toString());
            } catch (NumberFormatException e) {
                log.warn("Invalid conversationId format: {}", convIdObj);
            }
        }

        log.info("URL: {}", url);
        log.info("Access Token: {}", accessToken != null ? "[PROVIDED]" : "[NULL]");
        log.info("ConversationId: {}", conversationId);

        // Validate URL
        if (url == null || url.trim().isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error", "message", "GitLab Merge Request URL is required"));
        }

        if (!gitLabService.isMergeRequestUrl(url)) {
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error",
                            "message", "URL must be a GitLab Merge Request URL"));
        }

        try {
            String modelId = (String) request.get("model");
            // Generate MR review synchronously
            Map<String, Object> result = gitLabService.reviewMergeRequest(url, accessToken, username, modelId);

            if ("error".equals(result.get("status"))) {
                return ResponseEntity.status(500).body(result);
            }

            // Success case: Add to conversation memory
            String review = (String) result.get("review");
            if (review != null) {
                String userMsg = "Please review this GitLab Merge Request: " + url;
                // Add synthetic interaction to memory
                Long activeConvId = conversationMemoryService.addUserMessageByConversationId(conversationId, username,
                        userMsg);
                conversationMemoryService.addAssistantMessageByConversationId(activeConvId, review);
                // Return the conversationId to the client
                result.put("conversationId", activeConvId);
            }

            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("Failed to review MR: {}", e.getMessage(), e);
            return ResponseEntity.status(500).body(Map.of(
                    "status", "error",
                    "message", "Failed to review Merge Request: " + e.getMessage()));
        }
    }

    /**
     * Post a comment to a GitLab Merge Request
     */
    @Operation(summary = "Post comment to GitLab MR", description = "Post a manually approved or edited AI review comment to a GitLab Merge Request.")
    @PostMapping("/post-comment")
    public ResponseEntity<Map<String, Object>> postComment(
            @org.springframework.web.bind.annotation.RequestBody Map<String, String> request) {

        log.info("=== GITLAB POST COMMENT REQUEST ===");
        String url = request.get("url");
        String accessToken = request.get("accessToken");
        String comment = request.get("comment");

        if (url == null || accessToken == null || comment == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error", "message", "URL, Access Token, and Comment are required"));
        }

        try {
            gitLabService.postReviewToGitLab(url, accessToken, comment);
            return ResponseEntity.ok(Map.of("status", "success", "message", "Successfully posted comment to GitLab"));
        } catch (Exception e) {
            log.error("Failed to post comment to GitLab: {}", e.getMessage(), e);
            return ResponseEntity.status(500)
                    .body(Map.of("status", "error", "message", "Failed to post comment: " + e.getMessage()));
        }
    }

    /**
     * Review a GitLab Commit
     * Analyzes code changes and provides AI-powered review feedback
     */
    @Operation(summary = "Review GitLab Commit", description = "Analyze a GitLab Commit and provide AI-powered code review feedback. "
            +
            "Reviews code quality, security, performance, and maintainability. " +
            "Requires GitLab Personal Access Token for private repositories.", requestBody = @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(example = """
                    {
                      "url": "https://gitlab.com/namespace/project/-/commit/sha",
                      "accessToken": "glpat-xxxxxxxxxxxxxxxxxxxx",
                      "username": "john.doe"
                    }
                    """))))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Review generated successfully", content = @Content),
            @ApiResponse(responseCode = "400", description = "Invalid request", content = @Content),
            @ApiResponse(responseCode = "401", description = "Authentication failed", content = @Content),
            @ApiResponse(responseCode = "404", description = "Commit not found", content = @Content),
            @ApiResponse(responseCode = "500", description = "Server error", content = @Content)
    })
    @PostMapping("/review-commit")
    public ResponseEntity<Map<String, Object>> reviewCommit(
            @org.springframework.web.bind.annotation.RequestBody Map<String, Object> request) {

        log.info("=== GITLAB COMMIT REVIEW REQUEST ===");
        log.info("Request body: {}", request);

        String url = (String) request.get("url");
        String accessToken = (String) request.get("accessToken");
        String username = (String) request.get("username");

        Long conversationId = null;
        Object convIdObj = request.get("conversationId");
        if (convIdObj != null) {
            try {
                conversationId = Long.valueOf(convIdObj.toString());
            } catch (NumberFormatException e) {
                log.warn("Invalid conversationId format: {}", convIdObj);
            }
        }

        log.info("URL: {}", url);
        log.info("Access Token: {}", accessToken != null ? "[PROVIDED]" : "[NULL]");
        log.info("Username: {}", username);
        log.info("ConversationId: {}", conversationId);

        // Validate URL
        if (url == null || url.trim().isEmpty()) {
            log.warn("Request rejected: URL is null or empty");
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error", "message", "GitLab Commit URL is required"));
        }

        // Validate it's a GitLab Commit URL
        if (!gitLabService.isCommitUrl(url)) {
            log.warn("Request rejected: Not a GitLab Commit URL: {}", url);
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error",
                            "message",
                            "URL must be a GitLab Commit URL (e.g., https://gitlab.com/group/project/-/commit/sha)"));
        }

        try {
            String modelId = (String) request.get("model");
            // Generate Commit review
            Map<String, Object> result = gitLabService.reviewCommit(url, accessToken, username, modelId);

            if ("error".equals(result.get("status"))) {
                String errorMessage = (String) result.get("message");
                if (errorMessage != null && (errorMessage.contains("Authentication") ||
                        errorMessage.contains("401") || errorMessage.contains("403"))) {
                    return ResponseEntity.status(401).body(result);
                }
                if (errorMessage != null && errorMessage.contains("404")) {
                    return ResponseEntity.status(404).body(result);
                }
                return ResponseEntity.status(500).body(result);
            }

            // Success case: Add to conversation memory
            String review = (String) result.get("review");
            if (review != null) {
                String userMsg = "Please review this GitLab Commit: " + url;
                // Add synthetic interaction to memory
                Long activeConvId = conversationMemoryService.addUserMessageByConversationId(conversationId, username,
                        userMsg);
                conversationMemoryService.addAssistantMessageByConversationId(activeConvId, review);
                // Return the conversationId to the client
                result.put("conversationId", activeConvId);
            }

            return ResponseEntity.ok(result);

        } catch (Exception e) {
            log.error("Failed to review GitLab Commit: {}", e.getMessage(), e);

            String errorMessage = e.getMessage();
            if (errorMessage != null && (errorMessage.contains("Authentication") ||
                    errorMessage.contains("401") || errorMessage.contains("403"))) {
                return ResponseEntity.status(401)
                        .body(Map.of(
                                "status", "error",
                                "message",
                                "Authentication failed. Please provide a valid GitLab Personal Access Token."));
            }
            return ResponseEntity.status(500)
                    .body(Map.of(
                            "status", "error",
                            "message", "Failed to review Commit: " + e.getMessage()));
        }
    }

    /**
     * Health check endpoint
     */
    @Operation(summary = "Health check", description = "Check if GitLab integration is available")
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        return ResponseEntity.ok(Map.of(
                "status", "ok",
                "service", "GitLab Integration",
                "supportedContentTypes",
                new String[] { "README", "Files", "Wiki Pages", "Merge Request Reviews", "Commit Reviews" }));
    }

    /**
     * Rephrase AI review for commenting
     */
    @Operation(summary = "Rephrase review for comment", description = "Rephrase a lengthy review into a concise comment suitable for GitLab")
    @PostMapping("/rephrase-comment")
    public ResponseEntity<Map<String, String>> rephraseComment(
            @org.springframework.web.bind.annotation.RequestBody Map<String, String> request) {

        String content = request.get("content");
        String username = request.get("username");

        if (content == null || content.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Content is required"));
        }

        String rephrased = gitLabService.rephraseForComment(content, username);
        return ResponseEntity.ok(Map.of("rephrased", rephrased));
    }
}
