package dev.nano.sbot.controller;

import dev.nano.sbot.service.ConfluenceManagementService;
import dev.nano.sbot.service.DocumentIngestionService;
import dev.nano.sbot.service.UserProfileService;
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
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Controller for Confluence integration and URL ingestion operations.
 * Provides endpoints for loading Confluence pages and generic URLs for RAG.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@RestController
@RequestMapping("/admin/confluence")
@Tag(name = "Confluence & URL Ingestion", description = "Load Confluence pages or generic URLs for analysis/RAG")
public class ConfluenceController {

    private static final Logger log = LoggerFactory.getLogger(ConfluenceController.class);

    private final ConfluenceManagementService confluenceService;
    private final DocumentIngestionService documentIngestionService;
    private final UserProfileService userProfileService;
    private final dev.nano.sbot.service.ConversationMemoryService conversationMemoryService;

    public ConfluenceController(ConfluenceManagementService confluenceService,
                               DocumentIngestionService documentIngestionService,
                               UserProfileService userProfileService,
                               dev.nano.sbot.service.ConversationMemoryService conversationMemoryService) {
        this.confluenceService = confluenceService;
        this.documentIngestionService = documentIngestionService;
        this.userProfileService = userProfileService;
        this.conversationMemoryService = conversationMemoryService;
    }

