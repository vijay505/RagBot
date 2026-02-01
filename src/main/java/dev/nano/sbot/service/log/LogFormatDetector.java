package dev.nano.sbot.service.log;

import java.util.Map;

/**
 * Interface for detecting and parsing different log formats.
 */
public interface LogFormatDetector {

    /**
     * Determines if the provided sample of log lines matches this format.
     * 
     * @param sampleLines A sample of log lines (e.g., first 100 lines).
     * @return true if this format matches the sample.
     */
    boolean matches(String[] sampleLines);

    /**
     * Extracts information from a single log line according to this format.
     * 
     * @param line The log line to parse.
     * @return A map containing extracted fields (timestamp, severity, source,
     *         message, etc.).
     */
    Map<String, String> parseLine(String line);

    /**
     * Gets the name of the log format.
     */
    String getFormatName();

    /**
     * Extracts a normalized error key for bucketing.
     */
    default String normalizeErrorKey(String line) {
        String k = line.toLowerCase();
        k = k.replaceAll("https?://[^\\s]+", "<url>");
        k = k.replaceAll("\\b[0-9a-f]{8,}\\b", "<id>");
        k = k.replaceAll("\\d+", "<num>");
        if (k.length() > 120)
            k = k.substring(0, 120);
        return k;
    }
}
