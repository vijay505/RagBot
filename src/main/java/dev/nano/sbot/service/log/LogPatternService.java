package dev.nano.sbot.service.log;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Service for log pattern recognition and matching.
 * 
 * Provides pre-compiled regex patterns for high-performance log analysis including:
 * <ul>
 *   <li>Error codes and OS errors</li>
 *   <li>Performance/latency indicators</li>
 *   <li>iHub-specific patterns (SSL, SOAP, connection)</li>
 *   <li>Session/request tracking IDs</li>
 *   <li>IP addresses and HTTP status codes</li>
 *   <li>Stack traces and exceptions</li>
 *   <li>Database, memory, and thread issues</li>
 * </ul>
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class LogPatternService {

    private static final Logger log = LoggerFactory.getLogger(LogPatternService.class);

    // ==================== ERROR CODE PATTERNS ====================
    private static final Pattern ERROR_CODE_PATTERN = Pattern.compile(
            "(?:Error Code[:\\s]+|error_code_)(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern OS_ERROR_PATTERN = Pattern.compile(
            "(?:OS Error[:\\s]+|os_error_)(\\d+)", Pattern.CASE_INSENSITIVE);

    // ==================== PERFORMANCE PATTERNS ====================
    private static final Pattern SLOW_LATENCY_PATTERN = Pattern.compile(
            "slow|latency|response time", Pattern.CASE_INSENSITIVE);
    private static final Pattern SLOW_TIMEOUT_PATTERN = Pattern.compile(
            "slow|timeout|degraded", Pattern.CASE_INSENSITIVE);
    private static final Pattern AUTH_FAILURE_PATTERN = Pattern.compile(
            "failed login|unauthorized|forbidden|invalid credentials", Pattern.CASE_INSENSITIVE);

    // ==================== IHUB-SPECIFIC PATTERNS ====================
    private static final Pattern IHUB_SSL_ERROR_PATTERN = Pattern.compile(
            "ssl_error_|could not (?:accept|handshake) ssl|certificate verify failed",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern IHUB_SOAP_ERROR_PATTERN = Pattern.compile(
            "http error|soap http exception|processsoaperror|soap error|faultcode|faultstring",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern IHUB_CONNECTION_PATTERN = Pattern.compile(
            "failed to (?:connect|write|read|call)|connection (?:closed|refused)|error reading from socket",
            Pattern.CASE_INSENSITIVE);

    // ==================== TRACKING ID PATTERNS ====================
    private static final Pattern SESSION_ID_PATTERN = Pattern.compile(
            "(?:session[_\\-]?id|jsessionid|sid|sess)[=:\\s]?([a-zA-Z0-9\\-_]{8,64})",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern REQUEST_ID_PATTERN = Pattern.compile(
            "(?:request[_\\-]?id|req[_\\-]?id|trace[_\\-]?id|correlation[_\\-]?id|x-request-id)[=:\\s]?([a-zA-Z0-9\\-_]{8,64})",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern USER_ID_PATTERN = Pattern.compile(
            "(?:user[_\\-]?id|uid|user)[=:\\s]?([a-zA-Z0-9@._\\-]{3,64})",
            Pattern.CASE_INSENSITIVE);

    // ==================== NETWORK PATTERNS ====================
    private static final Pattern IP_ADDRESS_PATTERN = Pattern.compile(
            "\\b((?:25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.){3}(?:25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\b");
    private static final Pattern HTTP_STATUS_PATTERN = Pattern.compile(
            "(?:HTTP[/\\s]?\\d?\\.?\\d?\\s*|status[=:\\s]?|code[=:\\s]?)(\\d{3})\\b",
            Pattern.CASE_INSENSITIVE);

    // ==================== EXCEPTION PATTERNS ====================
    private static final Pattern STACK_TRACE_PATTERN = Pattern.compile(
            "^\\s*at\\s+[a-zA-Z0-9$_.]+\\([^)]*\\)$|^Caused by:|^\\s+\\.\\.\\.\\s*\\d+\\s*more$",
            Pattern.MULTILINE);

    // ==================== RESOURCE PATTERNS ====================
    private static final Pattern DB_ERROR_PATTERN = Pattern.compile(
            "sql(?:exception|error)|deadlock|lock timeout|constraint violation|ora-\\d+|mysql error|pg::|connection pool",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern MEMORY_PATTERN = Pattern.compile(
            "out of memory|heap space|gc overhead|memory leak|oom|cannot allocate",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern THREAD_PATTERN = Pattern.compile(
            "deadlock detected|thread pool|executor rejected|queue full|thread blocked",
            Pattern.CASE_INSENSITIVE);

    // ==================== PATTERN MATCHERS ====================

    /**
     * Extract error code from a log line.
     */
    public Optional<String> extractErrorCode(String line) {
        Matcher m = ERROR_CODE_PATTERN.matcher(line);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /**
     * Extract OS error code from a log line.
     */
    public Optional<String> extractOsErrorCode(String line) {
        Matcher m = OS_ERROR_PATTERN.matcher(line);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /**
     * Check if line indicates latency issues.
     */
    public boolean hasLatencyIndicator(String line) {
        return SLOW_LATENCY_PATTERN.matcher(line).find();
    }

    /**
     * Check if line indicates timeout issues.
     */
    public boolean hasTimeoutIndicator(String line) {
        return SLOW_TIMEOUT_PATTERN.matcher(line).find();
    }

    /**
     * Check if line indicates auth failure.
     */
    public boolean hasAuthFailure(String line) {
        return AUTH_FAILURE_PATTERN.matcher(line).find();
    }

    /**
     * Check if line matches iHub SSL error pattern.
     */
    public boolean isIHubSslError(String line) {
        return IHUB_SSL_ERROR_PATTERN.matcher(line).find();
    }

    /**
     * Check if line matches iHub SOAP error pattern.
     */
    public boolean isIHubSoapError(String line) {
        return IHUB_SOAP_ERROR_PATTERN.matcher(line).find();
    }

    /**
     * Check if line matches iHub connection error pattern.
     */
    public boolean isIHubConnectionError(String line) {
        return IHUB_CONNECTION_PATTERN.matcher(line).find();
    }

    /**
     * Check if line matches any iHub error pattern.
     */
    public boolean isIHubErrorPattern(String line) {
        String lowerLine = line.toLowerCase();
        return IHUB_SSL_ERROR_PATTERN.matcher(lowerLine).find() ||
               IHUB_SOAP_ERROR_PATTERN.matcher(lowerLine).find() ||
               IHUB_CONNECTION_PATTERN.matcher(lowerLine).find();
    }

    /**
     * Extract session ID from a log line.
     */
    public Optional<String> extractSessionId(String line) {
        Matcher m = SESSION_ID_PATTERN.matcher(line);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /**
     * Extract request ID from a log line.
     */
    public Optional<String> extractRequestId(String line) {
        Matcher m = REQUEST_ID_PATTERN.matcher(line);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /**
     * Extract user ID from a log line.
     */
    public Optional<String> extractUserId(String line) {
        Matcher m = USER_ID_PATTERN.matcher(line);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /**
     * Extract all IP addresses from a log line.
     */
    public Set<String> extractIpAddresses(String line) {
        Set<String> ips = new LinkedHashSet<>();
        Matcher m = IP_ADDRESS_PATTERN.matcher(line);
        while (m.find()) {
            ips.add(m.group());
        }
        return ips;
    }

    /**
     * Extract HTTP status code from a log line.
     */
    public Optional<String> extractHttpStatus(String line) {
        Matcher m = HTTP_STATUS_PATTERN.matcher(line);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /**
     * Check if line is part of a stack trace.
     */
    public boolean isStackTraceLine(String line) {
        return STACK_TRACE_PATTERN.matcher(line).find();
    }

    /**
     * Check if line indicates database error.
     */
    public boolean isDatabaseError(String line) {
        return DB_ERROR_PATTERN.matcher(line).find();
    }

    /**
     * Check if line indicates memory issue.
     */
    public boolean isMemoryIssue(String line) {
        return MEMORY_PATTERN.matcher(line).find();
    }

    /**
     * Check if line indicates thread issue.
     */
    public boolean isThreadIssue(String line) {
        return THREAD_PATTERN.matcher(line).find();
    }

    /**
     * Extract all pattern metadata from a log line.
     * Returns a map with all detected elements.
     */
    public Map<String, Object> extractAllPatterns(String line) {
        Map<String, Object> patterns = new LinkedHashMap<>();
        
        extractErrorCode(line).ifPresent(v -> patterns.put("errorCode", v));
        extractOsErrorCode(line).ifPresent(v -> patterns.put("osErrorCode", v));
        extractSessionId(line).ifPresent(v -> patterns.put("sessionId", v));
        extractRequestId(line).ifPresent(v -> patterns.put("requestId", v));
        extractUserId(line).ifPresent(v -> patterns.put("userId", v));
        extractHttpStatus(line).ifPresent(v -> patterns.put("httpStatus", v));
        
        Set<String> ips = extractIpAddresses(line);
        if (!ips.isEmpty()) {
            patterns.put("ipAddresses", ips);
        }
        
        // Boolean flags
        if (hasLatencyIndicator(line)) patterns.put("hasLatency", true);
        if (hasTimeoutIndicator(line)) patterns.put("hasTimeout", true);
        if (hasAuthFailure(line)) patterns.put("hasAuthFailure", true);
        if (isStackTraceLine(line)) patterns.put("isStackTrace", true);
        if (isDatabaseError(line)) patterns.put("isDatabaseError", true);
        if (isMemoryIssue(line)) patterns.put("isMemoryIssue", true);
        if (isThreadIssue(line)) patterns.put("isThreadIssue", true);
        if (isIHubErrorPattern(line)) patterns.put("isIHubError", true);
        
        return patterns;
    }

    /**
     * Extract error signature for grouping similar errors.
     * Focuses on component name + error type (ignores numbers, IDs, timestamps).
     */
    public String extractErrorSignature(String errorLine) {
        String sig = errorLine.toLowerCase();
        
        // Remove all numbers (they vary: timeout=300, error_code_115, etc.)
        sig = sig.replaceAll("\\d+", "");
        
        // Remove common variable parts
        sig = sig.replaceAll("<num>|<id>|<url>", "");
        
        // Extract key components
        StringBuilder sigBuilder = new StringBuilder();
        
        // 1. Try to find component name (CamelCase or Ac*/Osd* prefix)
        Pattern compPattern = Pattern.compile("(ac[a-z]+|osd[a-z]+|[a-z]+exception|[a-z]+error)", Pattern.CASE_INSENSITIVE);
        Matcher m = compPattern.matcher(sig);
        if (m.find()) {
            sigBuilder.append(m.group(1)).append("_");
        }
        
        // 2. Add error type keywords
        if (sig.contains("timeout")) sigBuilder.append("timeout_");
        if (sig.contains("connection")) sigBuilder.append("connection_");
        if (sig.contains("ssl") || sig.contains("tls")) sigBuilder.append("ssl_");
        if (sig.contains("soap")) sigBuilder.append("soap_");
        if (sig.contains("failed")) sigBuilder.append("failed_");
        if (sig.contains("refused")) sigBuilder.append("refused_");
        if (sig.contains("closed")) sigBuilder.append("closed_");
        
        String signature = sigBuilder.toString();
        return signature.isEmpty() ? sig.substring(0, Math.min(50, sig.length())) : signature;
    }

    /**
     * Calculate priority score for a log snippet based on pattern matches.
     * Higher score = more relevant for analysis.
     */
    public int calculateSnippetPriority(String snippet) {
        int priority = 0;
        String lower = snippet.toLowerCase();
        
        // High priority - explicit errors
        if (lower.contains("exception") || lower.contains("error")) priority += 100;
        if (lower.contains("fatal") || lower.contains("critical")) priority += 150;
        if (lower.contains("failed") || lower.contains("failure")) priority += 80;
        
        // Medium priority - warnings and issues
        if (lower.contains("warning") || lower.contains("warn")) priority += 50;
        if (lower.contains("timeout") || lower.contains("timed out")) priority += 70;
        if (lower.contains("refused") || lower.contains("denied")) priority += 60;
        
        // Context-adding patterns
        if (isStackTraceLine(snippet)) priority += 40;
        if (isDatabaseError(lower)) priority += 90;
        if (isMemoryIssue(lower)) priority += 100;
        if (isThreadIssue(lower)) priority += 85;
        if (isIHubErrorPattern(lower)) priority += 75;
        
        // Tracking IDs are valuable for correlation
        if (SESSION_ID_PATTERN.matcher(snippet).find()) priority += 20;
        if (REQUEST_ID_PATTERN.matcher(snippet).find()) priority += 20;
        
        return priority;
    }

    /**
     * Group similar errors to reduce search count while maintaining coverage.
     */
    public Map<String, Map.Entry<String, Integer>> groupSimilarErrors(Map<String, Integer> allErrors) {
        Map<String, String> groupToBestError = new LinkedHashMap<>();
        Map<String, Integer> groupToCounts = new LinkedHashMap<>();
        
        for (Map.Entry<String, Integer> entry : allErrors.entrySet()) {
            String errorLine = entry.getKey();
            int count = entry.getValue();
            
            String signature = extractErrorSignature(errorLine);
            
            int existingCount = groupToCounts.getOrDefault(signature, 0);
            groupToCounts.put(signature, existingCount + count);
            
            if (!groupToBestError.containsKey(signature)) {
                groupToBestError.put(signature, errorLine);
            } else {
                String currentBest = groupToBestError.get(signature);
                int currentBestCount = allErrors.getOrDefault(currentBest, 0);
                if (count > currentBestCount) {
                    groupToBestError.put(signature, errorLine);
                }
            }
        }
        
        Map<String, Map.Entry<String, Integer>> result = new LinkedHashMap<>();
        for (String signature : groupToBestError.keySet()) {
            String bestError = groupToBestError.get(signature);
            int totalCount = groupToCounts.get(signature);
            result.put(signature, Map.entry(bestError, totalCount));
        }
        
        return result;
    }
}