    /**
     * Load a single page/document from URL (supports Confluence with token or public URLs)
     */
    @Operation(summary = "Load a single page or URL",
        description = "For Confluence URLs, will use saved PAT if X-Username header is provided, or provide an access token. Generic public URLs are also supported (HTML/PDF/text).",
        requestBody = @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(example = "{\n  \"pageUrl\": \"https://your-confluence/wiki/spaces/SPACE/pages/12345/Title\",\n  \"accessToken\": \"abc123\"\n}")))
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Loaded successfully", content = @Content),
        @ApiResponse(responseCode = "400", description = "Invalid request", content = @Content),
        @ApiResponse(responseCode = "500", description = "Server error", content = @Content)
    })
    @PostMapping("/load-page")
    public ResponseEntity<Map<String, Object>> loadPage(
            @org.springframework.web.bind.annotation.RequestBody Map<String, Object> request) {
        
        log.info("=== LOAD PAGE REQUEST ===");
        log.info("Request body: {}", request);
        
        String pageUrl = (String) request.get("pageUrl");
        String accessToken = (String) request.get("accessToken");
        String username = (String) request.get("username"); // Get username from body instead of header
        
        Long conversationId = null;
        Object convIdObj = request.get("conversationId");
        if (convIdObj != null) {
            try {
                conversationId = Long.valueOf(convIdObj.toString());
            } catch (NumberFormatException e) {
                log.warn("Invalid conversationId format: {}", convIdObj);
            }
        }
        
        log.info("Extracted pageUrl: {}", pageUrl);
        log.info("Extracted accessToken: {}", accessToken != null ? "[PROVIDED]" : "[NULL]");
        log.info("Extracted username: {}", username);
        log.info("ConversationId: {}", conversationId);

        if (pageUrl == null || pageUrl.trim().isEmpty()) {
            log.warn("Request rejected: pageUrl is null or empty");
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error", "message", "Page URL is required"));
        }

        // Check if it's a Confluence URL
        boolean isConfluenceUrl = pageUrl.toLowerCase().contains("/wiki/") || 
                                  pageUrl.toLowerCase().contains("/display/") ||
                                  pageUrl.toLowerCase().contains("/pages/viewpage.action");
        
        log.info("Is Confluence URL: {}", isConfluenceUrl);
        
        // If it's Confluence and no explicit token provided, try to get user's saved PAT
        if (isConfluenceUrl && (accessToken == null || accessToken.trim().isEmpty())) {
            log.info("No explicit token provided for Confluence URL. Checking user profile...");
            
            if (username != null && !username.isEmpty()) {
                try {
                    log.info("Attempting to retrieve PAT for user: {}", username);
                    String userPat = userProfileService.getConfluencePat(username);
                    if (userPat != null && !userPat.isEmpty()) {
                        accessToken = userPat;
                        log.info("Successfully retrieved and using saved Confluence PAT for user: {}", username);
                    } else {
                        log.warn("User '{}' does not have a Confluence PAT saved in profile", username);
                    }
                } catch (Exception e) {
                    log.error("Error retrieving Confluence PAT for user '{}': {}", username, e.getMessage(), e);
                }
            } else {
                log.info("No username provided in X-Username header");
            }
            
            // If no token available, we'll still try to load (might be a public page)
            if (accessToken == null || accessToken.trim().isEmpty()) {
                log.info("No access token available. Will attempt to load as public page.");
            }
        }

        try {
            Map<String, Object> responseBody = new HashMap<>();
            if (isConfluenceUrl) {
                // Try loading the page - will work for public pages without token
                Map<String, Object> result = confluenceService.loadPageFromUrl(pageUrl, accessToken, username);
                responseBody.putAll(result);
                
                // Add conversation context for follow-up questions
                if ("success".equals(result.get("status"))) {
                    String summary = (String) result.get("summary");
                    if (summary != null) {
                        String userMsg = "Please load and analyze this Confluence URL: " + pageUrl;
                        Long activeConvId = conversationMemoryService.addUserMessageByConversationId(conversationId, username, userMsg);
                        conversationMemoryService.addAssistantMessageByConversationId(activeConvId, summary);
                        responseBody.put("conversationId", activeConvId);
                    }
                }
            } else {
                String result = documentIngestionService.ingestFromUrl(pageUrl, accessToken, username);
                responseBody.put("status", "success");
                responseBody.put("message", result);
                
                // Add simple conversation context for generic URLs
                String userMsg = "Please load this URL: " + pageUrl;
                Long activeConvId = conversationMemoryService.addUserMessageByConversationId(conversationId, username, userMsg);
                conversationMemoryService.addAssistantMessageByConversationId(activeConvId, result);
                responseBody.put("conversationId", activeConvId);
            }
            return ResponseEntity.ok(responseBody);
        } catch (Exception e) {
            // If loading failed, check if it's an auth issue
            String errorMessage = e.getMessage();
            if (errorMessage != null && (errorMessage.contains("401") || errorMessage.contains("403") || 
                errorMessage.contains("Unauthorized") || errorMessage.contains("authentication"))) {
                // Auth failure - provide helpful message
                String helpMsg = "Failed to access page. ";
                if (accessToken == null || accessToken.trim().isEmpty()) {
                    helpMsg += "This appears to be a private page. Please save your Confluence PAT in Settings and try again.";
                } else {
                    helpMsg += "Authentication failed. Please check your Confluence PAT in Settings.";
                }
                return ResponseEntity.status(401)
                        .body(Map.of("status", "error", "message", helpMsg));
            }
            return ResponseEntity.status(500)
                    .body(Map.of("status", "error", "message", "Failed to load page: " + e.getMessage()));
        }
    }

    /**
     * Delete Confluence content from knowledge base matches by URL
     */
    @Operation(summary = "Delete Confluence content", description = "Remove Confluence content from knowledge base (embeddings) by URL.")
    @PostMapping("/delete")
    public ResponseEntity<Map<String, Object>> deletePage(@org.springframework.web.bind.annotation.RequestBody Map<String, String> request) {
        log.info("=== CONFLUENCE DELETE REQUEST ===");
        String url = request.get("url");
        if (url == null || url.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", "URL is required"));
        }
        try {
            confluenceService.deletePage(url);
            return ResponseEntity.ok(Map.of("status", "success", "message", "Successfully deleted embeddings for URL: " + url));
        } catch (Exception e) {
            log.error("Failed to delete embeddings for URL: " + url, e);
            return ResponseEntity.status(500).body(Map.of("status", "error", "message", "Failed to delete: " + e.getMessage()));
        }
    }

    /**
     * Load multiple Confluence pages from URLs
     */
    @Operation(summary = "Load multiple Confluence pages",
        requestBody = @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(example = "{\n  \"pageUrls\": [\n    \"https://your-confluence/wiki/spaces/SPACE/pages/1\",\n    \"https://your-confluence/wiki/spaces/SPACE/pages/2\"\n  ],\n  \"accessToken\": \"abc123\"\n}")))
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Loaded successfully", content = @Content),
        @ApiResponse(responseCode = "400", description = "Invalid request", content = @Content),
        @ApiResponse(responseCode = "500", description = "Server error", content = @Content)
    })
    @PostMapping("/load-pages")
    public ResponseEntity<Map<String, String>> loadPages(@org.springframework.web.bind.annotation.RequestBody Map<String, Object> request) {
        @SuppressWarnings("unchecked")
        List<String> pageUrls = (List<String>) request.get("pageUrls");
        String accessToken = (String) request.get("accessToken");
        String username = (String) request.get("username");

        if (pageUrls == null || pageUrls.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error", "message", "At least one page URL is required"));
        }

        if (accessToken == null || accessToken.trim().isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error", "message", "Access token is required"));
        }

        try {
	            String result = confluenceService.loadPagesFromUrls(pageUrls, accessToken, username);
            return ResponseEntity.ok(Map.of("status", "success", "message", result));
        } catch (Exception e) {
            return ResponseEntity.status(500)
                    .body(Map.of("status", "error", "message", "Failed to load pages: " + e.getMessage()));
        }
    }

    /**
     * Load all pages from a Confluence space
     */
    @Operation(summary = "Load all pages from a Confluence space",
        requestBody = @RequestBody(required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(example = "{\n  \"baseUrl\": \"https://your-confluence\",\n  \"accessToken\": \"abc123\",\n  \"spaceKey\": \"SPACE\"\n}")))
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Loaded successfully", content = @Content),
        @ApiResponse(responseCode = "400", description = "Invalid request", content = @Content),
        @ApiResponse(responseCode = "500", description = "Server error", content = @Content)
    })
    @PostMapping("/load-space")
    public ResponseEntity<Map<String, String>> loadSpace(@org.springframework.web.bind.annotation.RequestBody Map<String, String> request) {
        String baseUrl = request.get("baseUrl");
        String accessToken = request.get("accessToken");
        String spaceKey = request.get("spaceKey");
        String username = request.get("username");

        if (baseUrl == null || baseUrl.trim().isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error", "message", "Base URL is required"));
        }

        if (accessToken == null || accessToken.trim().isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error", "message", "Access token is required"));
        }

        if (spaceKey == null || spaceKey.trim().isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error", "message", "Space key is required"));
        }

        try {
	            String result = confluenceService.loadPagesFromSpace(baseUrl, accessToken, username, spaceKey);
            return ResponseEntity.ok(Map.of("status", "success", "message", result));
        } catch (Exception e) {
            return ResponseEntity.status(500)
                    .body(Map.of("status", "error", "message", "Failed to load space: " + e.getMessage()));
        }
    }

    /**
     * Upload and ingest a document file into the knowledge base
     */
    @PostMapping(value = "/upload-document", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, String>> uploadDocument(
            @RequestPart("file") MultipartFile file) {
        
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("status", "error", "message", "File is required"));
        }

        try {
            String result = documentIngestionService.ingestFile(file);
            return ResponseEntity.ok(Map.of("status", "success", "message", result));
        } catch (Exception e) {
            return ResponseEntity.status(500)
                    .body(Map.of("status", "error", "message", "Failed to upload document: " + e.getMessage()));
        }
    }
}