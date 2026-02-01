package dev.nano.sbot.service;

import java.net.URL;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Factory for detecting document source types and routing to appropriate loaders.
 * Supports Confluence URLs, HTTP/HTTPS URLs, and local file paths.
 * 
 * @author vvarakavi
 * @since 1.0
 */
public class DocumentLoaderFactory {

    private static final Logger log = LoggerFactory.getLogger(DocumentLoaderFactory.class);

    private final ConfluenceDocumentLoader confluenceLoader;
    private final HttpDocumentLoader httpLoader;

    public DocumentLoaderFactory(ConfluenceDocumentLoader confluenceLoader, HttpDocumentLoader httpLoader) {
        this.confluenceLoader = confluenceLoader;
        this.httpLoader = httpLoader;
    }

    /**
     * Detect document source and return extracted content
     * @param source URL, Confluence URL, or file path
     * @param accessToken Optional access token (for Confluence)
     * @return Extracted text content from document
     */
    public String loadDocument(String source, String accessToken,String username) throws Exception {
        log.info("========== DOCUMENT LOADER FACTORY ==========");
        
        if (source == null || source.isBlank()) {
            log.error("Document source is null or empty");
            throw new IllegalArgumentException("Document source cannot be empty");
        }

        source = source.trim();
        log.info("Processing document source: {}", source.length() > 100 ? source.substring(0, 100) + "..." : source);

        // Detect Confluence URL
        if (isConfluenceUrl(source)) {
            log.info("[SUCCESS] Detected CONFLUENCE URL");
            log.info("  - Routing to ConfluenceDocumentLoader");
            log.info("  - Authentication: {}", accessToken != null ? "Token provided" : "No token (will use config)");
            
            try {
                dev.langchain4j.data.document.Document doc = confluenceLoader.loadPageByUrl(source, accessToken,username);
                log.info("[SUCCESS] Confluence page loaded successfully. Content size: {} chars", doc.text().length());
                log.info("============================================");
                return doc.text();
            } catch (Exception e) {
                log.error("[ERROR] Failed to load Confluence page: {}", e.getMessage());
                log.info("============================================");
                throw e;
            }
        }

        // Detect HTTP/HTTPS URL
        if (isHttpUrl(source)) {
            log.info("[SUCCESS] Detected HTTP/HTTPS URL (public document)");
            log.info("  - Routing to HttpDocumentLoader");
            
            try {
                String content = httpLoader.fetchDocumentContent(source);
                log.info("[SUCCESS] HTTP document loaded successfully. Content size: {} chars", content.length());
                log.info("============================================");
                return content;
            } catch (Exception e) {
                log.error("[ERROR] Failed to load HTTP document: {}", e.getMessage());
                log.info("============================================");
                throw e;
            }
        }

        // Fallback: treat as local file path (future enhancement)
        log.error("[ERROR] Unsupported document source type");
        log.info("============================================");
        throw new IllegalArgumentException("Unsupported document source. Provide Confluence URL, HTTP URL, or file path.");
    }

    private boolean isConfluenceUrl(String source) {
        try {
            URL url = new URL(source);
            String host = url.getHost().toLowerCase();
            // Common Confluence domain patterns
            return host.contains("confluence") || 
                   host.contains("atlassian") || 
                   source.toLowerCase().contains("/wiki/") ||
                   source.toLowerCase().contains("/pages/");
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isHttpUrl(String source) {
        try {
            URL url = new URL(source);
            String protocol = url.getProtocol().toLowerCase();
            return protocol.equals("http") || protocol.equals("https");
        } catch (Exception e) {
            return false;
        }
    }
}
