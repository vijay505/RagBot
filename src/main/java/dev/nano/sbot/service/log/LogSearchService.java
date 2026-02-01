package dev.nano.sbot.service.log;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Service for extracting search phrases from log errors.
 * 
 * Extracts clean, focused search phrases for:
 * <ul>
 *   <li>Knowledge Base semantic search</li>
 *   <li>Confluence live search</li>
 *   <li>ValueEdge defect matching</li>
 * </ul>
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class LogSearchService {

    private static final Logger log = LoggerFactory.getLogger(LogSearchService.class);

    private final LogPatternService patternService;

    public LogSearchService(LogPatternService patternService) {
        this.patternService = patternService;
    }

    /**
     * Extract clean, focused error snippets for external search.
     * 
     * @param topErrors Map of error bucket keys to occurrence counts
     * @param topErrorSamples Map of error bucket keys to sample error lines
     * @return Pipe-separated search phrases (e.g., "phrase1|phrase2|phrase3")
     */
    public String extractSearchKeywords(Map<String, Integer> topErrors, Map<String, String> topErrorSamples) {
        if (topErrors == null || topErrors.isEmpty()) {
            return "";
        }

        Map<String, Integer> snippetScores = new LinkedHashMap<>();

        for (Map.Entry<String, Integer> errorEntry : topErrors.entrySet()) {
            String bucketKey = errorEntry.getKey();
            int errorOccurrences = errorEntry.getValue();
            
            String errorContext = (topErrorSamples != null) 
                ? topErrorSamples.getOrDefault(bucketKey, bucketKey) 
                : bucketKey;
            
            List<String> searchPhrases = extractSearchPhrases(errorContext);
            
            for (String phrase : searchPhrases) {
                if (phrase.isEmpty() || phrase.length() < 10) continue;
                
                int priority = patternService.calculateSnippetPriority(phrase);
                int totalScore = priority * errorOccurrences;
                
                snippetScores.merge(phrase, totalScore, Integer::sum);
            }
        }
        
        log.info("Extracted {} search phrases for Confluence:", snippetScores.size());
        snippetScores.entrySet().stream()
            .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
            .limit(5)
            .forEach(e -> log.info("  [Score: {}] {}", e.getValue(), e.getKey()));
        
        return snippetScores.entrySet().stream()
            .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
            .map(Map.Entry::getKey)
            .limit(6)
            .collect(Collectors.joining("|"));
    }

    /**
     * Extract multiple focused search phrases from an error context.
     */
    public List<String> extractSearchPhrases(String errorContext) {
        List<String> phrases = new ArrayList<>();
        
        String[] lines = errorContext.split("\\s*\\|\\s*");
        
        if (lines.length > 0) {
            String mainLine = cleanForSearch(lines[0]);
            
            // Strategy 1: Error code with context
            String errorCodePhrase = extractErrorCodePhrase(mainLine);
            if (errorCodePhrase != null) {
                phrases.add(errorCodePhrase);
            }
            
            // Strategy 2: Component + action phrase
            String actionPhrase = extractActionPhrase(mainLine);
            if (actionPhrase != null) {
                phrases.add(actionPhrase);
            }
            
            // Strategy 3: Exception type + message
            for (String line : lines) {
                String cleanLine = cleanForSearch(line);
                String exceptionPhrase = extractExceptionPhrase(cleanLine);
                if (exceptionPhrase != null && !phrases.contains(exceptionPhrase)) {
                    phrases.add(exceptionPhrase);
                    break;
                }
            }
            
            // Strategy 4: Rich context from continuation lines
            if (lines.length > 1) {
                StringBuilder contextBuilder = new StringBuilder();
                Pattern compPattern = Pattern.compile("([A-Z][a-zA-Z0-9]{5,})");
                Matcher compMatcher = compPattern.matcher(mainLine);
                if (compMatcher.find()) {
                    contextBuilder.append(compMatcher.group(1)).append(" ");
                }
                for (int i = 0; i < Math.min(lines.length, 3); i++) {
                    String cleaned = cleanForSearch(lines[i]);
                    String keyPart = extractKeyPart(cleaned);
                    if (keyPart != null && !keyPart.isEmpty()) {
                        if (contextBuilder.length() > 0 && !contextBuilder.toString().contains(keyPart)) {
                            contextBuilder.append(keyPart).append(" ");
                        }
                    }
                }
                String richContext = contextBuilder.toString().trim();
                if (richContext.length() >= 20 && richContext.length() <= 100) {
                    phrases.add(richContext);
                }
            }
            
            // Fallback
            if (phrases.isEmpty() && mainLine.length() > 15) {
                String fallback = truncatePhrase(mainLine, 80);
                if (!fallback.isEmpty()) {
                    phrases.add(fallback);
                }
            }
        }
        
        return phrases;
    }

    /**
     * Build error context for ValueEdge search.
     */
    public String buildErrorContextForValueEdge(Map<String, Integer> topErrors, 
                                                 Map<String, String> topErrorSamples,
                                                 int errorCount) {
        StringBuilder context = new StringBuilder();
        context.append("Found ").append(errorCount).append(" total errors. Top errors:\n");
        
        int idx = 0;
        for (Map.Entry<String, Integer> entry : topErrors.entrySet()) {
            if (idx++ >= 5) break;
            String errorKey = entry.getKey();
            int count = entry.getValue();
            String sample = topErrorSamples != null ? topErrorSamples.get(errorKey) : errorKey;
            context.append("- (").append(count).append("x) ").append(sample).append("\n");
        }
        
        return context.toString();
    }

    /**
     * Clean a line for search: remove timestamps, thread IDs, file paths.
     */
    public String cleanForSearch(String line) {
        // Remove iHub log format noise
        line = line.replaceAll("\\*{4}\\d+\\*[^*]+\\.cpp\\*\\d+\\*[^*]+\\*\\d{4}[A-Z]{3}\\d{2}\\*\\d{2}:\\d{2}:\\d{2}", "");
        line = line.replaceAll("\\*+", "");
        
        // Remove timestamps
        line = line.replaceFirst("^\\d{4}-\\d{2}-\\d{2}[T\\s]+\\d{2}:\\d{2}:\\d{2}[.,]?\\d*\\s*", "");
        line = line.replaceFirst("^\\[\\d{4}-\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}[.,]?\\d*\\]\\s*", "");
        
        // Remove thread IDs
        line = line.replaceFirst("^\\[Thread-?\\d+\\]\\s*", "");
        
        // Remove severity prefixes
        line = line.replaceFirst("^(ERROR|WARN|INFO|DEBUG|FATAL|CRITICAL):\\s*", "");
        
        // Clean C++ artifacts
        line = line.replaceAll("::([A-Za-z0-9_]+)\\s*\\(\\)", " $1");
        line = line.replaceAll("\\(\\)\\s*", "");
        line = line.replaceAll("::", " ");
        
        // Remove file paths
        line = line.replaceAll("'[/\\\\][^']*'", "");
        
        // Clean whitespace
        line = line.replaceAll("\\s+:\\s+", " ");
        line = line.replaceAll("\\s+", " ").trim();
        
        return line;
    }

    /**
     * Extract key meaningful part from a line.
     */
    private String extractKeyPart(String line) {
        if (line == null || line.length() < 5) return null;
        
        // SSL errors
        Pattern sslPattern = Pattern.compile("(ssl_error_\\w+|could not (?:accept|handshake|connect) ssl|certificate verify failed)", Pattern.CASE_INSENSITIVE);
        Matcher m = sslPattern.matcher(line);
        if (m.find()) {
            return m.group(1);
        }
        
        // Action phrases
        Pattern actionPattern = Pattern.compile("(failed to|unable to|cannot|could not|error|exception|timeout|refused|denied|invalid|failed:?)\\s+([\\w\\s]{5,35})", Pattern.CASE_INSENSITIVE);
        m = actionPattern.matcher(line);
        if (m.find()) {
            return m.group(1) + " " + truncatePhrase(m.group(2), 30);
        }
        
        // Error codes
        Pattern codePattern = Pattern.compile("(error\\s*code|os\\s*error|error)[:\\s]+(\\d+)", Pattern.CASE_INSENSITIVE);
        m = codePattern.matcher(line);
        if (m.find()) {
            int code = Integer.parseInt(m.group(2));
            if (code > 0) {
                return "Error Code " + m.group(2);
            }
        }
        
        // HTTP errors
        Pattern httpPattern = Pattern.compile("(http error|soap http exception|content length)[^\\d]*(\\d+)?", Pattern.CASE_INSENSITIVE);
        m = httpPattern.matcher(line);
        if (m.find()) {
            String result = m.group(1);
            if (m.group(2) != null) result += " " + m.group(2);
            return result;
        }
        
        // Component patterns
        Pattern compPattern = Pattern.compile("(Ac[A-Z][a-zA-Z0-9]{5,}|Osd[A-Z][a-zA-Z0-9]{5,})\\s*[:\\s]+(.{5,30})");
        m = compPattern.matcher(line);
        if (m.find()) {
            return m.group(1) + " " + truncatePhrase(m.group(2), 25);
        }
        
        return null;
    }

    /**
     * Extract error code phrase with context.
     */
    private String extractErrorCodePhrase(String line) {
        String lower = line.toLowerCase();
        
        // iHub format: error_code_115
        Pattern p = Pattern.compile("error_code_(\\d+)", Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(lower);
        if (m.find()) {
            int start = Math.max(0, m.start() - 30);
            int end = Math.min(line.length(), m.end() + 50);
            String context = line.substring(start, end).trim().replaceAll("\\s+", " ");
            return truncatePhrase(context, 100);
        }
        
        // Standard: Error Code:115
        p = Pattern.compile("error\\s*code\\s*:?\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
        m = p.matcher(line);
        if (m.find()) {
            int start = Math.max(0, m.start() - 35);
            int end = Math.min(line.length(), m.end() + 30);
            String context = line.substring(start, end).trim();
            if (start > 0 && !context.isEmpty() && Character.isLowerCase(context.charAt(0))) {
                int firstSpace = context.indexOf(' ');
                if (firstSpace > 0 && firstSpace < 10) {
                    context = context.substring(firstSpace + 1).trim();
                }
            }
            return truncatePhrase(context.replaceAll("\\s+", " "), 100);
        }
        
        return null;
    }

    /**
     * Extract exception type + message.
     */
    private String extractExceptionPhrase(String line) {
        Pattern p = Pattern.compile("(\\w+(?:Exception|Error|Fault))\\s*[:;]\\s*(.{10,100})");
        Matcher m = p.matcher(line);
        if (m.find()) {
            String exception = m.group(1);
            String message = truncatePhrase(m.group(2).trim(), 80);
            return exception + " " + message;
        }
        
        if (line.toLowerCase().contains("exception") || 
            line.toLowerCase().contains("error") ||
            line.toLowerCase().contains("severe")) {
            p = Pattern.compile("(SEVERE|ERROR|FATAL):\\s*(.{20,100})", Pattern.CASE_INSENSITIVE);
            m = p.matcher(line);
            if (m.find()) {
                return m.group(1) + " " + truncatePhrase(m.group(2), 80);
            }
        }
        
        return null;
    }

    /**
     * Extract component + action phrase.
     */
    private String extractActionPhrase(String line) {
        Pattern p = Pattern.compile("([A-Z][a-zA-Z0-9]+)(?:\\s+[^.]{0,30})?\\s+(failed to|unable to|could not|error reading|error writing)\\s+([\\w\\s-]{10,80})");
        Matcher m = p.matcher(line);
        if (m.find()) {
            String component = m.group(1);
            String action = m.group(2);
            String detail = truncatePhrase(m.group(3).trim().replaceAll("\\s+", " "), 70);
            return component + " " + action + " " + detail;
        }
        
        p = Pattern.compile("^([A-Z][a-zA-Z0-9]{5,})(?:\\s+\\1)?\\s+(.{15,100})");
        m = p.matcher(line);
        if (m.find()) {
            String component = m.group(1);
            String message = m.group(2).trim();
            if (message.isEmpty() || message.length() < 10 || message.startsWith(component)) {
                return null;
            }
            return component + " " + truncatePhrase(message, 80);
        }
        
        return null;
    }

    /**
     * Truncate phrase to max length at word boundary.
     */
    private String truncatePhrase(String phrase, int maxLength) {
        phrase = phrase.trim();
        if (phrase.length() <= maxLength) {
            return phrase;
        }
        int cutoff = phrase.lastIndexOf(' ', maxLength);
        if (cutoff > maxLength / 2) {
            return phrase.substring(0, cutoff).trim();
        }
        return phrase.substring(0, maxLength).trim();
    }
}
