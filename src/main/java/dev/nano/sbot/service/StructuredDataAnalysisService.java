package dev.nano.sbot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import dev.nano.sbot.service.TextCleaningService.CleaningOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Service for analyzing structured data formats including JSON, YAML, and XML.
 * Performs AI-powered analysis with configurable chunking for large files.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class StructuredDataAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(StructuredDataAnalysisService.class);
    private static final int MAX_CHUNK_SIZE = 4000; // tokens approximation
    private static final int MAX_PROMPT_LENGTH = 12000;

    private final TextCleaningService textCleaningService;
    private final CentralizedAIService aiService;
    private final ObjectMapper jsonMapper;
    private final ObjectMapper yamlMapper;

    public StructuredDataAnalysisService(TextCleaningService textCleaningService, CentralizedAIService aiService) {
        this.textCleaningService = textCleaningService;
        this.aiService = aiService;
        this.jsonMapper = new ObjectMapper();
        this.yamlMapper = new ObjectMapper(new YAMLFactory());
    }

    public void analyzeJson(MultipartFile file, List<String> keyPoints, Map<String, Object> meta) {
        log.info("========== JSON ANALYSIS SERVICE ==========");
        try {
            String content = new String(file.getBytes(), StandardCharsets.UTF_8);
            
            // Step 0: Clean and Redact (Critical for RAG to avoid indexing secrets)
            String cleanedContent = cleanAndRedact(content);

            // Step 1: Validate and parse JSON
            JsonNode rootNode = jsonMapper.readTree(cleanedContent);
            
            // Step 2: Extract structured metadata
            StructuredMetadata metadata = extractJsonMetadata(rootNode, cleanedContent);
            populateMetadata(meta, metadata, "JSON");
            
            // Step 3: Generate key points from structure
            generateKeyPoints(keyPoints, metadata);
            
            // Step 4: Chunk data for RAG pipeline
            List<ContentChunk> chunks = chunkJsonContent(rootNode, metadata);
            meta.put("chunks", chunks);
            meta.put("chunkCount", chunks.size());
            
            // Step 5: Create embeddings-ready text representations
            List<String> embeddingTexts = createEmbeddingTexts(chunks, metadata);
            meta.put("embeddingTexts", embeddingTexts);
            
            // Step 6: AI Analysis with context
            performAiAnalysis(cleanedContent, "JSON", keyPoints, meta, metadata, chunks);

        } catch (Exception e) {
            log.error("Error analyzing JSON file", e);
            keyPoints.add("Failed to analyze JSON file: " + e.getMessage());
        }
    }

    public void analyzeYaml(MultipartFile file, List<String> keyPoints, Map<String, Object> meta) {
        log.info("========== YAML ANALYSIS SERVICE ==========");
        try {
            String content = new String(file.getBytes(), StandardCharsets.UTF_8);
            
            // Step 0: Clean and Redact
            String cleanedContent = cleanAndRedact(content);

            // Step 1: Validate and parse YAML
            JsonNode rootNode = yamlMapper.readTree(cleanedContent);
            
            // Step 2: Extract structured metadata
            StructuredMetadata metadata = extractYamlMetadata(rootNode, cleanedContent);
            populateMetadata(meta, metadata, "YAML");
            
            // Step 3: Generate key points from structure
            generateKeyPoints(keyPoints, metadata);
            
            // Step 4: Chunk data for RAG pipeline
            List<ContentChunk> chunks = chunkYamlContent(rootNode, metadata, cleanedContent);
            meta.put("chunks", chunks);
            meta.put("chunkCount", chunks.size());
            
            // Step 5: Create embeddings-ready text representations
            List<String> embeddingTexts = createEmbeddingTexts(chunks, metadata);
            meta.put("embeddingTexts", embeddingTexts);
            
            // Step 6: AI Analysis with context
            performAiAnalysis(cleanedContent, "YAML", keyPoints, meta, metadata, chunks);

        } catch (Exception e) {
            log.error("Error analyzing YAML file", e);
            keyPoints.add("Failed to analyze YAML file: " + e.getMessage());
        }
    }

    private String cleanAndRedact(String content) {
        // 1. Basic cleaning (fix encoding, etc.)
        CleaningOptions options = CleaningOptions.minimalCleaning();
        String cleaned = textCleaningService.cleanText(content, options);
        
        // 2. Redact Secrets (API Keys, Passwords, etc.)
        // Matches "key": "value" patterns where key suggests a secret
        cleaned = cleaned.replaceAll("(?i)\"(api[_-]?key|secret|token|password|passwd|pwd)\"\\s*:\\s*\"[^\"]+\"", "\"$1\": \"[REDACTED]\"");
        
        // Matches YAML style key: value
        cleaned = cleaned.replaceAll("(?im)^(api[_-]?key|secret|token|password|passwd|pwd)\\s*:\\s*\\S+", "$1: [REDACTED]");
        
        // AWS Keys
        cleaned = cleaned.replaceAll("(?<![A-Z0-9])[A-Z0-9]{20}(?![A-Z0-9])", "[AWS_ACCESS_KEY_REDACTED]");
        
        return cleaned;
    }

    private StructuredMetadata extractJsonMetadata(JsonNode rootNode, String content) {
        StructuredMetadata metadata = new StructuredMetadata();
        
        metadata.format = "JSON";
        metadata.totalLines = content.split("\r?\n").length;
        metadata.totalCharacters = content.length();
        metadata.isArray = rootNode.isArray();
        metadata.isObject = rootNode.isObject();
        
        // Extract schema structure
        extractSchema(rootNode, metadata, "", 0);
        
        // Detect common patterns
        detectJsonPatterns(rootNode, metadata);
        
        return metadata;
    }

    private StructuredMetadata extractYamlMetadata(JsonNode rootNode, String content) {
        StructuredMetadata metadata = new StructuredMetadata();
        
        metadata.format = "YAML";
        metadata.totalLines = content.split("\r?\n").length;
        metadata.totalCharacters = content.length();
        metadata.isArray = rootNode.isArray();
        metadata.isObject = rootNode.isObject();
        
        // Extract schema structure
        extractSchema(rootNode, metadata, "", 0);
        
        // Detect YAML-specific patterns
        detectYamlPatterns(content, metadata);
        
        return metadata;
    }

    private void extractSchema(JsonNode node, StructuredMetadata metadata, String path, int depth) {
        if (depth > 10) return; // Prevent infinite recursion
        
        metadata.maxDepth = Math.max(metadata.maxDepth, depth);
        
        if (node.isObject()) {
            metadata.objectCount++;
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                String fieldPath = path.isEmpty() ? field.getKey() : path + "." + field.getKey();
                metadata.fieldPaths.add(fieldPath);
                metadata.fieldTypes.put(fieldPath, getNodeType(field.getValue()));
                extractSchema(field.getValue(), metadata, fieldPath, depth + 1);
            }
        } else if (node.isArray()) {
            metadata.arrayCount++;
            metadata.totalArrayElements += node.size();
            if (node.size() > 0) {
                extractSchema(node.get(0), metadata, path + "[0]", depth + 1);
            }
        }
    }

    private String getNodeType(JsonNode node) {
        if (node.isObject()) return "object";
        if (node.isArray()) return "array";
        if (node.isTextual()) return "string";
        if (node.isNumber()) return "number";
        if (node.isBoolean()) return "boolean";
        if (node.isNull()) return "null";
        return "unknown";
    }

    private void detectJsonPatterns(JsonNode node, StructuredMetadata metadata) {
        // Detect API response pattern
        if (node.has("status") || node.has("data") || node.has("error")) {
            metadata.detectedPatterns.add("API_RESPONSE");
        }
        
        // Detect configuration pattern
        if (node.has("config") || node.has("settings") || node.has("options")) {
            metadata.detectedPatterns.add("CONFIGURATION");
        }
        
        // Detect data export pattern
        if (node.isArray() && node.size() > 10) {
            metadata.detectedPatterns.add("DATA_EXPORT");
        }
        
        // Detect schema/model definition
        if (node.has("properties") || node.has("schema") || node.has("type")) {
            metadata.detectedPatterns.add("SCHEMA_DEFINITION");
        }
    }

    private void detectYamlPatterns(String content, StructuredMetadata metadata) {
        String lowerContent = content.toLowerCase();
        
        if (lowerContent.contains("apiversion") || lowerContent.contains("kind:")) {
            metadata.detectedPatterns.add("KUBERNETES_MANIFEST");
        }
        if (lowerContent.contains("pipeline") || lowerContent.contains("stages:")) {
            metadata.detectedPatterns.add("CI_CD_CONFIG");
        }
        if (lowerContent.contains("dependencies:") || lowerContent.contains("version:")) {
            metadata.detectedPatterns.add("PACKAGE_CONFIG");
        }
        if (lowerContent.contains("resources:") || lowerContent.contains("outputs:")) {
            metadata.detectedPatterns.add("INFRASTRUCTURE_CONFIG");
        }
    }

    private List<ContentChunk> chunkJsonContent(JsonNode rootNode, StructuredMetadata metadata) {
        List<ContentChunk> chunks = new ArrayList<>();
        
        if (rootNode.isArray()) {
            // Chunk arrays by items
            for (int i = 0; i < rootNode.size(); i++) {
                JsonNode item = rootNode.get(i);
                String itemJson = item.toPrettyString();
                
                if (itemJson.length() > MAX_CHUNK_SIZE) {
                    // Further split large items
                    chunks.addAll(splitLargeObject(item, "item[" + i + "]"));
                } else {
                    chunks.add(new ContentChunk(
                        "item[" + i + "]",
                        itemJson,
                        "array_item",
                        Map.of("index", i, "type", getNodeType(item))
                    ));
                }
            }
        } else if (rootNode.isObject()) {
            // Chunk objects by top-level keys
            Iterator<Map.Entry<String, JsonNode>> fields = rootNode.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                String fieldJson = field.getValue().toPrettyString();
                
                if (fieldJson.length() > MAX_CHUNK_SIZE) {
                    chunks.addAll(splitLargeObject(field.getValue(), field.getKey()));
                } else {
                    chunks.add(new ContentChunk(
                        field.getKey(),
                        fieldJson,
                        "object_field",
                        Map.of("key", field.getKey(), "type", getNodeType(field.getValue()))
                    ));
                }
            }
        }
        
        return chunks;
    }

    private List<ContentChunk> chunkYamlContent(JsonNode rootNode, StructuredMetadata metadata, String originalContent) {
        // For YAML, preserve the original format where possible
        List<ContentChunk> chunks = new ArrayList<>();
        String[] lines = originalContent.split("\r?\n");
        
        if (metadata.detectedPatterns.contains("KUBERNETES_MANIFEST")) {
            // Chunk by resource documents (separated by ---)
            chunks.addAll(chunkByYamlDocuments(originalContent));
        } else {
            // Use similar logic to JSON but preserve YAML format
            chunks.addAll(chunkJsonContent(rootNode, metadata));
        }
        
        return chunks;
    }

    private List<ContentChunk> chunkByYamlDocuments(String content) {
        List<ContentChunk> chunks = new ArrayList<>();
        String[] documents = content.split("---");
        
        for (int i = 0; i < documents.length; i++) {
            String doc = documents[i].trim();
            if (!doc.isEmpty()) {
                chunks.add(new ContentChunk(
                    "document[" + i + "]",
                    doc,
                    "yaml_document",
                    Map.of("index", i)
                ));
            }
        }
        
        return chunks;
    }

    private List<ContentChunk> splitLargeObject(JsonNode node, String path) {
        List<ContentChunk> chunks = new ArrayList<>();
        
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                chunks.add(new ContentChunk(
                    path + "." + field.getKey(),
                    field.getValue().toPrettyString(),
                    "nested_field",
                    Map.of("parentPath", path, "key", field.getKey())
                ));
            }
        } else {
            // Split by character limit
            String content = node.toPrettyString();
            int parts = (int) Math.ceil(content.length() / (double) MAX_CHUNK_SIZE);
            for (int i = 0; i < parts; i++) {
                int start = i * MAX_CHUNK_SIZE;
                int end = Math.min((i + 1) * MAX_CHUNK_SIZE, content.length());
                chunks.add(new ContentChunk(
                    path + "[part_" + i + "]",
                    content.substring(start, end),
                    "large_content_split",
                    Map.of("part", i, "totalParts", parts)
                ));
            }
        }
        
        return chunks;
    }

    private List<String> createEmbeddingTexts(List<ContentChunk> chunks, StructuredMetadata metadata) {
        // Create semantic text representations for embedding generation
        return chunks.stream()
            .map(chunk -> {
                StringBuilder text = new StringBuilder();
                text.append("Document Type: ").append(metadata.format).append("\n");
                text.append("Section: ").append(chunk.path).append("\n");
                if (!metadata.detectedPatterns.isEmpty()) {
                    text.append("Context: ").append(String.join(", ", metadata.detectedPatterns)).append("\n");
                }
                text.append("Content:\n").append(chunk.content);
                return text.toString();
            })
            .collect(Collectors.toList());
    }

    private void populateMetadata(Map<String, Object> meta, StructuredMetadata metadata, String format) {
        meta.put("format", format);
        meta.put("totalLines", metadata.totalLines);
        meta.put("totalCharacters", metadata.totalCharacters);
        meta.put("objects", metadata.objectCount);
        meta.put("arrays", metadata.arrayCount);
        meta.put("maxDepth", metadata.maxDepth);
        meta.put("totalFields", metadata.fieldPaths.size());
        meta.put("detectedPatterns", metadata.detectedPatterns);
        meta.put("schema", metadata.fieldTypes);
    }

    private void generateKeyPoints(List<String> keyPoints, StructuredMetadata metadata) {
        keyPoints.add(metadata.format + " document with " + metadata.totalLines + " lines");
        keyPoints.add("Contains " + metadata.objectCount + " objects and " + metadata.arrayCount + " arrays");
        keyPoints.add("Maximum nesting depth: " + metadata.maxDepth);
        keyPoints.add("Total unique fields: " + metadata.fieldPaths.size());
        
        if (!metadata.detectedPatterns.isEmpty()) {
            keyPoints.add("Detected patterns: " + String.join(", ", metadata.detectedPatterns));
        }
    }

    private void performAiAnalysis(String content, String type, List<String> keyPoints, 
                                   Map<String, Object> meta, StructuredMetadata metadata,
                                   List<ContentChunk> chunks) {
        if (!aiService.isAvailable()) {
            return;
        }

        String question = (String) meta.get("_question");
        String prompt;
        
        // Build context-aware prompt
        StringBuilder contextBuilder = new StringBuilder();
        contextBuilder.append("Document Type: ").append(type).append("\n");
        contextBuilder.append("Structure: ").append(metadata.objectCount).append(" objects, ")
                     .append(metadata.arrayCount).append(" arrays, ")
                     .append("depth ").append(metadata.maxDepth).append("\n");
        
        if (!metadata.detectedPatterns.isEmpty()) {
            contextBuilder.append("Detected Patterns: ")
                         .append(String.join(", ", metadata.detectedPatterns)).append("\n");
        }
        
        contextBuilder.append("\nTop-level fields: ")
                     .append(metadata.fieldPaths.stream()
                             .filter(p -> !p.contains("."))
                             .limit(10)
                             .collect(Collectors.joining(", ")))
                     .append("\n\n");
        
        if (question != null && !question.isBlank()) {
            // Check if question contains persona/role context
            String personaContext = "";
            String actualQuestion = question;
            
            if (question.contains("My role is") || question.contains("persona:")) {
                String[] questionStarters = {"What ", "How ", "Why ", "When ", "Where ", "Which ", "Can ", "Could ", "Should ", "Is ", "Are ", "Do ", "Does "};
                int questionStartIdx = -1;
                for (String starter : questionStarters) {
                    int idx = question.indexOf(starter);
                    if (idx > 0 && (questionStartIdx == -1 || idx < questionStartIdx)) {
                        questionStartIdx = idx;
                    }
                }
                if (questionStartIdx > 0) {
                    personaContext = question.substring(0, questionStartIdx).trim();
                    actualQuestion = question.substring(questionStartIdx).trim();
                }
            }
            
            StringBuilder promptBuilder = new StringBuilder();
            if (!personaContext.isEmpty()) {
                promptBuilder.append("USER CONTEXT AND PERSONA:\n")
                            .append(personaContext).append("\n\n")
                            .append("IMPORTANT: Tailor your response to the user's role and expertise level.\n\n");
            }
            promptBuilder.append("Context:\n").append(contextBuilder)
                        .append("Question: ").append(actualQuestion).append("\n\n")
                        .append("Answer based on this ").append(type).append(" content:\n").append(content);
            prompt = promptBuilder.toString();
        } else {
            prompt = "Context:\n" + contextBuilder +
                     "Provide a concise summary of this " + type + " document's purpose and contents:\n" + content;
        }
        
        // Truncate intelligently - keep metadata and first chunk
        if (prompt.length() > MAX_PROMPT_LENGTH) {
            String truncatedContent = chunks.isEmpty() ? 
                content.substring(0, Math.min(8000, content.length())) :
                chunks.get(0).content;
            
            prompt = prompt.substring(0, prompt.indexOf(content)) + 
                     truncatedContent + "\n... [showing first section of " + chunks.size() + " total sections]";
        }
        
        String analysis = aiService.analyze(prompt);
        if (analysis != null) {
            keyPoints.add("AI Analysis: " + analysis);
            meta.put("ai_summary", analysis);
        }
    }

    // Helper classes for structured data
    static class StructuredMetadata {
        String format;
        int totalLines;
        int totalCharacters;
        int objectCount = 0;
        int arrayCount = 0;
        int totalArrayElements = 0;
        int maxDepth = 0;
        boolean isArray = false;
        boolean isObject = false;
        Set<String> fieldPaths = new HashSet<>();
        Map<String, String> fieldTypes = new HashMap<>();
        Set<String> detectedPatterns = new HashSet<>();
    }

    static class ContentChunk {
        String path;
        String content;
        String chunkType;
        Map<String, Object> chunkMetadata;

        public ContentChunk(String path, String content, String chunkType, Map<String, Object> chunkMetadata) {
            this.path = path;
            this.content = content;
            this.chunkType = chunkType;
            this.chunkMetadata = chunkMetadata;
        }

        public String getPath() { return path; }
        public String getContent() { return content; }
        public String getChunkType() { return chunkType; }
        public Map<String, Object> getChunkMetadata() { return chunkMetadata; }
    }
}