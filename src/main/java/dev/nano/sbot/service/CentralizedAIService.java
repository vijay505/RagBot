package dev.nano.sbot.service;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import dev.langchain4j.model.chat.ChatModel;

/**
 * Centralized AI Service for all document analysis operations.
 * Uses the in-house Ollama model for AI-powered analysis instead of external APIs.
 * Supports role-based personas via DynamicPersonaService.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class CentralizedAIService {

    private static final Logger log = LoggerFactory.getLogger(CentralizedAIService.class);

    private final ChatModel chatModel;
    private final DynamicPersonaService dynamicPersonaService;
    private final OllamaModelService ollamaModelService;

    public CentralizedAIService(ChatModel chatModel, DynamicPersonaService dynamicPersonaService,
            OllamaModelService ollamaModelService) {
        this.chatModel = chatModel;
        this.dynamicPersonaService = dynamicPersonaService;
        this.ollamaModelService = ollamaModelService;
        log.info("CentralizedAIService initialized with in-house model and dynamic model support");
    }

    /**
     * Check if AI service is available
     */
    public boolean isAvailable() {
        return chatModel != null;
    }

    /**
     * Analyze content with AI using the in-house model (no persona)
     * 
     * @param prompt The analysis prompt
     * @return AI-generated analysis, or null if unavailable/failed
     */
    public String analyze(String prompt) {
        return analyze(prompt, null, null);
    }

    /**
     * Analyze content with AI using role-based persona and specific model
     * 
     * @param prompt   The analysis prompt
     * @param username The username for persona lookup (can be null)
     * @param modelId  The model identifier (optional)
     * @return AI-generated analysis, or null if unavailable/failed
     */
    public String analyze(String prompt, String username, String modelId) {
        if (!isAvailable()) {
            log.debug("AI model not available");
            return null;
        }

        try {
            log.debug("Sending prompt to AI model (length: {} chars, user: {})", prompt.length(), username);

            String content;
            ChatModel modelToUse = (modelId != null) ? ollamaModelService.getModel(modelId) : chatModel;

            if (modelToUse == null) {
                log.warn("Requested model '{}' not available, falling back to default", modelId);
                modelToUse = chatModel;
            }

            if (username != null && !username.isBlank()) {
                // Use persona-aware chat
                log.info("Using role-based persona for user: {} with model: {}", username,
                        modelId != null ? modelId : "default");
                content = dynamicPersonaService.chatWithPersona(prompt, username, modelToUse);
            } else {
                // Use default chat without persona
                content = modelToUse.chat(prompt);
            }

            log.debug("Received AI response (length: {} chars)", content != null ? content.length() : 0);
            return content;
        } catch (Exception e) {
            log.warn("AI analysis failed, falling back to rule-based: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Analyze content with AI and truncate input if too long
     * 
     * @param prompt           The analysis prompt
     * @param content          The content to analyze (will be truncated if needed)
     * @param maxContentLength Maximum content length before truncation
     * @return AI-generated analysis, or null if unavailable/failed
     */
    public String analyzeWithTruncation(String prompt, String content, int maxContentLength) {
        return analyzeWithTruncation(prompt, content, maxContentLength, null);
    }

    /**
     * Analyze content with AI, truncation, and role-based persona
     */
    public String analyzeWithTruncation(String prompt, String content, int maxContentLength, String username) {
        return analyzeWithTruncation(prompt, content, maxContentLength, username, null);
    }

    /**
     * Analyze content with AI, truncation, role-based persona, and specific model
     */
    public String analyzeWithTruncation(String prompt, String content, int maxContentLength, String username,
            String modelId) {
        String truncated = content.length() > maxContentLength
                ? content.substring(0, maxContentLength)
                : content;

        String fullPrompt = prompt + "\n\n" + truncated;
        return analyze(fullPrompt, username, modelId);
    }

    /**
     * Attempts to perform AI analysis and, if successful, adds the result to
     * keyPoints and meta.
     *
     * @param prompt    The analysis prompt
     * @param keyPoints List to add the AI analysis to (if successful)
     * @param meta      Map to store AI-related metadata (if successful)
     * @return true if AI analysis was successful and added, false otherwise (falls
     *         back silently to rule-based)
     */
    public boolean analyzeWithAI(String prompt, List<String> keyPoints, Map<String, Object> meta) {
        // Extract username from meta if available
        String username = meta != null ? (String) meta.get("_username") : null;
        return analyzeWithAI(prompt, keyPoints, meta, username);
    }

    /**
     * Attempts to perform AI analysis with role-based persona
     */
    public boolean analyzeWithAI(String prompt, List<String> keyPoints, Map<String, Object> meta, String username) {
        try {
            String analysis = analyze(prompt, username, null);

            if (analysis != null && !analysis.isEmpty()) {
                keyPoints.add(analysis);
                meta.put("aiAnalysis", analysis);
                meta.put("ai_summary", analysis); // Required for DocumentAnalysisService to use as summary
                meta.put("aiAnalyzed", true);
                if (username != null && !username.isBlank()) {
                    meta.put("personaUsed", true);
                }
                return true;
            }
        } catch (Exception e) {
            // Log for debugging/monitoring - AI failures are common (e.g., Ollama down,
            // timeout, malformed response)
            // We silently fall back to rule-based analysis as per original intent
            log.warn("AI analysis failed for prompt (length: {} chars): {}",
                    prompt != null ? prompt.length() : 0, e.getMessage(), e);
        }

        return false;
    }

}