package dev.nano.sbot.service;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Service for fetching and extracting text content from HTTP/HTTPS URLs.
 * Supports HTML pages, PDF documents, and plain text content.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class HttpDocumentLoader {

    private static final Logger log = LoggerFactory.getLogger(HttpDocumentLoader.class);
    private static final int CONNECT_TIMEOUT_MS = 10000; // 10 seconds
    private static final int READ_TIMEOUT_MS = 30000;    // 30 seconds
    private static final int MAX_CONTENT_SIZE = 5242880; // 5 MB

    /**
     * Fetch and extract text from an HTTP/HTTPS URL
     * @param urlString URL to fetch
     * @return Extracted text content
     */
    public String fetchDocumentContent(String urlString) throws Exception {
        log.info("========== HTTP DOCUMENT LOADER ==========");
        log.info("Fetching document from URL: {}", urlString);
        
        try {
            URL url = new URL(urlString);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            
            // Set reasonable timeouts and headers
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            
            log.info("Connecting to remote server...");
            int responseCode = connection.getResponseCode();
            
            if (responseCode != HttpURLConnection.HTTP_OK) {
                log.error("[ERROR] HTTP error: {} - {}", responseCode, connection.getResponseMessage());
                log.info("==========================================");
                throw new Exception("HTTP " + responseCode + ": " + connection.getResponseMessage());
            }
            
            log.info("[SUCCESS] Connected successfully (HTTP {})", responseCode);

            String contentType = connection.getHeaderField("Content-Type");
            long contentLength = connection.getContentLengthLong();
            
            log.info("  - Content-Type: {}", contentType != null ? contentType : "Unknown");
            log.info("  - Content-Length: {} bytes ({})", 
                contentLength > 0 ? contentLength : "Unknown",
                contentLength > 0 ? String.format("%.2f MB", contentLength / 1024.0 / 1024.0) : "Unknown");

            if (contentLength > MAX_CONTENT_SIZE) {
                log.error("[ERROR] Document too large: {} MB (max 5 MB)", contentLength / 1024 / 1024);
                log.info("==========================================");
                throw new Exception("Document too large: " + (contentLength / 1024 / 1024) + " MB (max 5 MB)");
            }

            log.info("Extracting content...");
            try (InputStream input = connection.getInputStream()) {
                String content = extractContent(input, contentType, urlString);
                log.info("[SUCCESS] Content extracted successfully. Size: {} chars", content.length());
                log.info("==========================================");
                return content;
            }
        } catch (Exception e) {
            log.error("[ERROR] Failed to fetch document: {}", e.getMessage());
            log.info("==========================================");
            throw new Exception("Unable to fetch document: " + e.getMessage(), e);
        }
    }

    private String extractContent(InputStream input, String contentType, String sourceUrl) throws Exception {
        if (contentType == null) {
            contentType = "text/html";
            log.debug("No Content-Type header, assuming: text/html");
        }

        contentType = contentType.toLowerCase();

        // Handle PDF
        if (contentType.contains("application/pdf")) {
            log.info("  - Detected PDF document - using PDFBox extractor");
            return extractPdfContent(input);
        }

        // Handle HTML and other text-based content
        if (contentType.contains("text/html") || contentType.contains("text/plain") || 
            contentType.contains("application/json") || contentType.contains("application/xml")) {
            log.info("  - Detected {} - extracting text content", 
                contentType.contains("text/html") ? "HTML page" :
                contentType.contains("text/plain") ? "plain text" :
                contentType.contains("application/json") ? "JSON" : "XML");
            return extractHtmlOrTextContent(input, contentType);
        }

        // Default: try HTML parsing
        return extractHtmlOrTextContent(input, contentType);
    }

    private String extractPdfContent(InputStream input) throws Exception {
        try (PDDocument document = PDDocument.load(input)) {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(document);
            
            if (text == null || text.trim().isEmpty()) {
                throw new Exception("PDF appears to be empty or unreadable");
            }
            
            return text;
        }
    }

    private String extractHtmlOrTextContent(InputStream input, String contentType) throws Exception {
        String content = new String(input.readAllBytes(), StandardCharsets.UTF_8);

        if (content == null || content.trim().isEmpty()) {
            throw new Exception("Document is empty");
        }

        // If HTML, parse and extract text
        if (contentType.contains("text/html")) {
            try {
                Document doc = Jsoup.parse(content);
                // Remove script and style elements
                doc.select("script").remove();
                doc.select("style").remove();
                // Get clean text
                String text = doc.body().text();
                
                if (text == null || text.trim().isEmpty()) {
                    // Fallback: return raw content if no body text
                    return content;
                }
                
                return text;
            } catch (Exception e) {
                log.warn("Failed to parse HTML with Jsoup, returning raw content: {}", e.getMessage());
                return content;
            }
        }

        // For plain text, JSON, XML, return as-is
        return content;
    }
}
