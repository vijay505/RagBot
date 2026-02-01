package dev.nano.sbot.service;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.nano.sbot.model.KnowledgeBaseAnswerResponse;

/**
 * Service for answering questions using the knowledge base.
 * Performs semantic search and generates AI-powered answers from indexed documents.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class KnowledgeBaseAnswerService {

    private static final String ANSWER_INSTRUCTIONS = "Using only the provided knowledge base context, answer the user's question concisely. "
            + "If the context does not contain the answer, say 'I couldn’t find relevant information for this question in our knowledge base. Please try rephrasing or adding more context (for example, product name/ feature or confluence/gitlab url or adding docs)'";

    private final EmbeddingStoreService embeddingStoreService;
    private final SpringBootAssistant assistant;

    public KnowledgeBaseAnswerService(EmbeddingStoreService embeddingStoreService, SpringBootAssistant assistant) {
        this.embeddingStoreService = embeddingStoreService;
        this.assistant = assistant;
    }

    public KnowledgeBaseAnswerResponse answer(String question, int maxResults, double minScore) {
        if (!StringUtils.hasText(question)) {
            return new KnowledgeBaseAnswerResponse("Please provide a search question.", List.of());
        }

        List<EmbeddingMatch<TextSegment>> matches = embeddingStoreService.searchMatches(question, maxResults, minScore);
        if (matches.isEmpty()) {
            return new KnowledgeBaseAnswerResponse(
                    "I couldn’t find relevant information for this question in our knowledge base. Please try rephrasing or adding more context (for example, product name/ feature or confluence/gitlab url or adding docs)",
                    List.of());
        }

        List<String> snippets = matches.stream()
                .map(match -> String.format("[Score %.3f] %s", match.score(), trim(match.embedded().text())))
                .collect(Collectors.toList());

        StringBuilder prompt = new StringBuilder();
        prompt.append(ANSWER_INSTRUCTIONS).append("\n\n");
        prompt.append("Question: ").append(question).append("\n\nContext:\n");

        int idx = 1;
        for (EmbeddingMatch<TextSegment> match : matches) {
            prompt.append("Snippet ").append(idx++).append(":\n");
            prompt.append(match.embedded().text()).append("\n---\n");
        }

        String answer;
        try {
            answer = assistant.chat(prompt.toString());
        } catch (Exception ex) {
            answer = "Failed to generate answer from LLM: " + ex.getMessage();
        }

        return new KnowledgeBaseAnswerResponse(answer, snippets);
    }

    private String trim(String text) {
        if (text == null) {
            return "";
        }
        if (text.length() <= 400) {
            return text;
        }
        return text.substring(0, 400) + "...";
    }
}
