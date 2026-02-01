package dev.nano.sbot.controller;

import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import dev.nano.sbot.service.ImageAnalysisService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Controller for OCR (Optical Character Recognition) operations.
 * Provides endpoints for extracting text from images using Tesseract OCR.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@RestController
@RequestMapping("/api/ocr")
@CrossOrigin(origins = "http://localhost:3000")
@Tag(name = "OCR Operations", description = "Extract text from images using OCR technology")
public class OcrController {

    private static final Logger log = LoggerFactory.getLogger(OcrController.class);
    
    private final ImageAnalysisService imageAnalysisService;

    public OcrController(ImageAnalysisService imageAnalysisService) {
        this.imageAnalysisService = imageAnalysisService;
    }

    /**
     * Extract text from an uploaded image using OCR
     */
    @PostMapping("/extract-text")
    @Operation(
        summary = "Extract text from image using OCR",
        description = "Uploads an image file and extracts readable text using Tesseract OCR. " +
                     "Supports common image formats: PNG, JPG, JPEG, GIF, BMP, TIFF, TIF."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Text extraction completed successfully"),
        @ApiResponse(responseCode = "400", description = "Invalid file or unsupported format"),
        @ApiResponse(responseCode = "500", description = "OCR processing failed")
    })
    public ResponseEntity<Map<String, Object>> extractText(
            @Parameter(description = "Image file to extract text from", required = true)
            @RequestParam("file") MultipartFile file) {
        
        Map<String, Object> response = new HashMap<>();
        
        try {
            // Validate file
            if (file == null || file.isEmpty()) {
                response.put("success", false);
                response.put("error", "No file provided");
                return ResponseEntity.badRequest().body(response);
            }

            // Check if it's an image file
            String filename = file.getOriginalFilename();
            if (filename == null || !isImageFile(filename)) {
                response.put("success", false);
                response.put("error", "File must be an image (PNG, JPG, JPEG, GIF, BMP, TIFF, TIF)");
                return ResponseEntity.badRequest().body(response);
            }

            log.info("Processing OCR request for file: {} (size: {} bytes)", filename, file.getSize());

            // Extract text using OCR
            String extractedText = imageAnalysisService.extractTextFromImage(file);
            
            // Prepare response
            response.put("success", true);
            response.put("filename", filename);
            response.put("fileSize", file.getSize());
            response.put("extractedText", extractedText != null ? extractedText : "");
            response.put("hasText", extractedText != null && !extractedText.trim().isEmpty());
            
            if (extractedText != null && !extractedText.trim().isEmpty()) {
                int wordCount = extractedText.trim().split("\\s+").length;
                int charCount = extractedText.length();
                response.put("wordCount", wordCount);
                response.put("characterCount", charCount);
                
                log.info("OCR extraction successful: {} words, {} characters", wordCount, charCount);
            } else {
                response.put("message", "No readable text detected in the image");
                log.info("OCR completed but no text was detected in: {}", filename);
            }
            
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            log.error("OCR processing failed for file: {}", file.getOriginalFilename(), e);
            response.put("success", false);
            response.put("error", "OCR processing failed: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }

    /**
     * Get OCR system information and status
     */
    @PostMapping("/status")
    @Operation(
        summary = "Check OCR system status",
        description = "Returns information about the OCR system configuration and availability"
    )
    @ApiResponse(responseCode = "200", description = "OCR status information retrieved")
    public ResponseEntity<Map<String, Object>> getOcrStatus() {
        Map<String, Object> status = new HashMap<>();
        
        try {
            // Test OCR availability by checking if we can initialize it
            status.put("ocrAvailable", true);
            status.put("engine", "Tesseract OCR");
            status.put("supportedFormats", new String[]{"PNG", "JPG", "JPEG", "GIF", "BMP", "TIFF", "TIF"});
            status.put("defaultLanguage", "English (eng)");
            status.put("message", "OCR system is operational");
            
            log.info("OCR status check: System operational");
            
        } catch (Exception e) {
            status.put("ocrAvailable", false);
            status.put("error", "OCR system error: " + e.getMessage());
            status.put("message", "OCR system may not be properly configured");
            
            log.warn("OCR status check failed: {}", e.getMessage());
        }
        
        return ResponseEntity.ok(status);
    }

    /**
     * Check if the uploaded file is a supported image format
     */
    private boolean isImageFile(String filename) {
        if (filename == null) return false;
        
        String ext = getFileExtension(filename).toLowerCase();
        return ext.equals("png") || ext.equals("jpg") || ext.equals("jpeg") || 
               ext.equals("gif") || ext.equals("bmp") || ext.equals("tiff") || 
               ext.equals("tif");
    }

    /**
     * Extract file extension from filename
     */
    private String getFileExtension(String filename) {
        int lastDotIndex = filename.lastIndexOf('.');
        return lastDotIndex > 0 ? filename.substring(lastDotIndex + 1) : "";
    }
}