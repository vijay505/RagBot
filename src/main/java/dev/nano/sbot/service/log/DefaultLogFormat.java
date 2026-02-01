package dev.nano.sbot.service.log;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Default fallback for common log formats.
 */
public class DefaultLogFormat implements LogFormatDetector {

    private static final String TS_REGEX = "(\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}(?:,\\d{3})?)|" +
            "(\\d{2}/\\d{2}/\\d{4}\\s\\d{2}:\\d{2}:\\d{2})|" +
            "(\\d{4}/\\d{2}/\\d{2}\\s\\d{2}:\\d{2}:\\d{2})";

    @Override
    public boolean matches(String[] sampleLines) {
        return true; // Fallback
    }

    @Override
    public Map<String, String> parseLine(String line) {
        Map<String, String> fields = new HashMap<>();

        // Simple timestamp extraction
        Matcher tsMatcher = Pattern.compile(TS_REGEX).matcher(line);
        if (tsMatcher.find()) {
            fields.put("timestamp", tsMatcher.group());
        }

        // Simple severity extraction
        String lower = line.toLowerCase();
        if (lower.contains("error") || lower.contains("exception") || lower.contains("fail")
                || lower.contains("severe")) {
            fields.put("severity", "ERROR");
        } else if (lower.contains("warn")) {
            fields.put("severity", "WARN");
        } else if (lower.contains("fatal") || lower.contains("critical")) {
            fields.put("severity", "FATAL");
        } else if (lower.contains("info")) {
            fields.put("severity", "INFO");
        }

        fields.put("message", line);
        return fields;
    }

    @Override
    public String getFormatName() {
        return "Generic Log Format";
    }
}
