package dev.nano.sbot.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import dev.nano.sbot.service.DynamicPersonaService;
import dev.nano.sbot.service.RAGService;
import dev.nano.sbot.service.DocumentContentStore;
import dev.nano.sbot.service.ConversationMemoryService;
import dev.nano.sbot.service.OllamaModelService;
import dev.nano.sbot.entity.Document;
import dev.nano.sbot.exception.ResourceNotFoundException;
import dev.nano.sbot.dto.ChatMessageRequest;
import java.util.List;

/**
 * Controller for RAG (Retrieval-Augmented Generation) chat operations.
 * Provides endpoints for AI chat, document management, and conversation handling.
 * 
 * @author vvarakavi
 * @since 1.0
 */
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api")
@Tag(name = "Q&A", description = "AI-powered question answering with adaptive single/multi-source routing")
public class RAGController {

    @Autowired
    private final RAGService sBotService;

    @Autowired
    private final DynamicPersonaService dynamicPersonaService;

    @Autowired
    private final DocumentContentStore documentContentStore;

    @Autowired
    private final ConversationMemoryService conversationMemoryService;

    @Autowired
    private final OllamaModelService ollamaModelService;

    public RAGController(RAGService sBotService, DynamicPersonaService dynamicPersonaService,
            DocumentContentStore documentContentStore, ConversationMemoryService conversationMemoryService,
            OllamaModelService ollamaModelService) {
        this.sBotService = sBotService;
        this.dynamicPersonaService = dynamicPersonaService;
        this.documentContentStore = documentContentStore;
        this.conversationMemoryService = conversationMemoryService;
        this.ollamaModelService = ollamaModelService;
    }

