package dev.nano.sbot.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.nano.sbot.configuration.OcrConfiguration;
import dev.nano.sbot.constant.Constants;
import net.sourceforge.tess4j.Tesseract;
import net.sourceforge.tess4j.TesseractException;

/**
 * Service for analyzing images using OCR and AI-powered vision models.
 * Supports text extraction via Tesseract and image understanding via LLM.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class ImageAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(ImageAnalysisService.class);

    private final ChatModel textChatModel;
    private final ChatModel visionChatModel;
    private final Tesseract tesseract;
    private final OcrConfiguration ocrConfig;
    
    // Lock object for thread-safe OCR operations (Tesseract native library is NOT thread-safe)
    private final Object ocrLock = new Object();

    public ImageAnalysisService(
            @Qualifier("textChatModel") ChatModel textChatModel,
            @Qualifier("visionChatModel") ChatModel visionChatModel,
            OcrConfiguration ocrConfig) {
        this.textChatModel = textChatModel;
        this.visionChatModel = visionChatModel;
        this.ocrConfig = ocrConfig;
        
        this.tesseract = new Tesseract();
        
        if (!ocrConfig.isEnabled()) {
            log.info("OCR is disabled in configuration");
            return;
        }

        try {
            String dataPath = initializeTessData();
            tesseract.setDatapath(dataPath);
            tesseract.setLanguage(ocrConfig.getLanguage());
            tesseract.setPageSegMode(ocrConfig.getPageSegMode());
            tesseract.setOcrEngineMode(ocrConfig.getOcrEngineMode());
            
            log.info("Tesseract OCR successfully initialized with datapath: {}", dataPath);
            log.info("Language: {}, PSM: {}, OEM: {}", 
                    ocrConfig.getLanguage(), ocrConfig.getPageSegMode(), ocrConfig.getOcrEngineMode());
                    
        } catch (Exception e) {
            log.error("Failed to initialize Tesseract OCR properly. OCR will be disabled.", e);
            // Don't throw - allow graceful degradation
        }
    }

    /**
     * Extract tessdata from classpath to a temporary directory and return the path
     */
    private String initializeTessData() throws IOException {
        // Use a fixed temp dir name for better debugging (optional)
        Path tempDir = Files.createTempDirectory("tessdata_");
        tempDir.toFile().deleteOnExit();

        log.info("Extracting tessdata to temporary directory: {}", tempDir);

        // List of required traineddata files (add more if you support multiple languages)
        String[] requiredFiles = {"eng.traineddata", "osd.traineddata"}; // osd needed for auto-orientation

        for (String fileName : requiredFiles) {
            String resourcePath = "tessdata/" + fileName;
            InputStream in = getClass().getClassLoader().getResourceAsStream(resourcePath);
            
            if (in == null) {
                log.warn("Required tessdata file not found in resources: {}", resourcePath);
                continue;
            }

            Path outPath = tempDir.resolve(fileName);
            Files.copy(in, outPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            outPath.toFile().deleteOnExit();
            log.info("Extracted: {}", outPath);
            in.close();
        }

        // Optional: verify eng.traineddata exists
        Path engPath = tempDir.resolve("eng.traineddata");
        if (!Files.exists(engPath)) {
            throw new IOException("eng.traineddata was not successfully extracted");
        }

        return tempDir.toString();
    }
    /**
     * Analyze an image file using OCR and AI vision
     */
    public void analyzeImage(MultipartFile file, List<String> keyPoints, List<String> errors, Map<String, Object> metadata) {
        try {
            log.info("Starting image analysis for: {}", file.getOriginalFilename());

            // Read the image
            BufferedImage image = ImageIO.read(file.getInputStream());
            if (image == null) {
                errors.add("Failed to read image file");
                keyPoints.add("Image could not be loaded or is corrupted");
                return;
            }

            // Get image metadata
            int width = image.getWidth();
            int height = image.getHeight();
            String format = getImageFormat(file.getOriginalFilename());
            
            metadata.put("width", width);
            metadata.put("height", height);
            metadata.put("format", format);
            metadata.put("aspectRatio", String.format("%.2f", (double) width / height));

            keyPoints.add(String.format("Image dimensions: %d x %d pixels", width, height));
            keyPoints.add(String.format("Format: %s", format.toUpperCase()));

            // Resize large images to reduce processing time
            BufferedImage processedImage = image;
            if (width > 1920 || height > 1920) {
                log.info("Image is large ({}x{}), resizing for faster processing", width, height);
                processedImage = resizeImage(image, 1920, 1920);
                keyPoints.add("Note: Image was resized for faster processing");
            }

            // Perform OCR text extraction
            String ocrText = extractTextWithOCR(processedImage);
            if (ocrText != null && !ocrText.trim().isEmpty()) {
                metadata.put("ocrText", ocrText.trim());
                int wordCount = ocrText.trim().split("\\s+").length;
                keyPoints.add(String.format("OCR extracted %d words of text", wordCount));
                
                // Add preview of extracted text (first 200 chars)
                String preview = ocrText.trim().length() > 200 
                    ? ocrText.trim().substring(0, 200) + "..." 
                    : ocrText.trim();
                keyPoints.add("OCR Text Preview: " + preview);
            } else {
                keyPoints.add("OCR: No readable text detected in image");
            }

            // Try vision-based analysis if vision model is available
            if (visionChatModel != null) {
                String visionAnalysis = analyzeImageWithVision(file, processedImage);
                // Check if vision returned a meaningful response (not garbage tokens)
                if (isValidVisionResponse(visionAnalysis)) {
                    metadata.put("visionAnalysis", visionAnalysis);
                    keyPoints.add("Vision AI Analysis: " + visionAnalysis);
                } else {
                    // Vision model returned empty/garbage response - fallback to OCR-based summary
                    log.warn("Vision model returned invalid response: '{}', using OCR fallback", 
                            visionAnalysis != null ? visionAnalysis.substring(0, Math.min(50, visionAnalysis.length())) : "null");
                    if (ocrText != null && !ocrText.trim().isEmpty()) {
                        String ocrSummary = generateSummaryFromOCR(ocrText, file.getOriginalFilename());
                        if (ocrSummary != null && !ocrSummary.isEmpty()) {
                            metadata.put("visionAnalysis", ocrSummary);
                            keyPoints.add("AI Analysis (from OCR): " + ocrSummary);
                        }
                    }
                }
            } else {
                // Fallback to filename-based description
                String imageDescription = getAIImageDescription(file);
                if (imageDescription != null && !imageDescription.isEmpty()) {
                    metadata.put("aiDescription", imageDescription);
                    keyPoints.add("Image description (filename-based): " + imageDescription);
                }
                keyPoints.add("Note: Install vision model (ollama pull llama3.2-vision) for detailed image analysis");
            }

            log.info("Image analysis completed successfully");

        } catch (Exception e) {
            log.error("Error analyzing image: {}", e.getMessage(), e);
            errors.add("Image analysis error: " + e.getMessage());
            keyPoints.add("Failed to fully analyze image");
        }
    }

    /**
     * Analyze image using vision-capable AI model
     */
    private String analyzeImageWithVision(MultipartFile file, BufferedImage image) {
        try {
            log.info("Analyzing image with vision model: {}", file.getOriginalFilename());
            
            long startTime = System.currentTimeMillis();
            
            // Detect actual image format
            String imageFormat = getImageFormat(file.getOriginalFilename());
            if ("unknown".equals(imageFormat)) {
                imageFormat = "png"; // default fallback
            }
            
            // Convert image to base64
            log.info("Converting image to base64...");
            String base64Image = imageToBase64String(image, imageFormat);
            log.info("Image converted to base64 (size: {} chars)", base64Image.length());
            
            // Determine MIME type
            String mimeType = "image/" + imageFormat;
            
            String prompt = Constants.IMAGE_ANALYSIS_PROMPT;
            
            // Create user message with image and text
            UserMessage userMessage = UserMessage.from(
                TextContent.from(prompt),
                ImageContent.from(base64Image, mimeType)
            );
            
            log.info("Sending image to vision model (this may take 1-3 minutes for complex images)...");
            
            // Use visionChatModel instead of regular chatModel
            ChatResponse response = visionChatModel.chat(userMessage);
            
            long elapsedTime = System.currentTimeMillis() - startTime;
            
            if (response != null && response.aiMessage() != null) {
                String analysis = response.aiMessage().text();
                log.info("Vision analysis completed in {} seconds: {} characters", 
                        elapsedTime / 1000, analysis.length());
                return analysis;
            }
            
            return null;
        } catch (Exception e) {
            log.warn("Vision analysis failed: {}. Make sure vision model is installed (ollama pull llama3.2-vision)", 
                    e.getMessage());
            return null;
        }
    }

    /**
     * Generate a summary from OCR text when vision model fails or returns insufficient data
     */
    private String generateSummaryFromOCR(String ocrText, String filename) {
        try {
            String prompt = String.format("""
                Analyze the following text extracted from an image screenshot (via OCR).
                Filename: %s
                
                OCR Text:
                %s
                
                Based on the actual content above, provide a concise summary:
                1. What type of content is this? (terminal output, error log, code, diagram labels, form, etc.)
                2. What is the main information or message?
                3. If it contains errors, what is the error and potential cause?
                4. Key details worth noting.
                
                Be specific to what's actually in the text. Do NOT make assumptions about content not present.
                """, filename, ocrText.length() > 2000 ? ocrText.substring(0, 2000) : ocrText);
            
            String response = textChatModel.chat(prompt);
            log.info("Generated OCR-based summary: {} characters", response != null ? response.length() : 0);
            return response != null ? response.trim() : null;
        } catch (Exception e) {
            log.warn("Failed to generate OCR-based summary: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Check if vision model response is valid (not garbage/empty/special tokens)
     */
    private boolean isValidVisionResponse(String response) {
        if (response == null || response.trim().isEmpty()) {
            return false;
        }
        
        String trimmed = response.trim();
        
        // Check minimum length (at least 30 meaningful characters)
        if (trimmed.length() < 30) {
            return false;
        }
        
       // Garbage tokens commonly produced by vision / OCR models on failure
		String[] garbagePatterns = {
				// NLP / tokenizer artifacts
				"<s>", "</s>", "<unk>", "<pad>", "[UNK]", "[PAD]", "[CLS]", "[SEP]", "[MASK]",

				// Unicode replacement & invisible characters
				"\uFFFD", // � replacement character
				"\u200B", // zero-width space
				"\u200C", // zero-width non-joiner
				"\u200D", // zero-width joiner
				"\uFEFF", // BOM

				// Common OCR / vision garbage symbols
				"□", "■", "▪", "▫", "●", "○", "◆", "◇", "�",

				// Line noise / separators often hallucinated
				"____", "----", "====",

				// Repeated punctuation artifacts
				"..", "...", "??", "!!" };

        for (String pattern : garbagePatterns) {
            if (trimmed.contains(pattern)) {
                return false;
            }
        }
        
        // Check if response is mostly non-alphanumeric (garbage)
        long alphanumericCount = trimmed.chars()
                .filter(c -> Character.isLetterOrDigit(c) || Character.isWhitespace(c))
                .count();
        double alphanumericRatio = (double) alphanumericCount / trimmed.length();
        
        if (alphanumericRatio < 0.7) {
            return false;  // Less than 70% readable characters = garbage
        }
        
        return true;
    }

    /**
     * Get AI-powered description of the image content based on filename
     */
    private String getAIImageDescription(MultipartFile file) {
        try {
            String prompt = String.format(
                Constants.IMAGE_DESCRIPTION_PROMPT,
                file.getOriginalFilename()
            );
            
            String response = textChatModel.chat(prompt);
            return response != null ? response.trim() : null;
        } catch (Exception e) {
            log.warn("Failed to get AI image description: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Resize image to fit within max dimensions while maintaining aspect ratio
     */
    private BufferedImage resizeImage(BufferedImage original, int maxWidth, int maxHeight) {
        int originalWidth = original.getWidth();
        int originalHeight = original.getHeight();
        
        double scale = Math.min(
            (double) maxWidth / originalWidth,
            (double) maxHeight / originalHeight
        );
        
        int newWidth = (int) (originalWidth * scale);
        int newHeight = (int) (originalHeight * scale);
        
        BufferedImage resized = new BufferedImage(newWidth, newHeight, original.getType());
        java.awt.Graphics2D g = resized.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, 
                          java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(original, 0, 0, newWidth, newHeight, null);
        g.dispose();
        
        return resized;
    }

    /**
     * Extract image format from filename
     */
    private String getImageFormat(String filename) {
        if (filename == null) return "unknown";
        int dotIndex = filename.lastIndexOf('.');
        if (dotIndex > 0 && dotIndex < filename.length() - 1) {
            return filename.substring(dotIndex + 1).toLowerCase();
        }
        return "unknown";
    }

    /**
     * Convert image to base64 for potential API calls
     */
    @SuppressWarnings("unused")
    private String imageToBase64(MultipartFile file) throws Exception {
        byte[] imageBytes = file.getBytes();
        return Base64.getEncoder().encodeToString(imageBytes);
    }
    
    /**
     * Convert BufferedImage to base64 string with specified format
     */
    private String imageToBase64String(BufferedImage image, String format) throws Exception {
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        ImageIO.write(image, format, baos);
        byte[] imageBytes = baos.toByteArray();
        return Base64.getEncoder().encodeToString(imageBytes);
    }
    
    /**
     * Extract text from image using Tesseract OCR
     * Made public to allow PDF OCR fallback from DocumentIngestionService
     * IMPORTANT: Synchronized because Tesseract native library is NOT thread-safe
     */
    public String extractTextWithOCR(BufferedImage image) {
        try {
            log.info("Performing OCR text extraction...");
            
            // Convert BufferedImage to ByteArrayInputStream for Tesseract
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(image, "png", baos);
            ByteArrayInputStream bais = new ByteArrayInputStream(baos.toByteArray());
            
            BufferedImage imageForOCR = ImageIO.read(bais);
            
            // Synchronized block - Tesseract native library is NOT thread-safe
            // Multiple concurrent calls cause "Invalid memory access" errors
            String result;
            synchronized (ocrLock) {
                log.debug("Acquired OCR lock, performing OCR...");
                result = tesseract.doOCR(imageForOCR);
            }
            
            if (result != null && !result.trim().isEmpty()) {
                log.info("OCR successfully extracted {} characters of text", result.length());
                return result.trim();
            } else {
                log.info("OCR completed but no text was detected");
                return null;
            }
            
        } catch (TesseractException e) {
            log.warn("Tesseract OCR failed: {}. This may indicate missing tessdata files.", e.getMessage());
            return null;
        } catch (Exception e) {
            log.error("OCR processing error: {}", e.getMessage(), e);
            return null;
        }
    }
    
    /**
     * Extract text from image with preprocessing for better OCR accuracy
     */
    public String extractTextFromImage(MultipartFile file) {
        try {
            log.info("Starting OCR text extraction for: {}", file.getOriginalFilename());
            
            BufferedImage image = ImageIO.read(file.getInputStream());
            if (image == null) {
                log.warn("Could not read image file: {}", file.getOriginalFilename());
                return null;
            }
            
            // Resize if too large for better OCR performance
            if (image.getWidth() > 2000 || image.getHeight() > 2000) {
                image = resizeImage(image, 2000, 2000);
                log.info("Image resized for better OCR performance");
            }
            
            return extractTextWithOCR(image);
            
        } catch (Exception e) {
            log.error("Failed to extract text from image: {}", e.getMessage(), e);
            return null;
        }
    }
    
    /**
     * Analyze a BufferedImage (e.g., PDF page rendered as image) using vision model
     * Returns text description/analysis of the image content
     */
    public String analyzeBufferedImageWithVision(BufferedImage image, String sourceName) {
        try {
            if (visionChatModel == null) {
                log.warn("Vision model not available for image analysis");
                return null;
            }
            
            log.info("Analyzing image with vision model: {}", sourceName);
            
            long startTime = System.currentTimeMillis();
            
            // Resize if too large
            if (image.getWidth() > 1920 || image.getHeight() > 1920) {
                image = resizeImage(image, 1920, 1920);
            }
            
            // Convert image to base64
            String base64Image = imageToBase64String(image, "png");
            
            String prompt = "Analyze this image and extract all visible text and content. " +
                           "Provide a detailed description of what you see, including any text, tables, diagrams, or figures. " +
                           "Focus on extracting meaningful information that can be used for document analysis.";
            
            // Create user message with image and text
            UserMessage userMessage = UserMessage.from(
                TextContent.from(prompt),
                ImageContent.from(base64Image, "image/png")
            );
            
            ChatResponse response = visionChatModel.chat(userMessage);
            
            long elapsedTime = System.currentTimeMillis() - startTime;
            
            if (response != null && response.aiMessage() != null) {
                String analysis = response.aiMessage().text();
                log.info("Vision analysis of {} completed in {} seconds", sourceName, elapsedTime / 1000);
                return analysis;
            }
            
            return null;
        } catch (Exception e) {
            log.warn("Vision analysis failed for {}: {}", sourceName, e.getMessage());
            return null;
        }
    }
    
    /**
     * Extract text from a BufferedImage using OCR
     */
    public String extractTextFromBufferedImage(BufferedImage image) {
        if (image == null) {
            return null;
        }
        
        // Resize if too large for better OCR performance
        if (image.getWidth() > 2000 || image.getHeight() > 2000) {
            image = resizeImage(image, 2000, 2000);
        }
        
        return extractTextWithOCR(image);
    }
    
    /**
     * Check if vision model is available
     */
    public boolean isVisionModelAvailable() {
        return visionChatModel != null;
    }
}