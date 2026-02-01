package dev.nano.sbot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Service for managing Ollama LLM models and dynamic model switching.
 * Provides model discovery, caching, and ChatModel instance management.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class OllamaModelService {

    private static final Logger log = LoggerFactory.getLogger(OllamaModelService.class);

    @Value("${ollama.base-url:http://localhost:11434}")
    private String ollamaBaseUrl;

    @Value("${langchain.timeout:180}")
    private Long timeout;

    private final RestTemplate restTemplate = new RestTemplate();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, ChatModel> modelCache = new ConcurrentHashMap<>();

    /**
     * Fetches available models from local Ollama instance
     */
    public List<String> getAvailableModels() {
        List<String> models = new ArrayList<>();
        try {
            String response = restTemplate.getForObject(ollamaBaseUrl + "/api/tags", String.class);
            JsonNode root = objectMapper.readTree(response);
            JsonNode modelsNode = root.get("models");
            if (modelsNode != null && modelsNode.isArray()) {
                for (JsonNode modelNode : modelsNode) {
                    JsonNode nameNode = modelNode.get("name");
                    if (nameNode != null) {
                        models.add(nameNode.asText());
                    }
                }
            }
        } catch (Exception e) {
            log.error("Failed to fetch models from Ollama: {}", e.getMessage());
        }
        return models;
    }

    /**
     * Gets or creates a ChatModel for the specified model name
     */
    public ChatModel getModel(String modelName) {
        if (modelName == null || modelName.trim().isEmpty()) {
            return null;
        }

        return modelCache.computeIfAbsent(modelName, name -> {
            log.info("Creating new OllamaChatModel instance for model: {}", name);
            return OllamaChatModel.builder()
                    .baseUrl(ollamaBaseUrl)
                    .modelName(name)
                    .timeout(Duration.ofSeconds(timeout))
                    .maxRetries(0)
                    .build();
        });
    }
}
