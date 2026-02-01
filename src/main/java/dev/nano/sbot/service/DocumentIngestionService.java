package dev.nano.sbot.service;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.hslf.usermodel.HSLFSlideShow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Service for ingesting documents into the knowledge base.
 * Supports multiple file formats including PDF, Word, Excel, PowerPoint,
 * images, and various text formats. Uses semantic chunking for optimal
 * embedding storage and retrieval.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class DocumentIngestionService {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestionService.class);

    private final EmbeddingStore<TextSegment> embeddingStore;
    private final EmbeddingModel embeddingModel;
    private final DocumentLoaderFactory documentLoaderFactory;
    private final DocumentContentStore documentContentStore;
    private final ImageAnalysisService imageAnalysisService;
    private final TextCleaningService textCleaningService;
    private final SemanticChunkingService semanticChunkingService;
    
    // Desktop App Optimization: Limit background threads to 1 (Sequential Processing)
    // This enforces the "one document at a time" policy backend-side to conserve resources
    private final java.util.concurrent.ExecutorService ingestionExecutor = java.util.concurrent.Executors.newFixedThreadPool(1);

    public DocumentIngestionService(
            EmbeddingStore<TextSegment> embeddingStore,
            EmbeddingModel embeddingModel,
            DocumentLoaderFactory documentLoaderFactory,
            DocumentContentStore documentContentStore,
            ImageAnalysisService imageAnalysisService,
            TextCleaningService textCleaningService,
            SemanticChunkingService semanticChunkingService) {
        this.embeddingStore = embeddingStore;
        this.embeddingModel = embeddingModel;
        this.documentLoaderFactory = documentLoaderFactory;
        this.documentContentStore = documentContentStore;
        this.imageAnalysisService = imageAnalysisService;
        this.textCleaningService = textCleaningService;
        this.semanticChunkingService = semanticChunkingService;
        log.info("DocumentIngestionService initialized with text cleaning and semantic chunking support");
    }

    /**
     * Ingest a document from a file upload
     */
    @Transactional(rollbackFor = Exception.class)
    public String ingestFile(MultipartFile file) throws IOException {

        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file is empty");
        }

        String filename = file.getOriginalFilename();
        if (filename == null || filename.isBlank()) {
            throw new IllegalArgumentException("Filename cannot be empty");
        }

        log.info("Ingesting file: {} ({} KB)", filename, file.getSize() / 1024);

        String extension = getExtension(filename).toLowerCase(Locale.ROOT);
        
        if (documentContentStore.exists(filename)) {
             log.info("Document {} already exists. Updating content (Incremental Update)...", filename);
             // Delete old version (content + embeddings)
             try {
                 documentContentStore.deleteDocumentByFilename(filename);
             } catch (Exception e) {
                 log.warn("Failed to delete old version of document {}: {}. Continuing with new ingestion anyway.", filename, e.getMessage());
                 // Don't propagate the error - the new document will replace the old one anyway
             }
        }

        Document document = parseFile(file, extension, filename);
        
        // Clean the text immediately so both Single-Source and RAG use clean data
        String cleanedText = textCleaningService.cleanText(document.text());
        
        // Handle empty/blank text (e.g., image-based PDFs with no extractable text)
        if (cleanedText == null || cleanedText.isBlank()) {
            log.warn("Document {} has no extractable text content. This may be an image-based PDF.", filename);
            // Provide a placeholder so the document can still be stored and viewed
            cleanedText = "[Document: " + filename + "] This document appears to be image-based with no extractable text. " +
                         "The original file has been stored and can be viewed, but text search/RAG features are not available.";
        }
        
        final Document finalDocument = Document.from(cleanedText, document.metadata());

        // Determine if we should store the original file data (for viewable formats)
        byte[] fileData = null;
        String mimeType = null;
        if (isViewableFormat(extension)) {
            fileData = file.getBytes();
            mimeType = getMimeType(extension, file.getContentType());
            log.info("Storing original file data for viewing: {} ({} bytes, {})", filename, fileData.length, mimeType);
        }

        // Always store in DB for persistence and UI listing (now with optional file data)
        documentContentStore.storeDocument(finalDocument.text(), filename, extension, fileData, mimeType);
        
        // Always generate embeddings for RAG pipeline (Async with Retry)
        log.info("Starting async embedding for document: {} ({} chars)", filename, finalDocument.text().length());
        
        // Use custom executor to prevent starving the UI thread
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            int maxRetries = 3;
            int attempt = 0;
            while (attempt < maxRetries) {
                try {
                    ingestDocument(finalDocument);
                    log.info("Async embedding completed for: {}", filename);
                    return;
                } catch (Exception e) {
                    attempt++;
                    log.warn("Async embedding attempt {}/{} failed for {}: {}", attempt, maxRetries, filename, e.getMessage());
                    if (attempt == maxRetries) {
                         log.error("CRITICAL: Failed to embed document after {} attempts: {}", maxRetries, filename);
                    } else {
                        try { Thread.sleep(1000 * attempt); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
                    }
                }
            }
        }, ingestionExecutor);

        log.info("Successfully ingested document: {} (total: {})", filename, documentContentStore.getIngestedCount());
        return "Successfully ingested '" + filename + "' into knowledge base";
    }
    
    /**
     * Check if the file format is viewable in browser
     */
    private boolean isViewableFormat(String extension) {
        return extension.matches("(?i)pdf|png|jpg|jpeg|gif|bmp|tiff|tif|webp");
    }
    
    /**
     * Get MIME type for a file extension
     */
    private String getMimeType(String extension, String fallbackContentType) {
        switch (extension.toLowerCase()) {
            case "pdf":
                return "application/pdf";
            case "png":
                return "image/png";
            case "jpg":
            case "jpeg":
                return "image/jpeg";
            case "gif":
                return "image/gif";
            case "bmp":
                return "image/bmp";
            case "tiff":
            case "tif":
                return "image/tiff";
            case "webp":
                return "image/webp";
            default:
                return fallbackContentType != null ? fallbackContentType : "application/octet-stream";
        }
    }

    /**
     * Ingest a document from a URL (Confluence / HTML / PDF / etc.)
     */
    @Transactional(rollbackFor = Exception.class)
    public String ingestFromUrl(String url, String accessToken,String username) throws Exception {

        log.info("Ingesting document from URL: {}", url);
        
        if (documentContentStore.exists(url)) {
             log.info("URL {} already exists. Updating content (Incremental Update)...", url);
             // Delete old version (content + embeddings)
             documentContentStore.deleteDocumentByFilename(url);
        }

        String content = documentLoaderFactory.loadDocument(url, accessToken,username);

        Map<String, String> metadata = new HashMap<>();
        metadata.put("source", url);
        metadata.put("sourceType", "url");

        final Document document = Document.from(content, Metadata.from(metadata));
        
        // Always store in DB
        documentContentStore.storeDocument(content, url, "url");
        
        // Always generate embeddings for RAG pipeline (Async with Retry)
        log.info("Starting async embedding for URL: {}", url);
        
        // Use custom executor to prevent starving the UI thread
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            int maxRetries = 3;
            int attempt = 0;
            while (attempt < maxRetries) {
                try {
                    ingestDocument(document);
                    log.info("Async embedding completed for URL: {}", url);
                    return;
                } catch (Exception e) {
                    attempt++;
                    log.warn("Async embedding attempt {}/{} failed for URL {}: {}", attempt, maxRetries, url, e.getMessage());
                    if (attempt == maxRetries) {
                         log.error("CRITICAL: Failed to embed URL after {} attempts: {}", maxRetries, url);
                    } else {
                        try { Thread.sleep(1000 * attempt); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
                    }
                }
            }
        }, ingestionExecutor);

        log.info("Successfully ingested document from URL (total: {})", documentContentStore.getIngestedCount());
        return "Successfully ingested document from URL";
    }

    /**
     * Ingest plain text content directly (e.g., from transcriptions)
     */
    @Transactional(rollbackFor = Exception.class)
    public String ingestFromText(String textContent, String filename) {
        if (textContent == null || textContent.isBlank()) {
            throw new IllegalArgumentException("Text content cannot be empty");
        }

        log.info("Ingesting text content as: {} ({} chars)", filename, textContent.length());

        if (documentContentStore.exists(filename)) {
            log.info("Document {} already exists. Updating content...", filename);
            try {
                documentContentStore.deleteDocumentByFilename(filename);
            } catch (Exception e) {
                log.warn("Failed to delete old document {}: {}", filename, e.getMessage());
            }
        }

        // Clean the text
        String cleanedText = textCleaningService.cleanText(textContent);

        Map<String, String> metadata = new HashMap<>();
        metadata.put("source", filename);
        metadata.put("sourceType", "text");
        metadata.put("contentType", "text/plain");

        final Document document = Document.from(cleanedText, Metadata.from(metadata));

        // Store in DB
        documentContentStore.storeDocument(cleanedText, filename, "txt");

        // Generate embeddings asynchronously
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            int maxRetries = 3;
            int attempt = 0;
            while (attempt < maxRetries) {
                try {
                    ingestDocument(document);
                    log.info("Async embedding completed for text: {}", filename);
                    return;
                } catch (Exception e) {
                    attempt++;
                    log.warn("Async embedding attempt {}/{} failed for text {}: {}", attempt, maxRetries, filename, e.getMessage());
                    if (attempt == maxRetries) {
                        log.error("CRITICAL: Failed to embed text after {} attempts: {}", maxRetries, filename);
                    } else {
                        try { Thread.sleep(1000 * attempt); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
                    }
                }
            }
        }, ingestionExecutor);

        log.info("Successfully ingested text content: {}", filename);
        return "Successfully ingested text content: " + filename;
    }

    /**
     * Parse uploaded file using appropriate method based on file type
     */
    private Document parseFile(MultipartFile file, String ext, String filename) throws IOException {

        String textContent;
        
        // For PDF, we need special handling to try OCR if text extraction fails
        if (ext.equals("pdf")) {
            textContent = parsePdfWithOcrFallback(file);
        } else {
            try (InputStream inputStream = file.getInputStream()) {
                switch (ext) {
                    case "doc":
                        textContent = parseDoc(inputStream);
                        break;
                    
                    case "docx":
                        textContent = parseDocx(inputStream);
                        break;

                    case "xls":
                    case "xlsx":
                        textContent = parseExcel(inputStream);
                        break;

                    case "ppt":
                        textContent = parsePpt(inputStream);
                        break;
                    
                    case "pptx":
                        textContent = parsePptx(inputStream);
                        break;

                    case "png":
                    case "jpg":
                    case "jpeg":
                    case "gif":
                    case "bmp":
                    case "tiff":
                    case "tif":
                        textContent = parseImage(file);
                        break;

                    case "txt":
                    case "log":
                    case "csv":
                    case "sql":
                    case "md":
                    case "json":
                    case "xml":
                    case "html":
                    case "htm":
                    case "yaml":
                    case "yml":
                    case "properties":
                    case "conf":
                    case "config":
                    case "ini":
                    case "js":
                    case "ts":
                    case "java":
                    case "py":
                    case "cpp":
                    case "c":
                    case "h":
                    case "cs":
                    case "go":
                    case "rs":
                    case "rb":
                    case "php":
                    case "sh":
                    case "bat":
                    case "ps1":
                    case "rtf":
                    default:
                        textContent = new String(file.getBytes(), StandardCharsets.UTF_8);
                        break;
                }
            }
        }

        Map<String, String> metadata = new HashMap<>();
        metadata.put("filename", filename);
        metadata.put("fileType", ext);
        metadata.put("sourceType", "upload");

        return Document.from(textContent, Metadata.from(metadata));
    }
    
    /**
     * Parse PDF with Vision AI and OCR fallback for image-based PDFs
     */
    private String parsePdfWithOcrFallback(MultipartFile file) throws IOException {
        byte[] pdfBytes = file.getBytes();
        String filename = file.getOriginalFilename();
        
        // First, try standard text extraction
        try (PDDocument document = PDDocument.load(new ByteArrayInputStream(pdfBytes))) {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(document);
            
            // Check if we got meaningful text (more than 50 chars after trimming)
            String trimmedText = text != null ? text.trim() : "";
            if (trimmedText.length() > 50) {
                log.info("PDF text extraction successful: {} characters", trimmedText.length());
                return text;
            }
            
            // Not enough text - this is likely an image-based PDF
            log.info("PDF has minimal text ({} chars), attempting Vision AI analysis on {} pages...", 
                    trimmedText.length(), document.getNumberOfPages());
            
            StringBuilder extractedContent = new StringBuilder();
            PDFRenderer renderer = new PDFRenderer(document);
            
            // Limit to first 5 pages to avoid long processing time
            int maxPages = Math.min(document.getNumberOfPages(), 5);
            
            for (int page = 0; page < maxPages; page++) {
                try {
                    // Render page to image at 150 DPI (balance between quality and speed)
                    BufferedImage image = renderer.renderImageWithDPI(page, 150, ImageType.RGB);
                    String pageContent = null;
                    
                    // Try Vision AI first (better for complex documents with images/diagrams)
                    if (imageAnalysisService.isVisionModelAvailable()) {
                        log.info("Using Vision AI to analyze page {} of {}", page + 1, filename);
                        pageContent = imageAnalysisService.analyzeBufferedImageWithVision(image, 
                                filename + " (page " + (page + 1) + ")");
                    }
                    
                    // Fallback to OCR if Vision AI didn't work or isn't available
                    if (pageContent == null || pageContent.isBlank()) {
                        log.info("Using OCR to extract text from page {} of {}", page + 1, filename);
                        pageContent = imageAnalysisService.extractTextFromBufferedImage(image);
                    }
                    
                    if (pageContent != null && !pageContent.isBlank()) {
                        extractedContent.append("--- Page ").append(page + 1).append(" ---\n");
                        extractedContent.append(pageContent).append("\n\n");
                    }
                } catch (Exception e) {
                    log.warn("Failed to process page {}: {}", page + 1, e.getMessage());
                }
            }
            
            if (document.getNumberOfPages() > maxPages) {
                extractedContent.append("\n[Note: Analysis performed on first ").append(maxPages)
                       .append(" pages only. Total pages: ").append(document.getNumberOfPages()).append("]\n");
            }
            
            String result = extractedContent.toString().trim();
            if (!result.isEmpty()) {
                log.info("PDF Vision/OCR extraction successful: {} characters from {} pages", result.length(), maxPages);
                return result;
            }
            
            // Return whatever text we have, even if minimal
            log.warn("PDF Vision/OCR yielded no additional text for: {}", filename);
            return text;
        }
    }

    /**
     * Parse PDF using Apache PDFBox
     */
    private String parsePdf(InputStream inputStream) throws IOException {
        try (PDDocument document = PDDocument.load(inputStream)) {
            PDFTextStripper stripper = new PDFTextStripper();
            return stripper.getText(document);
        }
    }

    /**
     * Parse Word DOC files using Apache POI
     */
    private String parseDoc(InputStream inputStream) throws IOException {
        try (HWPFDocument document = new HWPFDocument(inputStream);
             WordExtractor extractor = new WordExtractor(document)) {
            return extractor.getText();
        } catch (Exception e) {
            log.error("Failed to parse DOC file: {}", e.getMessage());
            throw new IOException("Failed to parse DOC file", e);
        }
    }

    /**
     * Parse Word DOCX files using Apache POI
     */
    private String parseDocx(InputStream inputStream) throws IOException {
        try (XWPFDocument document = new XWPFDocument(inputStream);
             XWPFWordExtractor extractor = new XWPFWordExtractor(document)) {
            return extractor.getText();
        } catch (Exception e) {
            log.error("Failed to parse DOCX file: {}", e.getMessage());
            throw new IOException("Failed to parse DOCX file", e);
        }
    }

    /**
     * Parse Excel files using Apache POI with improved table structure preservation
     */
    private String parseExcel(InputStream inputStream) throws IOException {
        try (Workbook workbook = WorkbookFactory.create(inputStream)) {
            StringBuilder content = new StringBuilder();
            
            for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
                Sheet sheet = workbook.getSheetAt(i);
                content.append("=== Sheet: ").append(sheet.getSheetName()).append(" ===\n\n");
                
                // Get header row if exists
                Row headerRow = sheet.getRow(0);
                String[] headers = null;
                if (headerRow != null) {
                    headers = new String[headerRow.getLastCellNum()];
                    for (int j = 0; j < headerRow.getLastCellNum(); j++) {
                        Cell cell = headerRow.getCell(j);
                        headers[j] = getCellValue(cell);
                    }
                }
                
                // Process each row with better formatting
                for (Row row : sheet) {
                    if (row.getRowNum() == 0 && headers != null) {
                        // Format header row
                        content.append("| ");
                        for (String header : headers) {
                            content.append(header).append(" | ");
                        }
                        content.append("\n");
                        continue;
                    }
                    
                    // Format data rows with column context
                    StringBuilder rowContent = new StringBuilder();
                    boolean hasContent = false;
                    
                    for (int j = 0; j < row.getLastCellNum(); j++) {
                        Cell cell = row.getCell(j);
                        String value = getCellValue(cell);
                        if (!value.trim().isEmpty()) {
                            hasContent = true;
                            // Add column header context if available
                            if (headers != null && j < headers.length && !headers[j].isEmpty()) {
                                rowContent.append(headers[j]).append(": ").append(value).append(" | ");
                            } else {
                                rowContent.append(value).append(" | ");
                            }
                        }
                    }
                    
                    if (hasContent) {
                        content.append(rowContent).append("\n");
                    }
                }
                content.append("\n");
            }
            
            return content.toString();
        }
    }

    /**
     * Parse PowerPoint PPT files using Apache POI
     */
    private String parsePpt(InputStream inputStream) throws IOException {
        try (HSLFSlideShow ppt = new HSLFSlideShow(inputStream)) {
            StringBuilder text = new StringBuilder();
            ppt.getSlides().forEach(slide -> {
                slide.getShapes().forEach(shape -> {
                    if (shape instanceof org.apache.poi.hslf.usermodel.HSLFTextShape) {
                        org.apache.poi.hslf.usermodel.HSLFTextShape textShape = (org.apache.poi.hslf.usermodel.HSLFTextShape) shape;
                        text.append(textShape.getText()).append("\n");
                    }
                });
            });
            return text.toString();
        } catch (Exception e) {
            log.error("Failed to parse PPT file: {}", e.getMessage());
            throw new IOException("Failed to parse PPT file", e);
        }
    }

    /**
     * Parse PowerPoint PPTX files using Apache POI
     */
    private String parsePptx(InputStream inputStream) throws IOException {
        try (XMLSlideShow pptx = new XMLSlideShow(inputStream)) {
            StringBuilder text = new StringBuilder();
            pptx.getSlides().forEach(slide -> {
                slide.getShapes().forEach(shape -> {
                    if (shape instanceof org.apache.poi.xslf.usermodel.XSLFTextShape) {
                        org.apache.poi.xslf.usermodel.XSLFTextShape textShape = (org.apache.poi.xslf.usermodel.XSLFTextShape) shape;
                        String shapeText = textShape.getText();
                        if (shapeText != null && !shapeText.isEmpty()) {
                            text.append(shapeText).append("\n");
                        }
                    }
                });
            });
            return text.toString();
        } catch (Exception e) {
            log.error("Failed to parse PPTX file: {}", e.getMessage());
            throw new IOException("Failed to parse PPTX file", e);
        }
    }

    /**
     * Parse image files using OCR (Tesseract)
     */
    private String parseImage(MultipartFile file) throws IOException {
        log.info("Processing image: {} with OCR text extraction", file.getOriginalFilename());
        
        try {
            // Use OCR to extract text from image
            String ocrText = imageAnalysisService.extractTextFromImage(file);
            
            if (ocrText != null && !ocrText.trim().isEmpty()) {
                log.info("OCR successfully extracted {} characters of text from {}", 
                        ocrText.length(), file.getOriginalFilename());
                
                // Create comprehensive content for embedding
                StringBuilder content = new StringBuilder();
                content.append("Image file: ").append(file.getOriginalFilename()).append("\n");
                content.append("OCR extracted text:\n").append(ocrText);
                
                return content.toString();
            } else {
                // Fallback to basic image metadata if no text found
                BufferedImage image = ImageIO.read(file.getInputStream());
                if (image != null) {
                    String metadata = String.format("Image file: %s (dimensions: %dx%d pixels)\nNote: No readable text detected via OCR", 
                        file.getOriginalFilename(), 
                        image.getWidth(), 
                        image.getHeight());
                    
                    log.info("No text extracted from image {}, using metadata only", file.getOriginalFilename());
                    return metadata;
                } else {
                    return "Image file - Could not load or process image: " + file.getOriginalFilename();
                }
            }
            
        } catch (Exception e) {
            log.warn("Image processing failed for: {}. Error: {}", file.getOriginalFilename(), e.getMessage());
            return "Image file - OCR processing failed: " + e.getMessage() + " (File: " + file.getOriginalFilename() + ")";
        }
    }

    /**
     * Get cell value as string
     */
    private String getCellValue(Cell cell) {
        if (cell == null) {
            return "";
        }
        
        switch (cell.getCellType()) {
            case STRING:
                return cell.getStringCellValue();
            case NUMERIC:
                return String.valueOf(cell.getNumericCellValue());
            case BOOLEAN:
                return String.valueOf(cell.getBooleanCellValue());
            case FORMULA:
                try {
                    return cell.getStringCellValue();
                } catch (Exception e) {
                    return String.valueOf(cell.getNumericCellValue());
                }
            default:
                return "";
        }
    }

    /**
     * Ingest document into embedding store using semantic chunking
     */
    @Transactional(rollbackFor = Exception.class)
    public void ingestDocument(Document document) {
        log.info("Ingesting document with semantic chunking. Size: {} chars", document.text().length());
        
        // Text is already cleaned in ingestFile/ingestFromUrl, but we'll ensure it's clean
        // (cleanText is idempotent so it's safe to call again if needed, but we can skip to save cycles)
        
        // Step 1: Use semantic chunking
        List<TextSegment> segments = semanticChunkingService.split(document);
        log.info("Document split into {} semantic chunks", segments.size());
        
        // Step 2: Embed and store each segment
        for (TextSegment segment : segments) {
            var embedding = embeddingModel.embed(segment.text());
            embeddingStore.add(embedding.content(), segment);
        }
        
        log.info("Document ingestion complete. {} chunks embedded.", segments.size());
    }

    /**
     * Extract file extension
     */
    private String getExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(dot + 1) : "";
    }
}