    @Operation(summary = "Ask a question (RECOMMENDED)", description = """
            Ask questions with stable conversationId for reliable context tracking across restarts.

            **How it works:**
            1. First request: Send conversationId=null, response includes new conversationId
            2. Subsequent requests: Send the conversationId received from previous response
            3. Context is automatically loaded from database using conversationId

            **Response format:**
            Returns JSON with { answer, conversationId }
            """)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successfully generated answer with conversationId", content = @Content(mediaType = "application/json")),
            @ApiResponse(responseCode = "400", description = "Invalid question", content = @Content(mediaType = "application/json"))
    })
    @PostMapping(value = "/ask", consumes = MediaType.TEXT_PLAIN_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<dev.nano.sbot.dto.ChatResponse> ask(
            @Parameter(description = "Your question about the ingested documents", example = "What are the main findings in the report?", required = true) @RequestBody String question,
            @Parameter(description = "Username for role-based persona (optional)", example = "admin") @RequestHeader(value = "X-Username", required = false) String username,
            @Parameter(description = "Conversation ID for context tracking. Pass null for new conversation, or the conversationId from previous response.", example = "42") @RequestHeader(value = "X-Conversation-Id", required = false) Long conversationId,
            @Parameter(description = "Model ID to use for analysis (optional)", example = "mistral:latest") @RequestHeader(value = "X-Model-Id", required = false) String modelId) {
        try {
            dev.nano.sbot.dto.ChatResponse response = sBotService.askQuestionWithConversationId(question, username,
                    conversationId, modelId);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            dev.nano.sbot.dto.ChatResponse errorResponse = new dev.nano.sbot.dto.ChatResponse(
                    "Sorry, I can't process your question right now. Error: " + e.getMessage());
            return ResponseEntity.badRequest().body(errorResponse);
        }
    }

    @Operation(summary = "Ask with persona", description = """
            Ask a question with a specific persona context. The AI will respond based on:
            1. User's custom persona (if set in profile)
            2. Role-based persona (Engineering Manager, Backend Engineer, etc.)
            3. Default persona (if no user/role specified)
            """)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successfully generated personalized answer"),
            @ApiResponse(responseCode = "400", description = "Invalid request")
    })
    @PostMapping(value = "/ask-with-persona", consumes = MediaType.TEXT_PLAIN_VALUE, produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> askWithPersona(
            @Parameter(description = "Your question", required = true) @RequestBody String question,
            @Parameter(description = "Username for persona lookup", required = false) @RequestHeader(value = "X-Username", required = false) String username) {
        try {
            String response = dynamicPersonaService.chatWithPersona(question, username);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("Error: " + e.getMessage());
        }
    }

    @Operation(summary = "Get available models", description = "Fetch a list of available AI models from the local Ollama instance.")
    @GetMapping(value = "/models", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<String>> getModels() {
        return ResponseEntity.ok(ollamaModelService.getAvailableModels());
    }

    @Operation(summary = "Get all ingested documents")
    @GetMapping("/documents")
    public ResponseEntity<List<dev.nano.sbot.dto.DocumentDTO>> getDocuments() {
        return ResponseEntity.ok(documentContentStore.getAllDocumentMetadata());
    }

    @Operation(summary = "Get chat history")
    @GetMapping("/conversations")
    public ResponseEntity<List<dev.nano.sbot.dto.ConversationDTO>> getConversations(
            @Parameter(description = "Username to fetch history for", required = false) @RequestHeader(value = "X-Username", required = false) String username) {
        return ResponseEntity.ok(conversationMemoryService.getUserConversations(username));
    }

    @Operation(summary = "Get specific conversation by ID")
    @GetMapping("/conversations/{id}")
    public ResponseEntity<dev.nano.sbot.dto.ConversationDTO> getConversationById(
            @Parameter(description = "Conversation database ID", required = true) @org.springframework.web.bind.annotation.PathVariable("id") Long id) {
        dev.nano.sbot.dto.ConversationDTO conversation = conversationMemoryService.getConversationById(id);
        if (conversation == null) {
            throw new ResourceNotFoundException("Conversation not found with id: " + id);
        }
        return ResponseEntity.ok(conversation);
    }

    @Operation(summary = "Append a message to a conversation", description = "Saves a user or assistant message to the specified conversation.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Message saved successfully"),
            @ApiResponse(responseCode = "400", description = "Invalid request")
    })
    @PostMapping("/conversations/{id}/messages")
    public ResponseEntity<Map<String, String>> addConversationMessage(
            @Parameter(description = "Conversation ID", example = "42", required = true) @org.springframework.web.bind.annotation.PathVariable("id") Long conversationId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Message payload with role and content", required = true) @RequestBody ChatMessageRequest request,
            @Parameter(description = "Username for attribution", required = false) @RequestHeader(value = "X-Username", required = false) String usernameHeader) {
        if (request == null || request.getContent() == null || request.getContent().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", "Content is required"));
        }

        String role = Optional.ofNullable(request.getRole()).orElse("assistant").toLowerCase(Locale.ROOT);
        String effectiveUsername = Optional.ofNullable(request.getUsername())
                .filter(name -> !name.isBlank())
                .orElse(Optional.ofNullable(usernameHeader).filter(name -> !name.isBlank()).orElse("admin"));

        if ("user".equals(role)) {
            conversationMemoryService.addUserMessageByConversationId(conversationId, effectiveUsername,
                    request.getContent());
        } else {
            conversationMemoryService.addAssistantMessageByConversationId(conversationId, request.getContent());
        }

        return ResponseEntity.ok(Map.of("status", "saved"));
    }

    @Operation(summary = "Clear knowledge base", description = """
            Clears documents and/or embeddings from the knowledge base.

            **Options:**
            - `documents` - Clear only the documents table
            - `embeddings` - Clear only the vector embeddings table
            - `all` - Clear both documents and embeddings (full reset)
            """)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successfully cleared knowledge base"),
            @ApiResponse(responseCode = "400", description = "Invalid target specified")
    })
    @DeleteMapping("/knowledge-base")
    public ResponseEntity<String> clearKnowledgeBase(
            @Parameter(description = "What to clear: 'documents', 'embeddings', or 'all'", example = "all") @RequestHeader(value = "X-Clear-Target", defaultValue = "all") String target) {
        try {
            switch (target.toLowerCase()) {
                case "documents":
                    documentContentStore.clear();
                    return ResponseEntity.ok("Documents cleared successfully");
                case "embeddings":
                    documentContentStore.clearEmbeddings();
                    return ResponseEntity.ok("Embeddings cleared successfully");
                case "all":
                    documentContentStore.clearAll();
                    return ResponseEntity.ok("All documents and embeddings cleared successfully");
                default:
                    return ResponseEntity.badRequest().body("Invalid target. Use 'documents', 'embeddings', or 'all'");
            }
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("Failed to clear knowledge base: " + e.getMessage());
        }
    }

    @Operation(summary = "Delete a single document", description = "Deletes a document by ID and removes its associated embeddings from the vector store.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successfully deleted document"),
            @ApiResponse(responseCode = "404", description = "Document not found")
    })
    @DeleteMapping("/documents/{id}")
    public ResponseEntity<String> deleteDocument(
            @Parameter(description = "Document ID", example = "1") @org.springframework.web.bind.annotation.PathVariable("id") Long id) {
        try {
            boolean deleted = documentContentStore.deleteDocument(id);
            if (!deleted) {
                throw new ResourceNotFoundException("Document not found with id: " + id);
            }
            return ResponseEntity.ok("Document and its embeddings deleted successfully");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("Failed to delete document: " + e.getMessage());
        }
    }

    @Operation(summary = "View/Download document file", description = "Returns the original file data for viewable documents like PDFs and images. Use this to display documents in the browser.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Successfully retrieved document file"),
            @ApiResponse(responseCode = "404", description = "Document not found or no file data available")
    })
    @GetMapping("/documents/{id}/view")
    public ResponseEntity<byte[]> viewDocument(
            @Parameter(description = "Document ID", example = "1") @org.springframework.web.bind.annotation.PathVariable("id") Long id) {
        Document doc = documentContentStore.getDocumentById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found with id: " + id));

        byte[] fileData = doc.getFileData();

        if (fileData == null || fileData.length == 0) {
            throw new ResourceNotFoundException("No file data available for document with id: " + id);
        }

        String mimeType = doc.getMimeType();
        if (mimeType == null || mimeType.isBlank()) {
            mimeType = "application/octet-stream";
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(mimeType));
        headers.setContentLength(fileData.length);
        // Set Content-Disposition to inline for viewing in browser
        headers.add(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + doc.getFilename() + "\"");

        return ResponseEntity.ok()
                .headers(headers)
                .body(fileData);
    }

    @Operation(summary = "Check if document has viewable file", description = "Returns whether the document has original file data that can be viewed/downloaded.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Check successful")
    })
    @GetMapping("/documents/{id}/has-file")
    public ResponseEntity<Map<String, Object>> hasDocumentFile(
            @Parameter(description = "Document ID", example = "1") @org.springframework.web.bind.annotation.PathVariable("id") Long id) {
        boolean hasFile = documentContentStore.hasFileData(id);

        // We still need mimeType and filename, but we can get them without loading the
        // blob
        // by using the repository's findById which loads the entity (with lazy blob)
        // Since we already checked hasFile efficiently, we only load entity if needed.
        // Actually, to get mimeType we need the entity. But the blob is lazy, so it
        // won't be loaded
        // unless we access it.

        Optional<Document> docOpt = documentContentStore.getDocumentById(id);
        if (docOpt.isEmpty()) {
            return ResponseEntity.ok(Map.of("hasFile", false, "reason", "Document not found"));
        }

        Document doc = docOpt.get();

        return ResponseEntity.ok(Map.of(
                "hasFile", hasFile,
                "mimeType", doc.getMimeType() != null ? doc.getMimeType() : "",
                "filename", doc.getFilename()));
    }

    @Operation(summary = "Delete a conversation by ID", description = "Deletes a specific conversation by its database ID.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successfully deleted conversation"),
            @ApiResponse(responseCode = "404", description = "Conversation not found"),
            @ApiResponse(responseCode = "400", description = "Error deleting conversation")
    })
    @DeleteMapping("/conversations/{id}")
    public ResponseEntity<String> deleteConversationById(
            @Parameter(description = "Database ID of conversation to delete", required = true) @org.springframework.web.bind.annotation.PathVariable("id") Long id) {
        boolean deleted = conversationMemoryService.clearSessionById(id);
        if (!deleted) {
            throw new ResourceNotFoundException("Conversation not found with id: " + id);
        }
        return ResponseEntity.ok("Conversation deleted successfully");
    }

    @Operation(summary = "Create new conversation", description = """
            Creates a new conversation and returns its conversationId.

            **This is the recommended way to start a new chat:**
            1. Call this endpoint to get a new conversationId
            2. Use the conversationId with /api/ask for all messages

            **Response:**
            Returns JSON with { conversationId, message }
            """)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successfully created new conversation"),
            @ApiResponse(responseCode = "400", description = "Error creating conversation")
    })
    @PostMapping("/conversations/new")
    public ResponseEntity<Map<String, Object>> createNewConversation(
            @Parameter(description = "Username for the conversation owner", example = "Guest") @RequestHeader(value = "X-Username", required = false) String username) {
        try {
            var conversation = conversationMemoryService.createNewConversation(username);
            return ResponseEntity.ok(Map.of(
                    "conversationId", conversation.getId(),
                    "message", "New conversation created successfully"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @Operation(summary = "Get conversation usage", description = """
            Returns the current conversation usage statistics for a specific conversation.
            """)
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successfully retrieved conversation usage"),
            @ApiResponse(responseCode = "404", description = "Conversation not found")
    })
    @GetMapping("/conversations/{conversationId}/usage")
    public ResponseEntity<Map<String, Object>> getConversationUsageById(
            @Parameter(description = "Conversation database ID", required = true) @org.springframework.web.bind.annotation.PathVariable("conversationId") Long conversationId) {
        Map<String, Object> usage = conversationMemoryService.getConversationUsageById(conversationId);
        if (usage.isEmpty()) {
            throw new ResourceNotFoundException("Conversation not found with id: " + conversationId);
        }
        return ResponseEntity.ok(usage);
    }
}
