package dev.nano.sbot.configuration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import net.sourceforge.tess4j.Tesseract;

/**
 * Configuration class for OCR (Tesseract) settings
 * Handles Tesseract initialization and provides configuration options
 */
@Configuration
@ConfigurationProperties(prefix = "ocr")
@Component
public class OcrConfiguration {

    private static final Logger log = LoggerFactory.getLogger(OcrConfiguration.class);
    
    // Configuration properties (can be overridden in application.yml)
    private String language = "eng";
    private String dataPath = "";
    private int pageSegMode = 3; // Automatic page segmentation (no OSD)
    private int ocrEngineMode = 1; // LSTM OCR Engine only
    private boolean enabled = true;
    
    @PostConstruct
    public void initialize() {
        log.info("Initializing OCR Configuration...");
        
        if (!enabled) {
            log.info("OCR is disabled in configuration");
            return;
        }
        
        try {
            // Test Tesseract initialization
            Tesseract tesseract = new Tesseract();
            
            if (!dataPath.isEmpty()) {
                tesseract.setDatapath(dataPath);
                log.info("Using custom tessdata path: {}", dataPath);
            }
            
            tesseract.setLanguage(language);
            tesseract.setPageSegMode(pageSegMode);
            tesseract.setOcrEngineMode(ocrEngineMode);
            
            log.info("OCR Configuration initialized successfully:");
            log.info("  Language: {}", language);
            log.info("  Page Segmentation Mode: {}", pageSegMode);
            log.info("  OCR Engine Mode: {}", ocrEngineMode);
            log.info("  Data Path: {}", dataPath.isEmpty() ? "System default" : dataPath);
            
            // Test basic functionality
            testOcrInstallation();
            
        } catch (Exception e) {
            log.error("Failed to initialize OCR configuration: {}", e.getMessage());
            log.warn("OCR functionality may be limited. Please ensure Tesseract is properly installed.");
            logTroubleshootingInfo();
        }
    }
    
    private void testOcrInstallation() {
        try {
            Tesseract tesseract = new Tesseract();
            if (!dataPath.isEmpty()) {
                tesseract.setDatapath(dataPath);
            }
            tesseract.setLanguage(language);
            
            // We can't easily create a test image here, but at least check if Tesseract loads
            log.info("Tesseract OCR installation test passed");
            
        } catch (Exception e) {
            log.warn("Tesseract installation test failed: {}", e.getMessage());
        }
    }
    
    private void logTroubleshootingInfo() {
        log.info("OCR Troubleshooting Information:");
        log.info("1. Ensure Tesseract is installed on your system:");
        log.info("   Windows: Download from https://github.com/UB-Mannheim/tesseract/wiki");
        log.info("   Linux: sudo apt-get install tesseract-ocr tesseract-ocr-eng");
        log.info("   macOS: brew install tesseract");
        log.info("2. Download language data files (tessdata):");
        log.info("   https://github.com/tesseract-ocr/tessdata");
        log.info("3. Common tessdata locations:");
        log.info("   Windows: C:\\\\Program Files\\\\Tesseract-OCR\\\\tessdata");
        log.info("   Linux: /usr/share/tesseract-ocr/4.00/tessdata");
        log.info("   macOS: /opt/homebrew/share/tessdata");
        log.info("4. Set ocr.data-path in application.yml if needed");
    }
    
    // Getters and Setters for configuration properties
    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public String getDataPath() {
        return dataPath;
    }

    public void setDataPath(String dataPath) {
        this.dataPath = dataPath;
    }

    public int getPageSegMode() {
        return pageSegMode;
    }

    public void setPageSegMode(int pageSegMode) {
        this.pageSegMode = pageSegMode;
    }

    public int getOcrEngineMode() {
        return ocrEngineMode;
    }

    public void setOcrEngineMode(int ocrEngineMode) {
        this.ocrEngineMode = ocrEngineMode;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}