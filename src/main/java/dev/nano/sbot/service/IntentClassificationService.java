package dev.nano.sbot.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Service for classifying user intent and determining if RAG context is needed.
 * Optimizes responses by bypassing expensive RAG calls for simple queries.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class IntentClassificationService {

    private static final Logger log = LoggerFactory.getLogger(IntentClassificationService.class);

    /**
     * Enum representing different types of user intents
     */
    public enum Intent {
        GREETING,           // Hello, Hi, Hey, etc.
        HELP_REQUEST,       // What can you do?, Help me, etc.
        FAREWELL,           // Bye, Goodbye, Thanks, etc.
        CAPABILITY_QUERY,   // Questions about bot capabilities
        GENERAL_CHAT,       // General conversational queries
        KNOWLEDGE_QUERY,    // Requires document/RAG context
        FOLLOW_UP,          // Follow-up to previous question
        CLARIFICATION,      // User asking for clarification
        SYSTEM_COMMAND      // Clear, reset, etc.
    }

    // Greeting patterns
    private static final Set<String> GREETING_PATTERNS = new HashSet<>(Arrays.asList(
        "hi", "hello", "hey", "greetings", "good morning", "good afternoon", 
        "good evening", "howdy", "hola", "namaste", "sup", "yo", "hii", "hiii",
        "hi there", "hello there", "hey there"
    ));

    // Farewell patterns
    private static final Set<String> FAREWELL_PATTERNS = new HashSet<>(Arrays.asList(
        "bye", "goodbye", "see you", "take care", "thanks", "thank you", 
        "cheers", "later", "cya", "ttyl", "good night", "have a nice day",
        "appreciate it", "that's all", "that is all", "thats all"
    ));

    // Help/capability patterns
    private static final Pattern HELP_PATTERN = Pattern.compile(
        "(?i)^(help|what can you do|what do you do|how do you work|" +
        "what are you|who are you|tell me about yourself|introduce yourself|" +
        "what are your capabilities|what can i ask|how to use|usage|" +
        "what kind of questions|what questions can|show me what you can|" +
        "what services|what features|how can you help|assist me|" +
        "what is this|what's this|whats this).*$"
    );

    // System command patterns
    private static final Pattern SYSTEM_COMMAND_PATTERN = Pattern.compile(
        "(?i)^(clear|reset|start over|new conversation|forget|" +
        "clear history|clear context|restart|begin again).*$"
    );

    // Follow-up patterns
    private static final Pattern FOLLOW_UP_PATTERN = Pattern.compile(
        "(?i)^(and|also|additionally|furthermore|moreover|plus|" +
        "what about|how about|tell me more|more details|elaborate|" +
        "explain more|can you explain|go on|continue|yes|no|ok|okay|" +
        "got it|i see|makes sense|understood).*$"
    );

    // Clarification patterns  
    private static final Pattern CLARIFICATION_PATTERN = Pattern.compile(
        "(?i)^(what do you mean|i don't understand|clarify|" +
        "can you clarify|please explain|what does that mean|" +
        "i'm confused|not sure i understand|could you rephrase|" +
        "say that again|repeat that|huh|what\\?).*$"
    );

    // General chat patterns (questions that don't need document context)
    private static final Pattern GENERAL_CHAT_PATTERN = Pattern.compile(
        "(?i)^(how are you|what's up|whats up|how's it going|" +
        "nice to meet you|pleasure|what time is it|what day is it|" +
        "tell me a joke|joke|funny|weather|how old are you|" +
        "where are you from|are you a bot|are you human|are you ai|" +
        "are you real|what language|do you speak|" +
        "what's your name|whats your name|your name).*$"
    );

    // Knowledge-requiring keywords (indicates document context is needed)
    private static final Pattern KNOWLEDGE_KEYWORDS_PATTERN = Pattern.compile(
        "(?i).*(document|file|page|pdf|confluence|report|resume|" +
        "contract|invoice|analyze|analysis|summarize|summary|" +
        "explain|what does|according to|based on|in the|" +
        "find|search|look for|retrieve|get|fetch|" +
        "data|information|details|content|" +
        "uploaded|ingested|loaded|imported).*"
    );

    /**
     * Classify the user's intent based on their question
     * @param question The user's input
     * @return The classified intent
     */
    public Intent classifyIntent(String question) {
        if (question == null || question.trim().isEmpty()) {
            return Intent.GENERAL_CHAT;
        }

        String normalized = question.trim().toLowerCase();
        
        // Remove punctuation for matching
        String cleanQuestion = normalized.replaceAll("[^a-z0-9\\s]", "").trim();

        log.debug("Classifying intent for: '{}'", cleanQuestion);

        // Check for greetings (exact or near-exact match)
        if (isGreeting(cleanQuestion)) {
            log.info("Intent classified as: GREETING");
            return Intent.GREETING;
        }

        // Check for farewells
        if (isFarewell(cleanQuestion)) {
            log.info("Intent classified as: FAREWELL");
            return Intent.FAREWELL;
        }

        // Check for system commands
        if (SYSTEM_COMMAND_PATTERN.matcher(normalized).matches()) {
            log.info("Intent classified as: SYSTEM_COMMAND");
            return Intent.SYSTEM_COMMAND;
        }

        // Check for help/capability queries
        if (HELP_PATTERN.matcher(normalized).matches()) {
            log.info("Intent classified as: HELP_REQUEST");
            return Intent.HELP_REQUEST;
        }

        // Check for clarification requests
        if (CLARIFICATION_PATTERN.matcher(normalized).matches()) {
            log.info("Intent classified as: CLARIFICATION");
            return Intent.CLARIFICATION;
        }

        // Check for follow-up (short responses)
        if (cleanQuestion.split("\\s+").length <= 3 && FOLLOW_UP_PATTERN.matcher(normalized).matches()) {
            log.info("Intent classified as: FOLLOW_UP");
            return Intent.FOLLOW_UP;
        }

        // Check for general chat
        if (GENERAL_CHAT_PATTERN.matcher(normalized).matches()) {
            log.info("Intent classified as: GENERAL_CHAT");
            return Intent.GENERAL_CHAT;
        }

        // Check if it contains knowledge-requiring keywords
        if (KNOWLEDGE_KEYWORDS_PATTERN.matcher(normalized).matches()) {
            log.info("Intent classified as: KNOWLEDGE_QUERY (keyword match)");
            return Intent.KNOWLEDGE_QUERY;
        }

        // If it's a question (contains question words or ends with ?)
        if (isKnowledgeQuestion(normalized)) {
            log.info("Intent classified as: KNOWLEDGE_QUERY (question format)");
            return Intent.KNOWLEDGE_QUERY;
        }

        // Default to knowledge query for longer inputs (likely specific questions)
        if (cleanQuestion.split("\\s+").length > 5) {
            log.info("Intent classified as: KNOWLEDGE_QUERY (long query)");
            return Intent.KNOWLEDGE_QUERY;
        }

        log.info("Intent classified as: GENERAL_CHAT (default)");
        return Intent.GENERAL_CHAT;
    }

    /**
     * Check if the intent requires document/RAG context
     */
    public boolean requiresDocumentContext(Intent intent) {
        return intent == Intent.KNOWLEDGE_QUERY || intent == Intent.FOLLOW_UP;
    }

    /**
     * Check if input is a greeting
     */
    private boolean isGreeting(String input) {
        // Exact match
        if (GREETING_PATTERNS.contains(input)) {
            return true;
        }
        // Check if it starts with a greeting word and is short
        for (String greeting : GREETING_PATTERNS) {
            if (input.startsWith(greeting) && input.length() < greeting.length() + 15) {
                return true;
            }
        }
        return false;
    }

    /**
     * Check if input is a farewell
     */
    private boolean isFarewell(String input) {
        if (FAREWELL_PATTERNS.contains(input)) {
            return true;
        }
        for (String farewell : FAREWELL_PATTERNS) {
            if (input.startsWith(farewell) || input.endsWith(farewell)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Check if the question appears to be asking for knowledge/information
     */
    private boolean isKnowledgeQuestion(String input) {
        // Check for question words
        Pattern questionPattern = Pattern.compile(
            "(?i)^(what|where|when|why|how|which|who|whom|whose|" +
            "can you|could you|would you|please tell|" +
            "i want to know|i need to know|tell me|show me|" +
            "explain|describe|list|enumerate|provide).*"
        );
        
        // Questions ending with ? that are not general chat
        boolean endsWithQuestion = input.trim().endsWith("?") || input.endsWith("?");
        boolean matchesQuestionPattern = questionPattern.matcher(input).matches();
        
        return matchesQuestionPattern || (endsWithQuestion && input.split("\\s+").length > 3);
    }

    /**
     * Generate an appropriate response for non-knowledge intents
     */
    public String generateDirectResponse(Intent intent, String username) {
        String greeting = (username != null && !username.isEmpty()) 
            ? "Hello " + username + "! " 
            : "Hello! ";

        switch (intent) {
            case GREETING:
                return greeting + "I'm your AI documentation assistant. I can help you:\n\n" +
                       "- **Analyze documents** - Upload PDFs, Word docs, or provide URLs\n" +
                       "- **Query Confluence** - Paste a Confluence URL to get summaries\n" +
                       "- **Answer questions** - Ask about any ingested documents\n" +
                       "- **Summarize content** - Get key points from your documents\n\n" +
                       "How can I assist you today?";

            case FAREWELL:
                return "Thank you for using the documentation assistant! " +
                       "Feel free to come back anytime you need help with documents. Have a great day!";

            case HELP_REQUEST:
            case CAPABILITY_QUERY:
                return "I'm an AI-powered documentation assistant. Here's what I can do:\n\n" +
                       "** Document Analysis:**\n" +
                       "- Upload PDFs, Word documents, Excel files, or images\n" +
                       "- Analyze resumes, contracts, invoices, and technical docs\n\n" +
                       "** URL Processing:**\n" +
                       "- Paste any Confluence page URL for instant summary\n" +
                       "- Load web pages and documentation links\n\n" +
                       "** Q&A:**\n" +
                       "- Ask questions about uploaded/loaded content\n" +
                       "- Get specific information from your documents\n\n" +
                       "** How to use:**\n" +
                       "1. Upload a document or paste a URL\n" +
                       "2. Ask me any question about the content\n" +
                       "3. Get instant, AI-powered answers!\n\n" +
                       "Try pasting a Confluence URL or uploading a document to get started!";

            case SYSTEM_COMMAND:
                return "I understand you want to start fresh. The document context has been noted. " +
                       "You can upload new documents or paste a new URL to begin a new analysis. " +
                       "How can I help you?";

            case GENERAL_CHAT:
                return greeting + "I'm an AI assistant specialized in document analysis. " +
                       "While I'm great at analyzing documents and answering questions about your content, " +
                       "I work best when you share a document or URL with me!\n\n" +
                       "Would you like to:\n" +
                       "- Upload a document for analysis?\n" +
                       "- Paste a Confluence/web URL?\n" +
                       "- Ask about previously loaded content?";

            case CLARIFICATION:
                return "I'd be happy to clarify! Could you please be more specific about what you'd like me to explain? " +
                       "If you're asking about a document, please make sure you've uploaded it or provided a URL first.";

            default:
                return null; // Fall through to RAG
        }
    }
}
