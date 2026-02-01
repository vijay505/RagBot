package dev.nano.sbot.service.log;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detects and parses custom Java logs where severity and message are on one
 * line,
 * and thread/timestamp info is on another.
 *
 * Example:
 * SEVERE: ControlMessageHandler cmd read error
 * [Thread 78] 2025-11-15 12:05:37.964 UTC-0500
 * com.actuate.cacheserver.server.GeodeLocatorStatusMonitor
 */
public class CustomJavaLogFormat implements LogFormatDetector {

    // Matches line 1: "SEVERE: Message..."
    private static final Pattern LEVEL_PATTERN = Pattern
            .compile("^(SEVERE|WARNING|INFO|CONFIG|FINE|FINER|FINEST):\\s*(.*)");

    // Matches line 2: "[Thread 78] 2025-11-15 12:05:37.964 ..."
    private static final Pattern META_PATTERN = Pattern
            .compile("^\\[(Thread.*?)\\]\\s+(\\d{4}-\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}\\.\\d{3})");

    @Override
    public boolean matches(String[] sampleLines) {
        int levelMatches = 0;
        int metaMatches = 0;
        for (String line : sampleLines) {
            if (LEVEL_PATTERN.matcher(line).find())
                levelMatches++;
            if (META_PATTERN.matcher(line).find())
                metaMatches++;
        }
        // If we see a mix of both, it's likely this format
        return levelMatches > 0 && metaMatches > 0;
    }

    @Override
    public Map<String, String> parseLine(String line) {
        Map<String, String> fields = new HashMap<>();

        Matcher levelMatcher = LEVEL_PATTERN.matcher(line);
        if (levelMatcher.find()) {
            fields.put("severity", levelMatcher.group(1)); // e.g., SEVERE
            fields.put("message", levelMatcher.group(2));
            return fields;
        }

        Matcher metaMatcher = META_PATTERN.matcher(line);
        if (metaMatcher.find()) {
            fields.put("timestamp", metaMatcher.group(2) + " [" + metaMatcher.group(1) + "]");
            // The rest of the line is often the source/class
            String remainder = line.substring(metaMatcher.end()).trim();
            // Remove timezone if present (e.g. UTC-0500)
            if (remainder.matches("UTC[-+]?\\d{4}.*")) {
                int spaceIdx = remainder.indexOf(' ');
                if (spaceIdx > 0) {
                    remainder = remainder.substring(spaceIdx).trim();
                }
            }
            fields.put("source", remainder);
            return fields;
        }

        // Fallback
        fields.put("message", line);
        return fields;
    }

    @Override
    public String getFormatName() {
        return "Custom Java Log (Split Line)";
    }
}
