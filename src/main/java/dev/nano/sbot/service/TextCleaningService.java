package dev.nano.sbot.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text cleaning and normalization service for RAG pipeline.
 * Implements essential cleaning steps to improve embedding quality and retrieval accuracy.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class TextCleaningService {

    private static final Logger log = LoggerFactory.getLogger(TextCleaningService.class);

    // Patterns for noise detection
    private static final Pattern EXCESSIVE_WHITESPACE = Pattern.compile("[ \\t]{3,}");
    private static final Pattern EXCESSIVE_NEWLINES = Pattern.compile("\\n{3,}");
    private static final Pattern PAGE_NUMBER = Pattern.compile("(?m)^\\s*(Page|Pg\\.?|P\\.?)\\s*\\d+\\s*(of\\s*\\d+)?\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEADER_FOOTER = Pattern.compile("(?m)^\\s*(CONFIDENTIAL|DRAFT|©|Copyright|All Rights Reserved|www\\.|http).*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern WATERMARK = Pattern.compile("(?i)(DRAFT|CONFIDENTIAL|DO NOT COPY|SAMPLE|WATERMARK)");
    private static final Pattern TOC_PATTERN = Pattern.compile("(?m)^.*\\.{5,}\\s*\\d+\\s*$");
    private static final Pattern NAVIGATION = Pattern.compile("(?i)(previous|next|back to top|table of contents|index|skip to|jump to)");
    private static final Pattern SPECIAL_CHARS = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]");
    
    // Common boilerplate phrases to filter
    private static final Set<String> BOILERPLATE_PHRASES = new HashSet<>(Arrays.asList(
        "click here",
        "read more",
        "learn more",
        "see also",
        "related articles",
        "share this",
        "print this page",
        "email this",
        "subscribe to",
        "follow us",
        "contact us",
        "privacy policy",
        "terms of service",
        "cookie policy",
        "all rights reserved"
    ));

    /**
     * Main cleaning method - applies all cleaning steps
     */
    public String cleanText(String text, CleaningOptions options) {
        if (text == null || text.isEmpty()) {
            return "";
        }

        log.debug("Starting text cleaning. Original length: {} chars", text.length());

        String cleaned = text;

        // Step 1: Fix encoding issues
        cleaned = fixEncoding(cleaned);

        // Step 2: Remove special/control characters
        cleaned = removeSpecialCharacters(cleaned);

        // Step 3: Normalize whitespace
        cleaned = normalizeWhitespace(cleaned);

        // Step 4: Remove noise (headers, footers, page numbers)
        if (options.removeNoise) {
            cleaned = removeNoise(cleaned);
        }

        // Step 5: Remove boilerplate content
        if (options.removeBoilerplate) {
            cleaned = removeBoilerplate(cleaned);
        }

        // Step 6: Normalize case (optional)
        if (options.toLowerCase) {
            cleaned = cleaned.toLowerCase();
        }

        // Step 7: Final cleanup
        cleaned = finalCleanup(cleaned);

        log.debug("Text cleaning complete. Final length: {} chars (reduced by {}%)", 
                  cleaned.length(), 
                  text.length() > 0 ? (100 - (cleaned.length() * 100 / text.length())) : 0);

        return cleaned;
    }

    /**
     * Clean text with default options
     */
    public String cleanText(String text) {
        return cleanText(text, CleaningOptions.defaultOptions());
    }

    /**
     * Fix encoding issues - ensure UTF-8 consistency
     */
    private String fixEncoding(String text) {
        // Replace common encoding issues
        return text
            .replace("â€™", "'")    // Smart quote
            .replace("â€œ", "\"")   // Opening smart quote
            .replace("â€\u009D", "\"") // Closing smart quote
            .replace("â€“", "-")    // En dash
            .replace("â€”", "-")    // Em dash
            .replace("â€¦", "...")  // Ellipsis
            .replace("\uFEFF", "")  // BOM
            .replace("\u00A0", " ") // Non-breaking space
            .replace("Â", "")       // Encoding artifact
            .replaceAll("[\\x{FFFD}]", ""); // Replacement character
    }

    /**
     * Remove control characters and special characters
     */
    private String removeSpecialCharacters(String text) {
        return SPECIAL_CHARS.matcher(text).replaceAll("");
    }

    /**
     * Normalize whitespace - remove excessive spaces, tabs, newlines
     */
    private String normalizeWhitespace(String text) {
        // Replace tabs with spaces
        String result = text.replace("\t", " ");
        
        // Replace multiple spaces with single space
        result = EXCESSIVE_WHITESPACE.matcher(result).replaceAll(" ");
        
        // Replace multiple newlines with double newline (preserve paragraph breaks)
        result = EXCESSIVE_NEWLINES.matcher(result).replaceAll("\n\n");
        
        // Trim lines
        String[] lines = result.split("\n");
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                sb.append(trimmed).append("\n");
            } else if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
                sb.append("\n");
            }
        }
        
        return sb.toString().trim();
    }

    /**
     * Remove noise - page numbers, headers, footers, watermarks
     */
    private String removeNoise(String text) {
        String result = text;
        
        // Remove page numbers
        result = PAGE_NUMBER.matcher(result).replaceAll("");
        
        // Remove common header/footer patterns
        result = HEADER_FOOTER.matcher(result).replaceAll("");
        
        // Remove watermark text (but not the whole line if it contains other content)
        // Only remove if the line is primarily watermark
        String[] lines = result.split("\n");
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                // Check if line is primarily a watermark
                Matcher wm = WATERMARK.matcher(trimmed);
                if (wm.find() && trimmed.length() < 30) {
                    // Skip short lines that are just watermarks
                    continue;
                }
                sb.append(trimmed).append("\n");
            }
        }
        
        // Remove TOC entries (lines ending with dots and page numbers)
        result = TOC_PATTERN.matcher(sb.toString()).replaceAll("");
        
        return result;
    }

    /**
     * Remove boilerplate content - navigation, disclaimers, etc.
     */
    private String removeBoilerplate(String text) {
        String[] lines = text.split("\n");
        StringBuilder sb = new StringBuilder();
        
        for (String line : lines) {
            String lower = line.toLowerCase().trim();
            
            // Skip lines that are primarily navigation
            if (NAVIGATION.matcher(lower).find() && lower.length() < 50) {
                continue;
            }
            
            // Skip lines that contain only boilerplate phrases
            boolean isBoilerplate = false;
            for (String phrase : BOILERPLATE_PHRASES) {
                if (lower.equals(phrase) || (lower.contains(phrase) && lower.length() < phrase.length() + 20)) {
                    isBoilerplate = true;
                    break;
                }
            }
            
            if (!isBoilerplate) {
                sb.append(line).append("\n");
            }
        }
        
        return sb.toString();
    }

    /**
     * Final cleanup - remove any remaining artifacts
     */
    private String finalCleanup(String text) {
        return text
            .replaceAll("\\n{3,}", "\n\n")  // Max 2 consecutive newlines
            .replaceAll(" +", " ")           // Single spaces
            .trim();
    }

    /**
     * Clean and structure table data
     */
    public String cleanTableData(String tableText) {
        if (tableText == null || tableText.isEmpty()) {
            return "";
        }

        // Convert tab-separated to more readable format
        String[] rows = tableText.split("\n");
        StringBuilder sb = new StringBuilder();
        
        for (String row : rows) {
            if (row.trim().isEmpty()) {
                continue;
            }
            
            String[] cells = row.split("\t");
            StringBuilder rowBuilder = new StringBuilder();
            
            for (int i = 0; i < cells.length; i++) {
                String cell = cells[i].trim();
                if (!cell.isEmpty()) {
                    if (rowBuilder.length() > 0) {
                        rowBuilder.append(" | ");
                    }
                    rowBuilder.append(cell);
                }
            }
            
            if (rowBuilder.length() > 0) {
                sb.append(rowBuilder).append("\n");
            }
        }
        
        return sb.toString();
    }

    /**
     * Preserve code block formatting
     */
    public String preserveCodeBlocks(String text) {
        // Identify and protect code blocks
        Pattern codeBlockPattern = Pattern.compile("```[\\s\\S]*?```|`[^`]+`");
        Matcher matcher = codeBlockPattern.matcher(text);
        
        // For now, just return as-is (code blocks should not be aggressively cleaned)
        return text;
    }

    /**
     * Smartly truncates text to fit within a character limit while preserving context.
     * Strategy:
     * - If Question provided: Uses Keyword-Aware Chunking (finds relevant middle parts).
     * - If No Question: Uses Head (60%) + Tail (40%) to keep Intro and Conclusion.
     */
    public String smartTruncate(String text, String question, int maxLength) {
        if (text == null) return "";
        if (text.length() <= maxLength) return text;

        // 1. SUMMARY MODE (No Question)
        if (question == null || question.isBlank()) {
             // Keep Head (60%) + Tail (40%) to capture Intro and Conclusion
             int head = (int)(maxLength * 0.6);
             int tail = maxLength - head;
             return text.substring(0, head) 
                  + "\n\n... [Middle content truncated for summary optimization] ...\n\n" 
                  + text.substring(text.length() - tail);
        }

        // 2. Q&A MODE (Keyword-Aware Context Selection)
        try {
            java.util.Set<String> keywords = java.util.Arrays.stream(question.toLowerCase().split("\\W+"))
                    .filter(w -> w.length() > 3) // Ignore short words
                    .collect(java.util.stream.Collectors.toSet());
            
            // If no specific keywords found, fallback to standard truncation
            if (keywords.isEmpty()) return text.substring(0, maxLength);

            // Split text into chunks (Paragraphs)
            String[] chunks = text.split("\n\\s*\n"); 
            if (chunks.length < 3) chunks = text.split("(?<=\\.)"); // Fallback to sentences

            // Score chunks
            java.util.List<ContextChunk> scoredChunks = new java.util.ArrayList<>();
            for (int i = 0; i < chunks.length; i++) {
                 String chunk = chunks[i];
                 long matches = java.util.Arrays.stream(chunk.toLowerCase().split("\\W+"))
                         .filter(keywords::contains)
                         .count();
                 scoredChunks.add(new ContextChunk(i, chunk, matches));
            }
            
            // Sort by Score (High relevance first)
            scoredChunks.sort((a,b) -> Long.compare(b.score, a.score));
            
            // Select chunks until limit reached
            java.util.List<ContextChunk> selected = new java.util.ArrayList<>();
            int currentLen = 0;
            
            // Always try to include the first chunk (Intro) if possible
            if (!scoredChunks.isEmpty()) {
                for (ContextChunk c : scoredChunks) {
                    if (c.index == 0) {
                        selected.add(c);
                        currentLen += c.content.length();
                        break;
                    }
                }
            }

            for (ContextChunk cc : scoredChunks) {
                if (selected.contains(cc)) continue;
                if (currentLen + cc.content.length() > maxLength) break;
                selected.add(cc);
                currentLen += cc.content.length();
            }
            
            // Re-sort by original index to maintain reading flow
            selected.sort(java.util.Comparator.comparingInt(c -> c.index));
            
            return selected.stream().map(c -> c.content).collect(java.util.stream.Collectors.joining("\n...\n"));
            
        } catch (Exception e) {
            log.warn("Smart truncation failed, falling back to simple head/tail: {}", e.getMessage());
            int head = (int)(maxLength * 0.6);
            return text.substring(0, head) + "... [Truncated]";
        }
    }

    private static class ContextChunk {
        int index;
        String content;
        long score;
        ContextChunk(int i, String c, long s) { index=i; content=c; score=s; }
    }

    /**
     * Options for text cleaning
     */
    public static class CleaningOptions {
        public boolean removeNoise = true;
        public boolean removeBoilerplate = true;
        public boolean toLowerCase = false;
        public boolean preserveCodeBlocks = true;
        public boolean structureTables = true;

        public static CleaningOptions defaultOptions() {
            return new CleaningOptions();
        }

        public static CleaningOptions minimalCleaning() {
            CleaningOptions opts = new CleaningOptions();
            opts.removeNoise = false;
            opts.removeBoilerplate = false;
            return opts;
        }

        public static CleaningOptions aggressiveCleaning() {
            CleaningOptions opts = new CleaningOptions();
            opts.removeNoise = true;
            opts.removeBoilerplate = true;
            opts.toLowerCase = true;
            return opts;
        }
    }
}
