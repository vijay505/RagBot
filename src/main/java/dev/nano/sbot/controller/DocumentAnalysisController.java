package dev.nano.sbot.controller;

import dev.nano.sbot.model.DocumentAnalysisResponse;
import dev.nano.sbot.service.DocumentAnalysisService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Controller for AI-powered document analysis operations.
 * Provides endpoints for uploading and analyzing various document formats.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@RestController
@RequestMapping("/analyze")
@Tag(name = "Document Analysis", description = "Upload a document for AI-powered analysis or Q&A")
public class DocumentAnalysisController {

    private static final Logger logger = LoggerFactory.getLogger(DocumentAnalysisController.class);
 
    private final DocumentAnalysisService documentAnalysisService;

    public DocumentAnalysisController(DocumentAnalysisService documentAnalysisService) {
        this.documentAnalysisService = documentAnalysisService;
    }

    // Legacy /logs endpoint removed to avoid confusion; use /analyze/document

    /**
     * Accepts various document types (csv, log, pdf, xls/xlsx, sql) and returns structured JSON summary.
     */
    @Operation(
        summary = "Analyze a document",
        description = "Upload a document (PDF, CSV, LOG, XLS/XLSX, SQL, images, code files). Optionally include a question to get a concise, direct answer."
    )
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Analysis successful",
            content = @Content(mediaType = "application/json",
                schema = @Schema(implementation = DocumentAnalysisResponse.class))),
        @ApiResponse(responseCode = "400", description = "Invalid input", content = @Content),
        @ApiResponse(responseCode = "500", description = "Server error", content = @Content)
    })
    @PostMapping(path = "/document", consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DocumentAnalysisResponse> analyzeDocument(
            @RequestPart("file") MultipartFile file,
            @RequestPart(name = "question", required = false)
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                description = "Optional user question for concise Q&A over the uploaded document",
                content = @Content(examples = @ExampleObject(value = "What are the key points?"))
            ) String question,
            @RequestPart(name = "password", required = false)
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                description = "Optional password for encrypted documents (e.g., protected PDFs)",
                content = @Content(examples = @ExampleObject(value = "SuperSecret123"))
            ) String password,
            @RequestPart(name = "username", required = false)
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                description = "Optional username for role-based persona customization",
                content = @Content(examples = @ExampleObject(value = "Guest"))
            ) String username) {
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        try {
            logger.info("Analyzing document for user: {}", username != null ? username : "Guest");
            DocumentAnalysisResponse resp = documentAnalysisService.analyze(file, question, password, username);
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            logger.error("Error analyzing document: {}", e.getMessage(), e);
            return ResponseEntity.status(500).build();
        }
    }
}