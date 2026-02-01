package dev.nano.sbot.service.log;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Implementation for iHub specific log format.
 * Format: ****[threadId]*[file]*[line]*[severity/status]*[date]*[time]
 */
public class IHubLogFormat implements LogFormatDetector {

    // Pattern for: [optional
    // stars][threadId]*[file]*[line]*[severity/status]*[date]*[time]
    private static final Pattern IHUB_PATTERN = Pattern
            .compile(
                    "^\\**(\\d+)\\*+([^\\*]+)\\*+(\\d+)\\*+([^\\*]+)\\*+(\\d{4}[A-Z]{3}\\d{2})\\*+(\\d{2}:\\d{2}:\\d{2})");

    @Override
    public boolean matches(String[] sampleLines) {
        int matchCount = 0;
        for (int i = 0; i < Math.min(sampleLines.length, 100); i++) {
            if (IHUB_PATTERN.matcher(sampleLines[i]).find()) {
                matchCount++;
            }
        }
        return matchCount >= 2;
    }

    @Override
    public Map<String, String> parseLine(String line) {
        Map<String, String> fields = new HashMap<>();
        Matcher matcher = IHUB_PATTERN.matcher(line);
        if (matcher.find()) {
            fields.put("threadId", matcher.group(1));
            fields.put("source", matcher.group(2));
            fields.put("lineNum", matcher.group(3));
            
            // Normalize iHub severity codes to standard severity names
            String rawSeverity = matcher.group(4);
            String normalizedSeverity = normalizeIHubSeverity(rawSeverity);
            fields.put("severity", normalizedSeverity);
            fields.put("rawSeverity", rawSeverity); // Keep original for reference
            
            fields.put("timestamp", matcher.group(1) + " " + matcher.group(5) + "*" + matcher.group(6));

            // Extract the message which follows the header
            String header = matcher.group(0);
            fields.put("message", line.substring(header.length()).trim());
        }
        return fields;
    }
    
    /**
     * Normalize iHub severity codes to standard severity names.
     * iHub uses numeric codes: 05000=DEBUG, 06000=INFO, 07000=DEBUG, 07500=TRACE, 08000=WARN, ERROR=ERROR, PRGRM=INFO
     */
    private String normalizeIHubSeverity(String rawSeverity) {
        if (rawSeverity == null) return "UNKNOWN";
        
        // Already a standard severity
        String upper = rawSeverity.toUpperCase();
        if (upper.equals("ERROR") || upper.equals("FATAL") || upper.equals("CRITICAL") || upper.equals("SEVERE")) {
            return upper;
        }
        if (upper.equals("WARN") || upper.equals("WARNING")) {
            return "WARN";
        }
        if (upper.equals("INFO") || upper.equals("PRGRM")) {
            return "INFO";
        }
        
        // Numeric severity codes
        try {
            int code = Integer.parseInt(rawSeverity);
            if (code >= 8000) return "WARN";     // 08000+ = warnings/notices
            if (code >= 7000) return "DEBUG";    // 07000-07999 = debug
            if (code >= 6000) return "INFO";     // 06000-06999 = info
            if (code >= 5000) return "DEBUG";    // 05000-05999 = debug/trace
            return "TRACE";
        } catch (NumberFormatException e) {
            return rawSeverity; // Return as-is if not recognized
        }
    }

    @Override
    public String getFormatName() {
        return "iHub Log Format";
    }

    @Override
    public String normalizeErrorKey(String line) {
        Map<String, String> parsed = parseLine(line);
        String textToNormalize = parsed.containsKey("message") && !parsed.get("message").isEmpty()
                ? parsed.get("message")
                : line;

        String msg = textToNormalize.toLowerCase();
        // iHub specific normalization: preserve Error Code if present
        // Handle both "Error Code: 115" and "OS Error code:115"
        msg = msg.replaceAll("error code:?\\s*(\\d+)", "error_code_$1");
        msg = msg.replaceAll("os error code:?\\s*(\\d+)", "os_error_$1");

        return LogFormatDetector.super.normalizeErrorKey(msg);
    }
}
