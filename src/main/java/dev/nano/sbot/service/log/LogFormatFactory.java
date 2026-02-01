package dev.nano.sbot.service.log;

import java.util.ArrayList;
import java.util.List;

/**
 * Factory and detector for log formats.
 */
public class LogFormatFactory {

    private static final List<LogFormatDetector> DETECTORS = new ArrayList<>();

    static {
        // Register iHub first (specific)
        DETECTORS.add(new IHubLogFormat());
        // Register Custom Java Log Format (Split Line)
        DETECTORS.add(new CustomJavaLogFormat());
        // Add more formats here in future
    }

    private static final LogFormatDetector DEFAULT = new DefaultLogFormat();

    /**
     * Detects the best log format for the given sample lines.
     */
    public static LogFormatDetector detectFormat(String[] sampleLines) {
        for (LogFormatDetector detector : DETECTORS) {
            if (detector.matches(sampleLines)) {
                return detector;
            }
        }
        return DEFAULT;
    }
}
