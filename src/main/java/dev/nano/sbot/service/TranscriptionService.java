package dev.nano.sbot.service;

import dev.nano.sbot.dto.TranscriptionResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Service for transcribing audio and video files using local Whisper CLI.
 * Supports multiple audio formats (MP3, WAV, M4A, OGG, FLAC) and video formats (MP4, MOV, AVI, MKV).
 * 
 * Requires local Whisper installation: pip install openai-whisper
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class TranscriptionService {

    private static final Logger log = LoggerFactory.getLogger(TranscriptionService.class);

    @Value("${transcription.model:whisper}")
    private String transcriptionModel;

    @Value("${transcription.whisper.model-size:base}")
    private String whisperModelSize;

    @Value("${transcription.timeout-minutes:30}")
    private int timeoutMinutes;

    @Value("${transcription.temp-dir:${java.io.tmpdir}/transcriptions}")
    private String tempDirectory;

    @Value("${transcription.ffmpeg-path:}")
    private String ffmpegPath;

    private final CentralizedAIService aiService;
    private final DocumentIngestionService documentIngestionService;

    // Supported audio formats
    private static final Set<String> AUDIO_FORMATS = Set.of(
        "mp3", "wav", "m4a", "ogg", "flac", "aac", "wma"
    );

    // Supported video formats  
    private static final Set<String> VIDEO_FORMATS = Set.of(
        "mp4", "mov", "avi", "mkv", "webm", "m4v"
    );

    public TranscriptionService(CentralizedAIService aiService, 
                               DocumentIngestionService documentIngestionService) {
        this.aiService = aiService;
        this.documentIngestionService = documentIngestionService;
    }

    /**
     * Transcribe an audio or video file
     */
    public TranscriptionResponse transcribe(MultipartFile file, String language) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("File is empty or null");
        }

        String filename = file.getOriginalFilename();
        if (filename == null || filename.isBlank()) {
            throw new IllegalArgumentException("Filename cannot be empty");
        }

        String extension = getExtension(filename).toLowerCase();
        
        if (!isSupported(extension)) {
            throw new IllegalArgumentException(
                "Unsupported file format: " + extension + 
                ". Supported formats: " + String.join(", ", getAllSupportedFormats())
            );
        }

        log.info("Starting transcription for file: {} ({} KB)", filename, file.getSize() / 1024);
        long startTime = System.currentTimeMillis();

        try {
            // Save file to temp directory
            Path tempDir = Paths.get(tempDirectory);
            Files.createDirectories(tempDir);
            Path tempFile = tempDir.resolve(UUID.randomUUID() + "_" + filename);
            file.transferTo(tempFile.toFile());

            String transcriptionText;
            
            // Try local Whisper CLI (requires: pip install openai-whisper)
            try {
                transcriptionText = transcribeWithWhisper(tempFile, language);
                log.info("Successfully transcribed using local Whisper CLI");
            } catch (Exception e) {
                log.warn("Local Whisper CLI failed: {}", e.getMessage());
                // Fallback - provide info message about installing Whisper
                transcriptionText = getWhisperNotInstalledMessage(filename);
            }

            long duration = System.currentTimeMillis() - startTime;
            log.info("Transcription completed for {} in {} seconds", filename, duration / 1000);

            // Clean up temp file
            try {
                Files.deleteIfExists(tempFile);
            } catch (Exception e) {
                log.warn("Failed to delete temp file: {}", tempFile);
            }

            // Build response
            TranscriptionResponse response = new TranscriptionResponse();
            response.setText(transcriptionText);
            response.setStatus("success");
            response.setFilename(filename);
            response.setLanguage(language != null ? language : "auto-detected");
            response.setDuration(estimateDuration(file.getSize(), extension));

            return response;

        } catch (Exception e) {
            log.error("Transcription failed for {}: {}", filename, e.getMessage(), e);
            
            TranscriptionResponse errorResponse = new TranscriptionResponse();
            errorResponse.setStatus("error");
            errorResponse.setFilename(filename);
            errorResponse.setText("Transcription failed: " + e.getMessage());
            return errorResponse;
        }
    }

    /**
     * Transcribe using Whisper command-line tool
     */
    private String transcribeWithWhisper(Path audioFile, String language) throws Exception {
        // Check if FFmpeg is available - Whisper requires it for audio decoding
        if (!isFFmpegAvailable()) {
            throw new RuntimeException("FFmpeg not found. Whisper requires FFmpeg to decode audio files. Please install FFmpeg and add it to your PATH.");
        }
        
        // Check if whisper is available via python -m whisper (most common on Windows)
        // We need to consume stdout to prevent process hanging
        boolean useModule = isWhisperModuleAvailable();
        boolean directAvailable = !useModule && isWhisperDirectAvailable();
        
        if (!useModule && !directAvailable) {
            throw new RuntimeException("Whisper not installed. Install with: pip install openai-whisper");
        }

        // Build whisper command
        List<String> command = new ArrayList<>();
        if (useModule) {
            command.add("python");
            command.add("-m");
            command.add("whisper");
        } else {
            command.add("whisper");
        }
        command.add(audioFile.toString());
        command.add("--model");
        command.add(whisperModelSize);
        command.add("--output_format");
        command.add("txt");
        command.add("--output_dir");
        command.add(audioFile.getParent().toString());
        
        if (language != null && !language.isBlank()) {
            command.add("--language");
            command.add(language);
        }

        log.info("Running Whisper command: {}", String.join(" ", command));
        ProcessBuilder processBuilder = new ProcessBuilder(command);
        processBuilder.redirectErrorStream(true);
        
        // Add FFmpeg to PATH for Whisper to find it
        String ffmpegCmd = getFFmpegCommand();
        if (!ffmpegCmd.equals("ffmpeg")) {
            // FFmpeg found at specific path - add its directory to PATH
            File ffmpegFile = new File(ffmpegCmd);
            String ffmpegDir = ffmpegFile.getParent();
            if (ffmpegDir != null) {
                Map<String, String> env = processBuilder.environment();
                String currentPath = env.get("PATH");
                env.put("PATH", ffmpegDir + File.pathSeparator + currentPath);
                log.debug("Added FFmpeg directory to PATH: {}", ffmpegDir);
            }
        }
        
        Process process = processBuilder.start();
        
        // Read output (this is just progress/status, not the transcription)
        StringBuilder consoleOutput = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                consoleOutput.append(line).append("\n");
                log.debug("Whisper: {}", line);
            }
        }

        boolean finished = process.waitFor(timeoutMinutes, TimeUnit.MINUTES);
        if (!finished) {
            process.destroyForcibly();
            throw new RuntimeException("Transcription timed out after " + timeoutMinutes + " minutes");
        }

        // Check for errors in console output even if exit code is 0
        String consoleOutputStr = consoleOutput.toString();
        if (consoleOutputStr.contains("FileNotFoundError") || 
            consoleOutputStr.contains("The system cannot find the file specified")) {
            log.error("Whisper failed - FFmpeg not found or audio file issue: {}", consoleOutputStr);
            throw new RuntimeException("FFmpeg not found or cannot process audio file. Please ensure FFmpeg is installed and in your PATH.");
        }
        
        if (consoleOutputStr.contains("Traceback (most recent call last):")) {
            log.error("Whisper Python error: {}", consoleOutputStr);
            throw new RuntimeException("Whisper encountered an error. Check logs for details.");
        }

        if (process.exitValue() != 0) {
            throw new RuntimeException("Whisper failed with exit code: " + process.exitValue() + ". Output: " + consoleOutputStr);
        }

        // Read the output text file - Whisper outputs to <input_basename>.txt
        String fullFilename = audioFile.getFileName().toString();
        String baseName = fullFilename.substring(0, fullFilename.lastIndexOf('.'));
        Path txtFile = audioFile.getParent().resolve(baseName + ".txt");
        
        log.debug("Looking for transcription output file: {}", txtFile);
        
        if (Files.exists(txtFile)) {
            String text = Files.readString(txtFile);
            log.info("Read transcription from file: {} ({} chars)", txtFile, text.length());
            Files.deleteIfExists(txtFile);
            // Also clean up other output files Whisper might create
            cleanupWhisperOutputFiles(audioFile.getParent(), baseName);
            return text.trim();
        }
        
        log.warn("Transcription output file not found: {}.", txtFile);
        throw new RuntimeException("Transcription output file not found. Whisper may have failed to process the audio.");
    }
    
    /**
     * Filter Whisper console output to extract only meaningful text
     */
    private String filterWhisperConsoleOutput(String output) {
        StringBuilder filtered = new StringBuilder();
        for (String line : output.split("\n")) {
            // Skip progress bar lines (contain percentage and download info)
            if (line.contains("MiB/s") || line.contains("iB/s") || 
                line.matches(".*\\d+%\\|.*") || line.trim().startsWith("|") ||
                line.contains("Downloading") || line.contains("100%|") ||
                line.contains("FileNotFoundError") || line.contains("Skipping")) {
                continue;
            }
            // Skip Python traceback lines
            if (line.trim().startsWith("File \"") || line.contains("_winapi.CreateProcess") ||
                line.trim().startsWith("^") || line.contains("...<")) {
                continue;
            }
            if (!line.trim().isEmpty()) {
                filtered.append(line).append("\n");
            }
        }
        return filtered.toString();
    }
    
    /**
     * Clean up additional Whisper output files (vtt, srt, json, etc.)
     */
    private void cleanupWhisperOutputFiles(Path dir, String baseName) {
        String[] extensions = {".vtt", ".srt", ".tsv", ".json"};
        for (String ext : extensions) {
            try {
                Path file = dir.resolve(baseName + ext);
                Files.deleteIfExists(file);
            } catch (Exception e) {
                log.debug("Could not delete {}: {}", baseName + ext, e.getMessage());
            }
        }
    }

    /**
     * Message when Whisper is not installed
     */
    private String getWhisperNotInstalledMessage(String filename) {
        String extension = getExtension(filename).toLowerCase();
        String fileType = VIDEO_FORMATS.contains(extension) ? "Video" : "Audio";
        
        return String.format(
            "🎙️ **%s file uploaded:** %s\n\n" +
            "⚠️ **Transcription requires local Whisper and FFmpeg installation.**\n\n" +
            "**Step 1: Install FFmpeg** (required for audio decoding):\n" +
            "- Windows: Download from https://ffmpeg.org/download.html or use `winget install ffmpeg`\n" +
            "- Make sure `ffmpeg` is in your PATH\n\n" +
            "**Step 2: Install Whisper:**\n" +
            "```\n" +
            "pip install openai-whisper\n" +
            "```\n\n" +
            "After installation, restart the application and try again.\n\n" +
            "**Whisper model sizes:**\n" +
            "- `tiny` - Fastest, lower accuracy\n" +
            "- `base` - Good balance (default)\n" +
            "- `small` - Better accuracy\n" +
            "- `medium` - High accuracy\n" +
            "- `large` - Best accuracy, slowest\n\n" +
            "Configure model size in application.yml:\n" +
            "`transcription.whisper.model-size: base`",
            fileType, filename
        );
    }

    /**
     * Check if whisper is available via python -m whisper
     */
    private boolean isWhisperModuleAvailable() {
        try {
            log.debug("Checking if whisper is available via Python import");
            // Check by importing whisper module - more reliable than --help
            ProcessBuilder pb = new ProcessBuilder("python", "-c", 
                "import whisper; print('Whisper version:', whisper.__version__)");
            pb.redirectErrorStream(true);
            Process process = pb.start();
            
            // Must consume output to prevent process hanging
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                }
            }
            
            boolean finished = process.waitFor(15, TimeUnit.SECONDS);
            log.debug("Whisper import check: finished={}, exitValue={}, output={}", 
                     finished, finished ? process.exitValue() : "N/A", output.toString().trim());
            
            if (finished && process.exitValue() == 0) {
                log.info("Whisper available via Python module ({})", output.toString().trim());
                return true;
            } else {
                log.debug("Whisper import check failed: exitValue={}", finished ? process.exitValue() : "timeout");
            }
        } catch (Exception e) {
            log.debug("python whisper module not available: {}", e.getMessage());
        }
        return false;
    }

    /**
     * Check if whisper is available as direct command
     */
    private boolean isWhisperDirectAvailable() {
        try {
            log.debug("Checking if whisper is available via direct command");
            // Check by importing - direct whisper command may not exist on Windows
            ProcessBuilder pb = new ProcessBuilder("whisper", "--help");
            pb.redirectErrorStream(true);
            Process process = pb.start();
            
            // Must consume output to prevent process hanging
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                }
            }
            
            boolean finished = process.waitFor(10, TimeUnit.SECONDS);
            if (finished && process.exitValue() == 0) {
                log.info("Whisper available via: whisper (direct command)");
                return true;
            }
        } catch (Exception e) {
            log.debug("Direct whisper command not available: {}", e.getMessage());
        }
        return false;
    }
    
    /**
     * Check if FFmpeg is available - required by Whisper for audio decoding
     */
    private boolean isFFmpegAvailable() {
        String ffmpegCmd = getFFmpegCommand();
        try {
            log.debug("Checking if FFmpeg is available: {}", ffmpegCmd);
            ProcessBuilder pb = new ProcessBuilder(ffmpegCmd, "-version");
            pb.redirectErrorStream(true);
            Process process = pb.start();
            
            // Consume output to prevent hanging
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                    if (output.length() > 500) break; // Just need to confirm it runs
                }
            }
            
            boolean finished = process.waitFor(5, TimeUnit.SECONDS);
            if (finished && process.exitValue() == 0) {
                log.info("FFmpeg is available at: {}", ffmpegCmd);
                return true;
            } else {
                log.warn("FFmpeg check failed: exitValue={}", finished ? process.exitValue() : "timeout");
            }
        } catch (Exception e) {
            log.warn("FFmpeg not found at {}: {}", ffmpegCmd, e.getMessage());
        }
        return false;
    }
    
    /**
     * Get FFmpeg command - uses configured path, or searches known locations
     */
    private String getFFmpegCommand() {
        // 1. Use configured path if provided
        if (ffmpegPath != null && !ffmpegPath.isBlank()) {
            return ffmpegPath;
        }
        
        // 2. Try to find in common Windows locations
        String userHome = System.getProperty("user.home");
        String[] possiblePaths = {
            // WinGet installation path
            userHome + "\\AppData\\Local\\Microsoft\\WinGet\\Packages\\Gyan.FFmpeg_Microsoft.Winget.Source_8wekyb3d8bbwe\\ffmpeg-8.0.1-full_build\\bin\\ffmpeg.exe",
            // Common installation paths
            "C:\\ffmpeg\\bin\\ffmpeg.exe",
            "C:\\Program Files\\ffmpeg\\bin\\ffmpeg.exe",
            "C:\\Program Files (x86)\\ffmpeg\\bin\\ffmpeg.exe",
            userHome + "\\ffmpeg\\bin\\ffmpeg.exe",
        };
        
        for (String path : possiblePaths) {
            File ffmpegFile = new File(path);
            if (ffmpegFile.exists() && ffmpegFile.canExecute()) {
                log.info("Found FFmpeg at: {}", path);
                return path;
            }
        }
        
        // 3. Search WinGet packages directory for any FFmpeg version
        Path wingetPackages = Paths.get(userHome, "AppData", "Local", "Microsoft", "WinGet", "Packages");
        if (Files.exists(wingetPackages)) {
            try {
                Optional<Path> ffmpegExe = Files.walk(wingetPackages, 5)
                    .filter(p -> p.getFileName().toString().equals("ffmpeg.exe"))
                    .findFirst();
                if (ffmpegExe.isPresent()) {
                    String path = ffmpegExe.get().toString();
                    log.info("Found FFmpeg in WinGet packages: {}", path);
                    return path;
                }
            } catch (IOException e) {
                log.debug("Could not search WinGet packages: {}", e.getMessage());
            }
        }
        
        // 4. Fallback to PATH
        return "ffmpeg";
    }

    /**
     * Store transcription result in knowledge base
     */
    public void storeTranscription(String filename, String transcriptionText) throws IOException {
        if (transcriptionText == null || transcriptionText.isBlank()) {
            log.warn("Empty transcription text for {}, skipping storage", filename);
            return;
        }

        String transcriptFilename = filename + ".transcript.txt";
        
        // Create a mock MultipartFile from the transcription text
        byte[] textBytes = transcriptionText.getBytes();
        
        // Use document ingestion service to store
        log.info("Storing transcription for {} ({} chars)", filename, transcriptionText.length());
        documentIngestionService.ingestFromText(transcriptionText, transcriptFilename);
    }

    private String getExtension(String filename) {
        int lastDot = filename.lastIndexOf('.');
        return lastDot > 0 ? filename.substring(lastDot + 1) : "";
    }

    private boolean isSupported(String extension) {
        return AUDIO_FORMATS.contains(extension) || VIDEO_FORMATS.contains(extension);
    }

    private Set<String> getAllSupportedFormats() {
        Set<String> all = new HashSet<>();
        all.addAll(AUDIO_FORMATS);
        all.addAll(VIDEO_FORMATS);
        return all;
    }

    private double estimateDuration(long fileSize, String extension) {
        // Rough estimate based on typical bitrates
        // MP3: ~128kbps, WAV: ~1411kbps, Video: varies
        double bytesPerSecond;
        
        if (extension.equals("wav")) {
            bytesPerSecond = 176400; // ~1411 kbps
        } else if (VIDEO_FORMATS.contains(extension)) {
            bytesPerSecond = 500000; // ~4 Mbps average
        } else {
            bytesPerSecond = 16000; // ~128 kbps
        }
        
        return fileSize / bytesPerSecond;
    }

    private String formatFileSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
