package dev.nano.sbot.controller;

import dev.nano.sbot.dto.TranscriptionResponse;
import dev.nano.sbot.service.TranscriptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * Controller for audio/video transcription operations.
 * Supports transcribing audio files (MP3, WAV, M4A, etc.) and video files (MP4, MOV, etc.)
 * using Whisper or similar speech-to-text models.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Transcription", description = "Audio/Video transcription endpoints")
public class TranscriptionController {

    private static final Logger log = LoggerFactory.getLogger(TranscriptionController.class);

    private final TranscriptionService transcriptionService;

    public TranscriptionController(TranscriptionService transcriptionService) {
        this.transcriptionService = transcriptionService;
    }

    /**
     * Transcribe an audio or video file to text
     */
    @Operation(
        summary = "Transcribe audio/video file",
        description = "Transcribe an audio file (MP3, WAV, M4A, OGG, FLAC) or video file (MP4, MOV, AVI, MKV) to text. " +
                     "Uses Whisper for transcription if available, otherwise provides file metadata. " +
                     "The transcription is automatically stored in the knowledge base."
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "200", 
            description = "Transcription successful",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = TranscriptionResponse.class))
        ),
        @ApiResponse(responseCode = "400", description = "Invalid file or unsupported format"),
        @ApiResponse(responseCode = "500", description = "Transcription failed")
    })
    @PostMapping(value = "/transcribe", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<TranscriptionResponse> transcribe(
            @Parameter(description = "Audio or video file to transcribe", required = true)
            @RequestParam("file") MultipartFile file,
            
            @Parameter(description = "Language code (e.g., 'en', 'es', 'fr'). If not specified, language is auto-detected.")
            @RequestParam(value = "language", required = false) String language,
            
            @Parameter(description = "Whether to store transcription in knowledge base")
            @RequestParam(value = "storeInKb", required = false, defaultValue = "true") boolean storeInKb
    ) {
        log.info("Transcription request received for file: {} (size: {} bytes)", 
                 file.getOriginalFilename(), file.getSize());

        try {
            TranscriptionResponse response = transcriptionService.transcribe(file, language);

            // Optionally store transcription in knowledge base
            if (storeInKb && "success".equals(response.getStatus()) && 
                response.getText() != null && !response.getText().isBlank()) {
                try {
                    transcriptionService.storeTranscription(
                        file.getOriginalFilename(), 
                        response.getText()
                    );
                    log.info("Transcription stored in knowledge base for: {}", file.getOriginalFilename());
                } catch (Exception e) {
                    log.warn("Failed to store transcription in KB: {}", e.getMessage());
                    // Don't fail the request, just log the warning
                }
            }

            return ResponseEntity.ok(response);

        } catch (IllegalArgumentException e) {
            log.warn("Invalid transcription request: {}", e.getMessage());
            TranscriptionResponse errorResponse = new TranscriptionResponse();
            errorResponse.setStatus("error");
            errorResponse.setFilename(file.getOriginalFilename());
            errorResponse.setText(e.getMessage());
            return ResponseEntity.badRequest().body(errorResponse);

        } catch (Exception e) {
            log.error("Transcription failed for {}: {}", file.getOriginalFilename(), e.getMessage(), e);
            TranscriptionResponse errorResponse = new TranscriptionResponse();
            errorResponse.setStatus("error");
            errorResponse.setFilename(file.getOriginalFilename());
            errorResponse.setText("Transcription failed: " + e.getMessage());
            return ResponseEntity.internalServerError().body(errorResponse);
        }
    }

    /**
     * Get supported transcription formats
     */
    @Operation(
        summary = "Get supported formats",
        description = "Returns a list of supported audio and video formats for transcription"
    )
    @GetMapping("/transcribe/formats")
    public ResponseEntity<?> getSupportedFormats() {
        return ResponseEntity.ok(java.util.Map.of(
            "audio", java.util.List.of("mp3", "wav", "m4a", "ogg", "flac", "aac", "wma"),
            "video", java.util.List.of("mp4", "mov", "avi", "mkv", "webm", "m4v"),
            "maxSize", "100MB"
        ));
    }
}
