package dev.nano.sbot.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.nano.sbot.constant.Constants;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Retrieval-Augmented Generation (RAG) service for AI-powered responses.
 * Combines document retrieval with LLM generation for context-aware answers.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class RAGService {

	private final SpringBootAssistant assistant;
	private final CentralizedAIService centralizedAIService;
	private final ConversationMemoryService conversationMemoryService;
	private final DynamicPersonaService dynamicPersonaService;
	private final TextCleaningService textCleaningService;
	private final EmbeddingStoreService embeddingStoreService;
	private final OllamaModelService ollamaModelService;
	private static final Logger log = LoggerFactory.getLogger(RAGService.class);

	public RAGService(SpringBootAssistant assistant, CentralizedAIService centralizedAIService,
			ConversationMemoryService conversationMemoryService, DynamicPersonaService dynamicPersonaService,
			TextCleaningService textCleaningService, EmbeddingStoreService embeddingStoreService,
			OllamaModelService ollamaModelService) {
		super();
		this.assistant = assistant;
		this.centralizedAIService = centralizedAIService;
		this.conversationMemoryService = conversationMemoryService;
		this.dynamicPersonaService = dynamicPersonaService;
		this.textCleaningService = textCleaningService;
		this.embeddingStoreService = embeddingStoreService;
		this.ollamaModelService = ollamaModelService;
	}

	/**
	 * Ask a question using conversationId for context tracking (preferred method).
	 * ConversationId is stable across restarts.
	 * 
	 * @param question       The user's question
	 * @param username       Optional username for persona
	 * @param conversationId The database conversation ID (null for new
	 *                       conversation)
	 * @return ChatResponse containing answer and conversationId
	 */
	public dev.nano.sbot.dto.ChatResponse askQuestionWithConversationId(String question, String username,
			Long conversationId) {
		return askQuestionWithConversationId(question, username, conversationId, null);
	}

	public dev.nano.sbot.dto.ChatResponse askQuestionWithConversationId(String question, String username,
			Long conversationId, String modelId) {
		if (username != null && !username.isEmpty()) {
			log.info("User '{}' asking question with conversationId: {} using model: {}", username, conversationId,
					modelId != null ? modelId : "default");
		}
		return askQuestionInternalWithConversationId(question, username, conversationId, modelId);
	}

	/**
	 * Internal implementation using conversationId for tracking (preferred over
	 * sessionId). Returns ChatResponse with the answer and conversationId for
	 * client to store.
	 */
	private dev.nano.sbot.dto.ChatResponse askQuestionInternalWithConversationId(String rawQuestion, String username,
			Long conversationId, String modelId) {
		// Clean the user's question
		String question = textCleaningService.cleanText(rawQuestion,
				TextCleaningService.CleaningOptions.minimalCleaning());

		log.info("\n");
		log.info("=================================================================");
		log.info("         SBOT SERVICE - REQUEST (ConversationId)                 ");
		log.info("=================================================================");
		log.info("Conversation ID: {}", conversationId);
		log.info("Username: {}", username);

		// OPTIMIZATION 1: Early Greeting Check to bypass DB/RAG for simple cases
		if (isGreeting(question)) {
			log.info("--- GREETING DETECTED (Early Check) ---");
			String answer = getGreetingResponse(question);

			// Async logging for greetings
			CompletableFuture.runAsync(() -> {
				Long id = conversationMemoryService.addUserMessageByConversationId(conversationId, username, question);
				conversationMemoryService.addAssistantMessageByConversationId(id, answer);
			});

			// Return immediately - if conversationId was null, we return null in response
			// The client handles null conversationId by updating from future requests logic
			// or we accept it's stateless here
			// But to be safe, if we have passed in null, we should probably blocking-wait
			// or standard-wait if user expects an ID.
			// For now, let's keep it safe: just grab the ID if null.
			Long responseId = conversationId;
			if (responseId == null) {
				// Fallback to sync for new conv to ensure we return an ID
				responseId = conversationMemoryService.addUserMessageByConversationId(conversationId, username,
						question);
				conversationMemoryService.addAssistantMessageByConversationId(responseId, answer);
			}

			return new dev.nano.sbot.dto.ChatResponse(answer, responseId);
		}

		// OPTIMIZATION 1.5: General Knowledge Fast-Path
		// Skip RAG for factual questions that don't need domain context
		if (isGeneralKnowledgeQuestion(question)) {
			log.info("--- GENERAL KNOWLEDGE QUESTION DETECTED (Fast-Path) ---");
			dev.nano.sbot.dto.ChatResponse fastResponse = answerGeneralKnowledge(question, username, conversationId);
			if (fastResponse != null) {
				return fastResponse;
			}
			// Fall through to normal RAG pipeline on error
			log.info("Fast-path failed, falling back to RAG pipeline");
		}

		// OPTIMIZATION 2: Optimistic Vector Search (Parallel Start)
		// Start searching with the original question immediately
		CompletableFuture<List<EmbeddingMatch<TextSegment>>> optimisticSearchFuture = CompletableFuture
				.supplyAsync(() -> {
					log.info("Starting optimistic search for: {}", question);
					return embeddingStoreService.searchMatches(question, 5, 0.6);
				});

		// OPTIMIZATION 3: Parallel Database Operations
		CompletableFuture<Long> conversationIdFuture;
		CompletableFuture<String> contextFuture;

		if (conversationId != null) {
			// Existing conversation: Save user message and fetch context in parallel
			conversationIdFuture = CompletableFuture.supplyAsync(() -> {
				return conversationMemoryService.addUserMessageByConversationId(conversationId, username, question);
			});
			contextFuture = CompletableFuture.supplyAsync(() -> {
				return conversationMemoryService.getConversationContextByConversationId(conversationId);
			});
		} else {
			// New conversation: Must be sequential to create the ID first
			log.info("New conversation - executing sequentially");
			Long newId = conversationMemoryService.addUserMessageByConversationId(null, username, question);
			conversationIdFuture = CompletableFuture.completedFuture(newId);
			contextFuture = CompletableFuture.completedFuture(null);
		}

		try {
			// Wait for critical data (ID and Context)
			Long activeConversationId = conversationIdFuture.join();
			String context = contextFuture.join();
			log.info("Active conversation ID: {}", activeConversationId);

			// Check conversation limits (Sync check since we need the ID)
			if (conversationMemoryService.isConversationLimitReachedById(activeConversationId)) {
				log.info("Conversation limit reached");
				String limitMessage = "**Conversation limit reached**\n\n"
						+ "You've reached the maximum number of messages for this conversation.\n\n"
						+ "**To continue chatting:**\n" + "- Click 'New Chat' to start a fresh conversation\n"
						+ "- Your previous conversations are saved in chat history";
				conversationMemoryService.addAssistantMessageByConversationId(activeConversationId, limitMessage);
				return new dev.nano.sbot.dto.ChatResponse(limitMessage, activeConversationId);
			}

			// Determine if we need to rewrite
			String enhancedQuestion = question;
			boolean usedRewrite = false;

			if (context != null && !context.trim().isEmpty()) {
				// Try to rewrite query
				String rewrittenQuery = rewriteQueryForRAG(context, question);
				if (rewrittenQuery != null && !rewrittenQuery.trim().isEmpty() && !rewrittenQuery.equals(question)) {
					enhancedQuestion = rewrittenQuery;
					usedRewrite = true;
					log.info("| Query rewritten: {}", rewrittenQuery);
				}
			}

			// Retrieve matches
			List<EmbeddingMatch<TextSegment>> matches;

			if (usedRewrite) {
				// If we rewrote, we should search with the rewritten query
				// But we can check if optimistic results are good enough or merge them
				log.info("Executing search with rewritten query");
				List<EmbeddingMatch<TextSegment>> rewrittenMatches = embeddingStoreService
						.searchMatches(enhancedQuestion, 5, 0.6);

				// Merge strategies could be complex, for now let's trust the rewritten one more
				// if it yields results
				// Or simply combine them. Let's use rewritten results as primary source of
				// truth for context.
				matches = rewrittenMatches;

				// If rewritten found nothing, fallback to optimistic
				if (matches.isEmpty()) {
					log.info("Rewritten query returned no results, falling back to optimistic search");
					matches = optimisticSearchFuture.join();
				}
			} else {
				// Use optimistic results
				matches = optimisticSearchFuture.join();
			}

			// Check if this is a GitLab MR follow-up question that should use conversation
			// context
			// instead of KB matches (KB matches are often irrelevant to specific MR
			// questions)
			boolean isGitLabMRContext = context != null && (context.contains("Merge Request")
					|| context.contains("merge_requests") || context.contains("MR #") || context.contains("GitLab"));
			boolean questionAboutMR = question.toLowerCase().contains("mr")
					|| question.toLowerCase().contains("merge request") || question.toLowerCase().contains("test case")
					|| question.toLowerCase().contains("suggestion") || question.toLowerCase().contains("fix");

			// Calculate average match score to detect low-relevance KB results
			double avgScore = matches.isEmpty() ? 0
					: matches.stream().mapToDouble(EmbeddingMatch::score).average().orElse(0);
			double maxScore = matches.isEmpty() ? 0
					: matches.stream().mapToDouble(EmbeddingMatch::score).max().orElse(0);

			log.info("RAG search results: {} matches, avgScore={:.3f}, maxScore={:.3f}", matches.size(), avgScore,
					maxScore);

			// Prefer conversation context over KB for GitLab MR follow-ups when KB results
			// are weak
			if (isGitLabMRContext && questionAboutMR && context.length() > 200) {
				// If KB results exist but are low relevance, prefer conversation context
				if (matches.isEmpty() || maxScore < 0.75) {
					log.info(
							"GitLab MR follow-up detected with weak KB matches (maxScore={}). Using conversation context.",
							maxScore);
					return answerFromConversationContext(context, question, username, modelId, activeConversationId);
				}
			}

			if (matches.isEmpty()) {
				// No KB matches found - check if we have conversation context to answer from
				if (context != null && !context.trim().isEmpty() && context.length() > 100) {
					log.info("No KB matches, but conversation context exists. Using context-based answer.");
					return answerFromConversationContext(context, question, username, modelId, activeConversationId);
				}

				// No KB matches AND no useful conversation context - return generic message
				log.info("No KB matches and no useful conversation context. Returning fallback message.");
				String fallbackMsg = "I couldn't find relevant information for this question in our knowledge base. Please try rephrasing or adding more context (for example, product name/ feature or confluence/gitlab url or adding docs)";
				conversationMemoryService.addAssistantMessageByConversationId(activeConversationId, fallbackMsg);
				return new dev.nano.sbot.dto.ChatResponse(fallbackMsg, activeConversationId);
			}

			// Build context from retrieved documents - natural format without numbering
			StringBuilder ragContext = new StringBuilder();
			ragContext.append("Use the following information to answer the user's question:\n\n");

			for (int i = 0; i < matches.size(); i++) {
				EmbeddingMatch<TextSegment> match = matches.get(i);
				String text = match.embedded().text();
				// Simply append the content without document labels
				// This prevents the LLM from saying "According to Document 1..."
				ragContext.append(text).append("\n\n");
			}
			ragContext.append("---\n\n");
			ragContext.append("IMPORTANT: Answer the question directly based on the information above. ");
			ragContext.append("Do NOT reference 'Document 1', 'Document 2', etc. in your response. ");
			ragContext.append("Just provide a clear, helpful answer.\n\n");
			ragContext.append("Question: ").append(enhancedQuestion);

			String promptWithContext = ragContext.toString();

			// Generation
			long responseStart = System.currentTimeMillis();
			String answer;

			ChatModel modelToUse = (modelId != null) ? ollamaModelService.getModel(modelId) : null;

			if (username != null && !username.isEmpty()) {
				answer = dynamicPersonaService.chatWithPersona(promptWithContext, username, modelToUse);
			} else {
				if (modelToUse != null) {
					answer = modelToUse.chat(promptWithContext);
				} else {
					answer = assistant.chat(promptWithContext);
				}
			}
			long responseDuration = System.currentTimeMillis() - responseStart;
			log.info("Response generated in {} ms", responseDuration);

			// Async Save Assistant Message
			// We fire and forget here (or join if we want strict consistency) - let's join
			// to be safe but it happens AFTER generation
			CompletableFuture.runAsync(() -> {
				conversationMemoryService.addAssistantMessageByConversationId(activeConversationId, answer);
			});

			return new dev.nano.sbot.dto.ChatResponse(answer, activeConversationId);

		} catch (Exception e) {
			log.error("Error in RAG pipeline", e);
			throw new RuntimeException(e);
		}
	}

	/**
	 * Generate answer using conversation context (for GitLab MR follow-ups, etc.)
	 * when KB search doesn't have relevant results.
	 */
	private dev.nano.sbot.dto.ChatResponse answerFromConversationContext(String context, String question,
			String username, String modelId, Long conversationId) {

		log.info("Answering from conversation context ({} chars)", context.length());

		// Build prompt using conversation context
		String contextPrompt = String.format(
				"You are answering a follow-up question. The answer is in the conversation history below.\n\n"
						+ "**CRITICAL INSTRUCTIONS:**\n"
						+ "1. The conversation contains a GitLab MR review, Confluence page summary, or previous discussion\n"
						+ "2. Extract and provide the SPECIFIC information the user is asking about\n"
						+ "3. If asking for test cases, generate relevant test cases based on the MR changes described\n"
						+ "4. If asking for suggestions/fixes, extract them from the review comments\n"
						+ "5. Be specific and reference the actual content from the conversation\n"
						+ "6. DO NOT say you cannot find information - the answer IS in the conversation history\n\n"
						+ "---\nConversation History:\n%s\n---\n\nUser's Question: %s\n\nProvide a helpful, specific answer:",
				context, question);

		// Generate answer from context
		long responseStart = System.currentTimeMillis();
		String answer;
		ChatModel modelToUse = (modelId != null) ? ollamaModelService.getModel(modelId) : null;

		if (username != null && !username.isEmpty()) {
			answer = dynamicPersonaService.chatWithPersona(contextPrompt, username, modelToUse);
		} else {
			if (modelToUse != null) {
				answer = modelToUse.chat(contextPrompt);
			} else {
				answer = assistant.chat(contextPrompt);
			}
		}

		log.info("Context-based response generated in {} ms", System.currentTimeMillis() - responseStart);

		// Save and return
		final String finalAnswer = answer;
		CompletableFuture.runAsync(() -> {
			conversationMemoryService.addAssistantMessageByConversationId(conversationId, finalAnswer);
		});

		return new dev.nano.sbot.dto.ChatResponse(answer, conversationId);
	}

	/**
	 * Rewrite a follow-up question to be standalone for better vector search
	 */
	private String rewriteQueryForRAG(String conversationContext, String followUpQuestion) {
		try {
			String prompt = String.format(Constants.QUERY_REWRITE_PROMPT, conversationContext, followUpQuestion);

			// Use a shorter prompt to avoid context overflow
			if (prompt.length() > 8000) {
				// Truncate conversation context but keep the follow-up question
				String truncatedContext = conversationContext.length() > 4000
						? conversationContext.substring(conversationContext.length() - 4000)
						: conversationContext;
				prompt = String.format(Constants.QUERY_REWRITE_PROMPT, truncatedContext, followUpQuestion);
			}

			String rewritten = centralizedAIService.analyze(prompt);

			// Clean up the response (sometimes LLM adds extra text)
			if (rewritten != null) {
				rewritten = rewritten.trim();
				// Remove common prefixes (case insensitive)
				rewritten = rewritten.replaceAll("(?i)^\\*\\*?Standalone Question:?\\*\\*?\\s*", "");
				rewritten = rewritten.replaceAll(
						"(?i)^(Standalone Question:|Question:|Rewritten:|Here's the standalone version:|The standalone question is:)\\s*",
						"");
				rewritten = rewritten.replaceAll("^[\"']|[\"']$", ""); // Remove quotes
				rewritten = rewritten.trim();
			}

			return rewritten;
		} catch (Exception e) {
			log.warn("Failed to rewrite query, using original: {}", e.getMessage());
			return null; // Will trigger fallback
		}
	}

	/**
	 * Check if the input is a greeting or small talk that doesn't need RAG
	 */
	private boolean isGreeting(String input) {
		if (input == null || input.isBlank()) {
			return false;
		}

		// 1. Full Normalization (Case, Space, and Punctuation removal)
		String clean = input.toLowerCase().trim().replaceAll("[\\?\\!\\.\\,]+$", "");

		// 2. Your patterns (Expanded)
		String[] greetingPatterns = { "hello", "hi", "hey", "howdy", "greetings", "yo", "sup", "how are you", "how r u",
				"how ru", "what's up", "whats up", "good morning", "good afternoon", "good evening", "thanks",
				"thank you", "thx", "ty", "bye", "test" };

		// 3. Check for exact matches in your list
		for (String pattern : greetingPatterns) {
			if (clean.equals(pattern)) {
				return true;
			}
		}

		// 4. Heuristic for noise (short junk that isn't a known question)
		if (clean.length() < 15 && clean.split("\\s+").length <= 2 && !clean.contains("what") && !clean.contains("how")
				&& !clean.contains("why") && !clean.contains("where")) {
			return true;
		}

		return false;
	}

	/**
	 * Get an instant greeting response without calling LLM
	 */
	private String getGreetingResponse(String input) {
		String normalized = input.toLowerCase().trim();

		if (normalized.contains("thank") || normalized.equals("ty") || normalized.equals("thx")) {
			return "You're welcome! Let me know if you have any other questions about your documents.";
		}

		if (normalized.contains("bye") || normalized.contains("goodbye") || normalized.equals("cya")) {
			return "Goodbye! Feel free to come back anytime you need help with your documents.";
		}

		if (normalized.equals("test") || normalized.equals("testing") || normalized.equals("ping")) {
			return "I'm here and ready to help! You can ask me questions about your uploaded documents.";
		}

		if (normalized.contains("how are you") || normalized.contains("how r u")) {
			return "I'm doing great, thank you for asking! How can I help you with your documents today?";
		}

		if (normalized.equals("help")) {
			return "I'm here to help! You can:\n"
					+ "- **Upload documents** (PDF, Word, Excel, etc.) and ask questions about them\n"
					+ "- **Paste Confluence URLs** to analyze pages\n"
					+ "- **Ask questions** about any uploaded content\n\n" + "What would you like to do?";
		}

		// Default greeting response
		return "Hello! I'm your document assistant. I can help you understand and analyze your documents.\n\n"
				+ "**How to get started:**\n" + "- Upload a document using the upload button\n"
				+ "- Or paste a Confluence page URL\n" + "- Then ask me any questions about the content!\n\n"
				+ "How can I help you today?";
	}

	/**
	 * Detect general knowledge questions that don't need RAG or domain context.
	 * These are factual questions that any LLM can answer directly.
	 */
	private boolean isGeneralKnowledgeQuestion(String question) {
		if (question == null || question.isBlank()) {
			return false;
		}

		String q = question.toLowerCase().trim();

		// Keywords that indicate domain-specific questions (NOT general knowledge)
		String[] domainKeywords = { "confluence", "gitlab", "merge request", "mr", "commit", "jira", "ticket",
				"document", "file", "upload", "page", "kb", "knowledge base", "code", "review", "error", "log", "bug",
				"issue", "feature", "project", "repository", "repo", "branch", "pipeline", "deploy", "our", "my", "we",
				"team", "company", "internal" };

		for (String keyword : domainKeywords) {
			if (q.contains(keyword)) {
				return false; // Likely domain-specific, needs RAG
			}
		}

		// Patterns that indicate general knowledge questions
		String[] generalPatterns = { "what is the capital", "what is capital", "who is the", "who was the", "when was",
				"when did", "where is", "how many", "how much", "define ", "meaning of", "what does .* mean",
				"explain what is", "tell me about", "what are the", "list of", "name the", "population of",
				"currency of", "president of", "prime minister of", "largest", "smallest", "tallest", "fastest",
				"oldest", "newest", "distance between", "convert .* to", "calculate", "translate" };

		for (String pattern : generalPatterns) {
			if (q.matches(".*" + pattern + ".*")) {
				return true;
			}
		}

		// Heuristic: Short factual questions starting with question words
		// that don't reference any internal/domain context
		if (q.length() < 100 && (q.startsWith("what is") || q.startsWith("who is") || q.startsWith("where is")
				|| q.startsWith("when was") || q.startsWith("how old"))) {
			return true;
		}

		return false;
	}

	/**
	 * Answer general knowledge questions directly using LLM without RAG pipeline.
	 * Fast-path: Single LLM call, no query rewriting, no KB search, no persona.
	 */
	private dev.nano.sbot.dto.ChatResponse answerGeneralKnowledge(String question, String username,
			Long conversationId) {
		long startTime = System.currentTimeMillis();

		// Simple, direct prompt for factual questions
		String prompt = "Answer this question concisely and accurately:\n\n" + question;

		try {
			// Direct LLM call - no persona, no context overhead
			String answer = assistant.chat(prompt);

			long duration = System.currentTimeMillis() - startTime;
			log.info("General knowledge response generated in {} ms", duration);

			// Async save to conversation history
			CompletableFuture<Long> saveFuture = CompletableFuture.supplyAsync(() -> {
				Long id = conversationMemoryService.addUserMessageByConversationId(conversationId, username, question);
				conversationMemoryService.addAssistantMessageByConversationId(id, answer);
				return id;
			});

			// Return immediately with existing conversationId, or wait for new one
			Long responseId = conversationId;
			if (responseId == null) {
				responseId = saveFuture.join(); // Wait only if we need the new ID
			}

			return new dev.nano.sbot.dto.ChatResponse(answer, responseId);

		} catch (Exception e) {
			log.error("Error in general knowledge fast-path: {}", e.getMessage());
			// Fall through to normal RAG pipeline on error
			return null;
		}
	}

}
