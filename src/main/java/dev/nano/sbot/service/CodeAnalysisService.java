package dev.nano.sbot.service;

import dev.nano.sbot.service.TextCleaningService.CleaningOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Service for analyzing source code files across multiple programming languages.
 * Performs code structure analysis, chunking for RAG, and AI-powered code review.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class CodeAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(CodeAnalysisService.class);
    private static final int MAX_CHUNK_SIZE = 1000; // tokens/lines per chunk for RAG
    private static final int CHUNK_OVERLAP = 100; // overlap between chunks

    private final TextCleaningService textCleaningService;
    private final CentralizedAIService aiService;

    public CodeAnalysisService(TextCleaningService textCleaningService, CentralizedAIService aiService) {
        this.textCleaningService = textCleaningService;
        this.aiService = aiService;
    }

    public void analyzeCode(MultipartFile file, String ext, List<String> keyPoints, Map<String, Object> meta) {
        log.info("========== CODE ANALYSIS SERVICE ({}) ==========", ext.toUpperCase());
        try {
            String content = new String(file.getBytes(), StandardCharsets.UTF_8);
            LanguageConfig langConfig = getLanguageConfig(ext);
            
            // Step 1: Clean and normalize content for RAG
            String cleanedContent = cleanCodeForRAG(content, langConfig);
            
            // Step 2: Extract metadata and structure
            CodeMetrics metrics = analyzeCodeStructure(cleanedContent, langConfig);
            populateMetadata(meta, metrics, ext);
            
            // Step 3: Create chunks for RAG pipeline
            List<CodeChunk> chunks = createCodeChunks(cleanedContent, langConfig, metrics);
            meta.put("chunks", chunks);
            meta.put("chunkCount", chunks.size());
            
            // Step 4: Extract key information
            extractKeyInformation(cleanedContent, langConfig, keyPoints, metrics);
            
            // Step 5: AI Analysis with context (use original content to preserve comments for AI understanding)
            performEnhancedAiAnalysis(content, chunks, ext.toUpperCase() + " Code", 
                                     keyPoints, meta, metrics);

        } catch (Exception e) {
            log.error("Error analyzing code file", e);
            keyPoints.add("Failed to analyze code file: " + e.getMessage());
        }
    }

    public void analyzeMarkup(MultipartFile file, String ext, List<String> keyPoints, Map<String, Object> meta) {
        log.info("========== MARKUP ANALYSIS SERVICE ({}) ==========", ext.toUpperCase());
        try {
            String content = new String(file.getBytes(), StandardCharsets.UTF_8);
            
            // Clean markup content
            String cleanedContent = cleanMarkupForRAG(content, ext);
            
            String[] lines = cleanedContent.split("\r?\n");
            meta.put("totalLines", lines.length);
            meta.put("format", ext.toUpperCase());
            
            // Extract markup structure
            MarkupMetrics metrics = analyzeMarkupStructure(cleanedContent, ext);
            
            keyPoints.add(ext.toUpperCase() + " document with " + lines.length + " lines");
            keyPoints.add("Contains " + metrics.tagCount + " tags, " + 
                         metrics.attributeCount + " attributes");
            
            if (!metrics.mainTags.isEmpty()) {
                keyPoints.add("Main tags: " + String.join(", ", metrics.mainTags));
            }
            
            meta.put("markupMetrics", metrics);
            
            // Create chunks for markup
            List<CodeChunk> chunks = createMarkupChunks(cleanedContent, ext);
            meta.put("chunks", chunks);

            // AI Analysis
            performEnhancedAiAnalysis(cleanedContent, chunks, ext.toUpperCase() + " Markup", 
                                     keyPoints, meta, null);

        } catch (Exception e) {
            log.error("Error analyzing markup file", e);
            keyPoints.add("Failed to analyze markup file: " + e.getMessage());
        }
    }

    private String cleanCodeForRAG(String content, LanguageConfig config) {
        // Step 0: Basic cleaning via TextCleaningService (encoding, etc.)
        CleaningOptions options = CleaningOptions.minimalCleaning();
        options.preserveCodeBlocks = true;
        String cleaned = textCleaningService.cleanText(content, options);

        // Step 1: Redact potential secrets
        cleaned = redactSecrets(cleaned);

        // Remove multi-line comments but preserve structure
        cleaned = removeMultiLineComments(cleaned, config);
        
        // Remove single-line comments
        cleaned = removeSingleLineComments(cleaned, config);
        
        // Normalize whitespace but preserve structure
        cleaned = normalizeWhitespace(cleaned);
        
        // Remove empty lines (but track them for context)
        cleaned = removeExcessiveBlankLines(cleaned);
        
        return cleaned;
    }

    private String redactSecrets(String content) {
        // Simple patterns for common secrets
        // API Keys, Tokens, Passwords
        String redacted = content.replaceAll("(?i)(api[_-]?key|secret|token|password|passwd|pwd)\\s*[:=]\\s*['\"][^'\"\\s]+['\"]", "$1: \"[REDACTED]\"");
        
        // AWS Keys
        redacted = redacted.replaceAll("(?<![A-Z0-9])[A-Z0-9]{20}(?![A-Z0-9])", "[AWS_ACCESS_KEY_REDACTED]");
        redacted = redacted.replaceAll("(?<![A-Za-z0-9/+=])[A-Za-z0-9/+=]{40}(?![A-Za-z0-9/+=])", "[AWS_SECRET_KEY_REDACTED]");
        
        // Generic high-entropy strings (simplified)
        // redacted = redacted.replaceAll("['\"][a-zA-Z0-9-_]{32,}['\"]", "\"[REDACTED_TOKEN]\"");
        
        return redacted;
    }

    private String cleanMarkupForRAG(String content, String ext) {
        // Remove comments
        if (ext.equals("html") || ext.equals("xml")) {
            content = content.replaceAll("<!--.*?-->", "");
        }
        
        // Normalize whitespace
        content = normalizeWhitespace(content);
        
        return content;
    }

    private String removeMultiLineComments(String content, LanguageConfig config) {
        if (config.multiLineCommentStart == null) return content;
        
        Pattern pattern = Pattern.compile(
            Pattern.quote(config.multiLineCommentStart) + ".*?" + Pattern.quote(config.multiLineCommentEnd),
            Pattern.DOTALL
        );
        return pattern.matcher(content).replaceAll("");
    }

    private String removeSingleLineComments(String content, LanguageConfig config) {
        if (config.singleLineComment == null) return content;
        
        String[] lines = content.split("\r?\n");
        StringBuilder result = new StringBuilder();
        
        for (String line : lines) {
            int commentPos = line.indexOf(config.singleLineComment);
            if (commentPos >= 0) {
                // Check if it's inside a string
                if (!isInsideString(line, commentPos)) {
                    line = line.substring(0, commentPos).trim();
                }
            }
            if (!line.isEmpty()) {
                result.append(line).append("\n");
            }
        }
        
        return result.toString();
    }

    private String normalizeWhitespace(String content) {
        // Replace multiple spaces with single space, but preserve newlines
        return content.replaceAll("[ \\t]+", " ")
                     .replaceAll(" *\n *", "\n");
    }

    private String removeExcessiveBlankLines(String content) {
        return content.replaceAll("\n{3,}", "\n\n");
    }

    private boolean isInsideString(String line, int position) {
        int doubleQuotes = 0;
        int singleQuotes = 0;
        
        for (int i = 0; i < position; i++) {
            char c = line.charAt(i);
            if (c == '"' && (i == 0 || line.charAt(i-1) != '\\')) doubleQuotes++;
            if (c == '\'' && (i == 0 || line.charAt(i-1) != '\\')) singleQuotes++;
        }
        
        return (doubleQuotes % 2 != 0) || (singleQuotes % 2 != 0);
    }

    private CodeMetrics analyzeCodeStructure(String content, LanguageConfig config) {
        CodeMetrics metrics = new CodeMetrics();
        String[] lines = content.split("\r?\n");
        
        metrics.totalLines = lines.length;
        
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                metrics.blankLines++;
                continue;
            }
            
            metrics.codeLines++;
            
            // Detect functions/methods
            for (Pattern pattern : config.functionPatterns) {
                if (pattern.matcher(trimmed).find()) {
                    metrics.functionCount++;
                    metrics.functions.add(extractFunctionName(trimmed, pattern));
                    break;
                }
            }
            
            // Detect classes
            for (Pattern pattern : config.classPatterns) {
                if (pattern.matcher(trimmed).find()) {
                    metrics.classCount++;
                    metrics.classes.add(extractClassName(trimmed, pattern));
                    break;
                }
            }
            
            // Detect imports
            for (Pattern pattern : config.importPatterns) {
                if (pattern.matcher(trimmed).find()) {
                    metrics.importCount++;
                    metrics.imports.add(trimmed);
                    break;
                }
            }
        }
        
        return metrics;
    }

    private MarkupMetrics analyzeMarkupStructure(String content, String ext) {
        MarkupMetrics metrics = new MarkupMetrics();
        
        // Count tags
        Pattern tagPattern = Pattern.compile("<([a-zA-Z][a-zA-Z0-9]*)");
        Matcher matcher = tagPattern.matcher(content);
        
        Map<String, Integer> tagFrequency = new HashMap<>();
        while (matcher.find()) {
            metrics.tagCount++;
            String tag = matcher.group(1).toLowerCase();
            tagFrequency.put(tag, tagFrequency.getOrDefault(tag, 0) + 1);
        }
        
        // Count attributes
        Pattern attrPattern = Pattern.compile("\\s([a-zA-Z][a-zA-Z0-9-]*)\\s*=");
        Matcher attrMatcher = attrPattern.matcher(content);
        while (attrMatcher.find()) {
            metrics.attributeCount++;
        }
        
        // Get top tags
        metrics.mainTags = tagFrequency.entrySet().stream()
            .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
            .limit(5)
            .map(Map.Entry::getKey)
            .collect(Collectors.toList());
        
        return metrics;
    }

    private List<CodeChunk> createCodeChunks(String content, LanguageConfig config, CodeMetrics metrics) {
        List<CodeChunk> chunks = new ArrayList<>();
        String[] lines = content.split("\r?\n");
        
        List<String> currentChunk = new ArrayList<>();
        int currentSize = 0;
        int chunkIndex = 0;
        
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            currentChunk.add(line);
            currentSize++;
            
            // Check if we should create a chunk
            boolean shouldChunk = currentSize >= MAX_CHUNK_SIZE;
            boolean isNaturalBreak = isNaturalBreakpoint(line, config);
            
            if ((shouldChunk && isNaturalBreak) || i == lines.length - 1) {
                CodeChunk chunk = new CodeChunk();
                chunk.content = String.join("\n", currentChunk);
                chunk.startLine = i - currentChunk.size() + 1;
                chunk.endLine = i;
                chunk.index = chunkIndex++;
                chunk.metadata = extractChunkMetadata(chunk.content, config);
                
                chunks.add(chunk);
                
                // Keep overlap for context
                if (currentChunk.size() > CHUNK_OVERLAP) {
                    currentChunk = new ArrayList<>(
                        currentChunk.subList(currentChunk.size() - CHUNK_OVERLAP, currentChunk.size())
                    );
                    currentSize = CHUNK_OVERLAP;
                } else {
                    currentChunk.clear();
                    currentSize = 0;
                }
            }
        }
        
        return chunks;
    }

    private List<CodeChunk> createMarkupChunks(String content, String ext) {
        List<CodeChunk> chunks = new ArrayList<>();
        
        // For markup, chunk by major sections
        Pattern sectionPattern = Pattern.compile("<(section|div|article|chapter)[^>]*>.*?</\\1>", 
                                                 Pattern.DOTALL);
        Matcher matcher = sectionPattern.matcher(content);
        
        int lastEnd = 0;
        int index = 0;
        
        while (matcher.find()) {
            CodeChunk chunk = new CodeChunk();
            chunk.content = matcher.group();
            chunk.startLine = countLines(content.substring(0, matcher.start()));
            chunk.endLine = countLines(content.substring(0, matcher.end()));
            chunk.index = index++;
            chunks.add(chunk);
            lastEnd = matcher.end();
        }
        
        // Add remaining content if any
        if (lastEnd < content.length()) {
            CodeChunk chunk = new CodeChunk();
            chunk.content = content.substring(lastEnd);
            chunk.startLine = countLines(content.substring(0, lastEnd));
            chunk.endLine = countLines(content);
            chunk.index = index;
            chunks.add(chunk);
        }
        
        return chunks.isEmpty() ? createFallbackChunks(content) : chunks;
    }

    private List<CodeChunk> createFallbackChunks(String content) {
        // Simple line-based chunking as fallback
        List<CodeChunk> chunks = new ArrayList<>();
        String[] lines = content.split("\r?\n");
        
        for (int i = 0; i < lines.length; i += MAX_CHUNK_SIZE) {
            int end = Math.min(i + MAX_CHUNK_SIZE, lines.length);
            CodeChunk chunk = new CodeChunk();
            chunk.content = String.join("\n", Arrays.copyOfRange(lines, i, end));
            chunk.startLine = i;
            chunk.endLine = end - 1;
            chunk.index = i / MAX_CHUNK_SIZE;
            chunks.add(chunk);
        }
        
        return chunks;
    }

    private boolean isNaturalBreakpoint(String line, LanguageConfig config) {
        String trimmed = line.trim();
        
        // End of function/method
        if (trimmed.equals("}") || trimmed.equals("end") || trimmed.equals("EndIf")) {
            return true;
        }
        
        // Start of new function/class
        for (Pattern pattern : config.functionPatterns) {
            if (pattern.matcher(trimmed).find()) return true;
        }
        for (Pattern pattern : config.classPatterns) {
            if (pattern.matcher(trimmed).find()) return true;
        }
        
        return false;
    }

    private Map<String, Object> extractChunkMetadata(String chunk, LanguageConfig config) {
        Map<String, Object> metadata = new HashMap<>();
        
        // Extract any function/class names in this chunk
        List<String> entities = new ArrayList<>();
        
        for (Pattern pattern : config.functionPatterns) {
            Matcher matcher = pattern.matcher(chunk);
            if (matcher.find()) {
                entities.add("function:" + extractFunctionName(chunk, pattern));
            }
        }
        
        for (Pattern pattern : config.classPatterns) {
            Matcher matcher = pattern.matcher(chunk);
            if (matcher.find()) {
                entities.add("class:" + extractClassName(chunk, pattern));
            }
        }
        
        metadata.put("entities", entities);
        metadata.put("size", chunk.length());
        
        return metadata;
    }

    private void extractKeyInformation(String content, LanguageConfig config, 
                                      List<String> keyPoints, CodeMetrics metrics) {
        keyPoints.add(config.language + " source code with " + metrics.totalLines + " total lines");
        keyPoints.add("Code lines: " + metrics.codeLines + ", Blank: " + metrics.blankLines);
        
        if (metrics.functionCount > 0) {
            keyPoints.add("Functions/methods: " + metrics.functionCount);
            if (metrics.functions.size() <= 5) {
                keyPoints.add("Function names: " + String.join(", ", metrics.functions));
            }
        }
        
        if (metrics.classCount > 0) {
            keyPoints.add("Classes/interfaces: " + metrics.classCount);
            if (metrics.classes.size() <= 5) {
                keyPoints.add("Class names: " + String.join(", ", metrics.classes));
            }
        }
        
        if (metrics.importCount > 0) {
            keyPoints.add("Import statements: " + metrics.importCount);
        }
    }

    private void performEnhancedAiAnalysis(String content, List<CodeChunk> chunks, 
                                          String type, List<String> keyPoints, 
                                          Map<String, Object> meta, CodeMetrics metrics) {
        if (!aiService.isAvailable()) return;
        
        String question = (String) meta.get("_question");
        
        if (question != null && !question.isBlank()) {
            // Question-based analysis with RAG
            String relevantChunks = findRelevantChunks(chunks, question);
            String prompt = buildQuestionPrompt(question, type, relevantChunks, metrics);
            analyzeWithAI(prompt, keyPoints, meta);
        } else {
            // General summary
            String prompt = buildSummaryPrompt(content, type, metrics);
            analyzeWithAI(prompt, keyPoints, meta);
        }
    }

    private String findRelevantChunks(List<CodeChunk> chunks, String question) {
        // Simple relevance: return chunks that contain question keywords
        String[] keywords = question.toLowerCase().split("\\s+");
        
        List<CodeChunk> relevant = chunks.stream()
            .filter(chunk -> {
                String chunkLower = chunk.content.toLowerCase();
                return Arrays.stream(keywords).anyMatch(chunkLower::contains);
            })
            .limit(3)
            .collect(Collectors.toList());
        
        if (relevant.isEmpty()) {
            // Return first few chunks as fallback
            relevant = chunks.stream().limit(3).collect(Collectors.toList());
        }
        
        return relevant.stream()
            .map(c -> c.content)
            .collect(Collectors.joining("\n\n---\n\n"));
    }

    private String buildQuestionPrompt(String question, String type, 
                                      String relevantContent, CodeMetrics metrics) {
        StringBuilder prompt = new StringBuilder();
        
        // Check if question contains persona/role context
        String actualQuestion = question;
        if (question.contains("My role is") || question.contains("persona:")) {
            // Extract the persona part (everything before the actual question)
            String[] questionStarters = {"What ", "How ", "Why ", "When ", "Where ", "Which ", "Can ", "Could ", "Should ", "Is ", "Are ", "Do ", "Does "};
            int questionStartIdx = -1;
            for (String starter : questionStarters) {
                int idx = question.indexOf(starter);
                if (idx > 0 && (questionStartIdx == -1 || idx < questionStartIdx)) {
                    questionStartIdx = idx;
                }
            }
            if (questionStartIdx > 0) {
                String personaContext = question.substring(0, questionStartIdx).trim();
                actualQuestion = question.substring(questionStartIdx).trim();
                prompt.append("USER CONTEXT AND PERSONA:\n")
                      .append(personaContext).append("\n\n")
                      .append("IMPORTANT: Tailor your response to the user's role and expertise level.\n\n");
            }
        }
        
        prompt.append("Answer the following question based on the ").append(type).append(" content.\n\n");
        prompt.append("Question: ").append(actualQuestion).append("\n\n");
        
        if (metrics != null) {
            prompt.append("Code Overview:\n");
            prompt.append("- Functions: ").append(metrics.functionCount).append("\n");
            prompt.append("- Classes: ").append(metrics.classCount).append("\n");
            prompt.append("- Lines: ").append(metrics.totalLines).append("\n\n");
        }
        
        prompt.append("Relevant Code Sections:\n").append(relevantContent);
        
        return truncatePrompt(prompt.toString());
    }

    private String buildSummaryPrompt(String content, String type, CodeMetrics metrics) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Analyze this ").append(type).append(" and provide a concise summary.\n");
        prompt.append("Focus on: purpose, main components, key functionality, and architecture.\n");
        prompt.append("Also provide a 'Refactoring Suggestions' section if you see any obvious improvements or bugs.\n\n");
        
        if (metrics != null) {
            prompt.append("Overview:\n");
            prompt.append("- Functions: ").append(metrics.functionCount).append("\n");
            prompt.append("- Classes: ").append(metrics.classCount).append("\n");
            prompt.append("- Imports: ").append(metrics.importCount).append("\n\n");
        }
        
        prompt.append("Code:\n").append(content);
        
        return truncatePrompt(prompt.toString());
    }

    private void analyzeWithAI(String prompt, List<String> keyPoints, Map<String, Object> meta) {
        String analysis = aiService.analyze(prompt);
        if (analysis != null && !analysis.isBlank()) {
            keyPoints.add("AI Analysis: " + analysis);
            meta.put("ai_summary", analysis);
        }
    }

    private String truncatePrompt(String prompt) {
        if (prompt.length() > 15000) {
            return prompt.substring(0, 15000) + "\n... [content truncated for analysis]";
        }
        return prompt;
    }

    private void populateMetadata(Map<String, Object> meta, CodeMetrics metrics, String ext) {
        meta.put("totalLines", metrics.totalLines);
        meta.put("codeLines", metrics.codeLines);
        meta.put("blankLines", metrics.blankLines);
        meta.put("functions", metrics.functionCount);
        meta.put("classes", metrics.classCount);
        meta.put("imports", metrics.importCount);
        meta.put("language", ext.toUpperCase());
        meta.put("functionNames", metrics.functions);
        meta.put("classNames", metrics.classes);
    }

    private String extractFunctionName(String line, Pattern pattern) {
        Matcher matcher = pattern.matcher(line);
        if (matcher.find() && matcher.groupCount() >= 1) {
            return matcher.group(1);
        }
        return "unknown";
    }

    private String extractClassName(String line, Pattern pattern) {
        Matcher matcher = pattern.matcher(line);
        if (matcher.find() && matcher.groupCount() >= 1) {
            return matcher.group(1);
        }
        return "unknown";
    }

    private int countLines(String text) {
        return text.split("\r?\n").length;
    }

    private LanguageConfig getLanguageConfig(String ext) {
        switch (ext.toLowerCase()) {
            case "java":
                return LanguageConfig.forJava();
            case "py":
                return LanguageConfig.forPython();
            case "js":
            case "ts":
                return LanguageConfig.forJavaScript();
            case "cpp":
            case "cc":
            case "cxx":
                return LanguageConfig.forCpp();
            case "c":
                return LanguageConfig.forC();
            case "cs":
                return LanguageConfig.forCSharp();
            case "go":
                return LanguageConfig.forGo();
            case "rs":
                return LanguageConfig.forRust();
            case "php":
                return LanguageConfig.forPhp();
            case "rb":
                return LanguageConfig.forRuby();
            case "swift":
                return LanguageConfig.forSwift();
            case "kt":
            case "kts":
                return LanguageConfig.forKotlin();
            case "scala":
                return LanguageConfig.forScala();
            case "sh":
            case "bash":
                return LanguageConfig.forShell();
            default:
                return LanguageConfig.forGeneric(ext);
        }
    }

    // Inner classes for data structures
    public static class CodeMetrics {
        public int totalLines = 0;
        public int codeLines = 0;
        public int blankLines = 0;
        public int functionCount = 0;
        public int classCount = 0;
        public int importCount = 0;
        public List<String> functions = new ArrayList<>();
        public List<String> classes = new ArrayList<>();
        public List<String> imports = new ArrayList<>();
    }

    public static class MarkupMetrics {
        public int tagCount = 0;
        public int attributeCount = 0;
        public List<String> mainTags = new ArrayList<>();
    }

    public static class CodeChunk {
        public String content;
        public int startLine;
        public int endLine;
        public int index;
        public Map<String, Object> metadata = new HashMap<>();
    }

    public static class LanguageConfig {
        public String language;
        public String singleLineComment;
        public String multiLineCommentStart;
        public String multiLineCommentEnd;
        public List<Pattern> functionPatterns = new ArrayList<>();
        public List<Pattern> classPatterns = new ArrayList<>();
        public List<Pattern> importPatterns = new ArrayList<>();

        public static LanguageConfig forJava() {
            LanguageConfig config = new LanguageConfig();
            config.language = "Java";
            config.singleLineComment = "//";
            config.multiLineCommentStart = "/*";
            config.multiLineCommentEnd = "*/";
            config.functionPatterns.add(Pattern.compile("(?:public|private|protected|static|final|native|synchronized|abstract|transient)?\\s+[\\w<>\\[\\]]+\\s+([\\w]+)\\s*\\("));
            config.classPatterns.add(Pattern.compile("(?:public|private|protected)?\\s*(?:static)?\\s*(?:final)?\\s*(?:abstract)?\\s*(?:class|interface|enum)\\s+([\\w]+)"));
            config.importPatterns.add(Pattern.compile("^import\\s+[\\w.]+;"));
            return config;
        }

        public static LanguageConfig forPython() {
            LanguageConfig config = new LanguageConfig();
            config.language = "Python";
            config.singleLineComment = "#";
            config.multiLineCommentStart = "\"\"\"";
            config.multiLineCommentEnd = "\"\"\"";
            config.functionPatterns.add(Pattern.compile("def\\s+([\\w]+)\\s*\\("));
            config.classPatterns.add(Pattern.compile("class\\s+([\\w]+)"));
            config.importPatterns.add(Pattern.compile("^(?:import|from)\\s+[\\w.]+"));
            return config;
        }

        public static LanguageConfig forJavaScript() {
            LanguageConfig config = new LanguageConfig();
            config.language = "JavaScript/TypeScript";
            config.singleLineComment = "//";
            config.multiLineCommentStart = "/*";
            config.multiLineCommentEnd = "*/";
            config.functionPatterns.add(Pattern.compile("(?:function|const|let|var)\\s+([\\w]+)\\s*[=:]?\\s*(?:function)?\\s*\\("));
            config.functionPatterns.add(Pattern.compile("([\\w]+)\\s*[=:]\\s*\\([^)]*\\)\\s*=>"));
            config.classPatterns.add(Pattern.compile("class\\s+([\\w]+)"));
            config.importPatterns.add(Pattern.compile("^(?:import|export)\\s+"));
            return config;
        }

        public static LanguageConfig forCpp() {
            LanguageConfig config = new LanguageConfig();
            config.language = "C++";
            config.singleLineComment = "//";
            config.multiLineCommentStart = "/*";
            config.multiLineCommentEnd = "*/";
            config.functionPatterns.add(Pattern.compile("[\\w:<>*&]+\\s+([\\w]+)\\s*\\("));
            config.classPatterns.add(Pattern.compile("(?:class|struct)\\s+([\\w]+)"));
            config.importPatterns.add(Pattern.compile("^#include\\s+[<\"]"));
            return config;
        }

        public static LanguageConfig forC() {
            LanguageConfig config = forCpp();
            config.language = "C";
            return config;
        }

        public static LanguageConfig forCSharp() {
            LanguageConfig config = new LanguageConfig();
            config.language = "C#";
            config.singleLineComment = "//";
            config.multiLineCommentStart = "/*";
            config.multiLineCommentEnd = "*/";
            config.functionPatterns.add(Pattern.compile("(?:public|private|protected|internal)?\\s*(?:static)?\\s*[\\w<>]+\\s+([\\w]+)\\s*\\("));
            config.classPatterns.add(Pattern.compile("(?:public|private|protected|internal)?\\s*(?:class|interface|struct)\\s+([\\w]+)"));
            config.importPatterns.add(Pattern.compile("^using\\s+[\\w.]+;"));
            return config;
        }

        public static LanguageConfig forGo() {
            LanguageConfig config = new LanguageConfig();
            config.language = "Go";
            config.singleLineComment = "//";
            config.multiLineCommentStart = "/*";
            config.multiLineCommentEnd = "*/";
            config.functionPatterns.add(Pattern.compile("func\\s+(?:\\([^)]*\\)\\s+)?([\\w]+)\\s*\\("));
            config.classPatterns.add(Pattern.compile("type\\s+([\\w]+)\\s+(?:struct|interface)"));
            config.importPatterns.add(Pattern.compile("^import\\s+"));
            return config;
        }

        public static LanguageConfig forRust() {
            LanguageConfig config = new LanguageConfig();
            config.language = "Rust";
            config.singleLineComment = "//";
            config.multiLineCommentStart = "/*";
            config.multiLineCommentEnd = "*/";
            config.functionPatterns.add(Pattern.compile("fn\\s+([\\w]+)\\s*\\("));
            config.classPatterns.add(Pattern.compile("(?:struct|trait|enum|impl)\\s+([\\w]+)"));
            config.importPatterns.add(Pattern.compile("^use\\s+[\\w:]+;"));
            return config;
        }

        public static LanguageConfig forPhp() {
            LanguageConfig config = new LanguageConfig();
            config.language = "PHP";
            config.singleLineComment = "//";
            config.multiLineCommentStart = "/*";
            config.multiLineCommentEnd = "*/";
            config.functionPatterns.add(Pattern.compile("function\\s+([\\w]+)\\s*\\("));
            config.classPatterns.add(Pattern.compile("class\\s+([\\w]+)"));
            config.importPatterns.add(Pattern.compile("^(?:use|require|include)"));
            return config;
        }

        public static LanguageConfig forRuby() {
            LanguageConfig config = new LanguageConfig();
            config.language = "Ruby";
            config.singleLineComment = "#";
            config.multiLineCommentStart = "=begin";
            config.multiLineCommentEnd = "=end";
            config.functionPatterns.add(Pattern.compile("def\\s+([\\w]+)"));
            config.classPatterns.add(Pattern.compile("class\\s+([\\w]+)"));
            config.importPatterns.add(Pattern.compile("^require"));
            return config;
        }

        public static LanguageConfig forSwift() {
            LanguageConfig config = new LanguageConfig();
            config.language = "Swift";
            config.singleLineComment = "//";
            config.multiLineCommentStart = "/*";
            config.multiLineCommentEnd = "*/";
            config.functionPatterns.add(Pattern.compile("func\\s+([\\w]+)\\s*\\("));
            config.classPatterns.add(Pattern.compile("(?:class|struct|protocol|enum)\\s+([\\w]+)"));
            config.importPatterns.add(Pattern.compile("^import\\s+[\\w]+"));
            return config;
        }

        public static LanguageConfig forKotlin() {
            LanguageConfig config = new LanguageConfig();
            config.language = "Kotlin";
            config.singleLineComment = "//";
            config.multiLineCommentStart = "/*";
            config.multiLineCommentEnd = "*/";
            config.functionPatterns.add(Pattern.compile("fun\\s+([\\w]+)\\s*\\("));
            config.classPatterns.add(Pattern.compile("(?:class|interface|object|data class)\\s+([\\w]+)"));
            config.importPatterns.add(Pattern.compile("^import\\s+[\\w.]+"));
            return config;
        }

        public static LanguageConfig forScala() {
            LanguageConfig config = new LanguageConfig();
            config.language = "Scala";
            config.singleLineComment = "//";
            config.multiLineCommentStart = "/*";
            config.multiLineCommentEnd = "*/";
            config.functionPatterns.add(Pattern.compile("def\\s+([\\w]+)\\s*[\\[\\(]"));
            config.classPatterns.add(Pattern.compile("(?:class|trait|object|case class)\\s+([\\w]+)"));
            config.importPatterns.add(Pattern.compile("^import\\s+[\\w.]+"));
            return config;
        }

        public static LanguageConfig forShell() {
            LanguageConfig config = new LanguageConfig();
            config.language = "Shell";
            config.singleLineComment = "#";
            config.multiLineCommentStart = null;
            config.multiLineCommentEnd = null;
            config.functionPatterns.add(Pattern.compile("([\\w]+)\\s*\\(\\s*\\)\\s*\\{"));
            config.functionPatterns.add(Pattern.compile("function\\s+([\\w]+)"));
            config.classPatterns.add(Pattern.compile("^")); // Shell doesn't have classes
            config.importPatterns.add(Pattern.compile("^(?:source|\\.)\\s+"));
            return config;
        }

        public static LanguageConfig forGeneric(String ext) {
            LanguageConfig config = new LanguageConfig();
            config.language = ext.toUpperCase();
            config.singleLineComment = "//";
            config.multiLineCommentStart = "/*";
            config.multiLineCommentEnd = "*/";
            config.functionPatterns.add(Pattern.compile("(?:function|def|func|fn|sub|method)\\s+([\\w]+)"));
            config.classPatterns.add(Pattern.compile("(?:class|interface|struct|trait|enum)\\s+([\\w]+)"));
            config.importPatterns.add(Pattern.compile("^(?:import|use|require|include)\\s+"));
            return config;
        }
    }
}