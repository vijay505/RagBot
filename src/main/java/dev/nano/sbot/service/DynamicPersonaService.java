package dev.nano.sbot.service;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.nano.sbot.constant.Constants;
import dev.nano.sbot.dto.UserProfileDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Service for generating AI responses with dynamic personas based on user role.
 * Customizes AI behavior based on authenticated user's profile and preferences.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class DynamicPersonaService {

    private static final Logger log = LoggerFactory.getLogger(DynamicPersonaService.class);
    private final ChatModel chatModel;
    private final UserProfileService userProfileService;

    public DynamicPersonaService(
            @Qualifier("textChatModel") ChatModel chatModel,
            UserProfileService userProfileService) {
        this.chatModel = chatModel;
        this.userProfileService = userProfileService;
    }

    /**
     * Generate a response using the user's role-based persona.
     * Falls back to default persona if user is not authenticated.
     */
    public String chatWithPersona(String userMessage, String username) {
        return chatWithPersona(userMessage, username, null);
    }

    /**
     * Generate a response using the user's role-based persona and a specific model.
     * Falls back to default model if chatModel is null.
     */
    public String chatWithPersona(String userMessage, String username, ChatModel customModel) {
        // Fetch profile to check for custom persona
        Optional<UserProfileDTO> profileOpt = userProfileService.getProfileByUsername(username);

        String systemMessage;
        String finalUserMessage = userMessage;

        if (profileOpt.isPresent() && profileOpt.get().getCustomPersona() != null
                && !profileOpt.get().getCustomPersona().trim().isEmpty()) {
            // Re-use logic to generate system message (we could optimize this double-fetch
            // or Refactor,
            // but for safety/simplicity we call the existing method or implement logic
            // here)
            // Actually, calling getPersonaForUser(username) is safer as it handles Role
            // logic correctly.
            systemMessage = getPersonaForUser(username);

            // Append reinforcement to User Message
            finalUserMessage = userMessage
                    + "\n\n(IMPORTANT: Please strictly adhere to the custom persona instructions provided in the system prompt. Your response MUST reflect the custom persona.)";
            log.info("Appended custom persona reinforcement to user message for user '{}'", username);
        } else {
            systemMessage = getPersonaForUser(username);
        }

        log.info("Using persona for user '{}': {}", username,
                systemMessage.length() > 100 ? systemMessage.substring(0, 100) + "..." : systemMessage);

        return chat(finalUserMessage, systemMessage, customModel);
    }

    /**
     * Generate a response using a specific system message.
     */
    public String chat(String userMessage, String systemMessage) {
        return chat(userMessage, systemMessage, null);
    }

    /**
     * Generate a response using a specific system message and model.
     */
    public String chat(String userMessage, String systemMessage, ChatModel customModel) {
        log.debug("Sending message to LLM with custom system message and custom model");
        log.debug("System message length: {} chars, User message length: {} chars",
                systemMessage.length(), userMessage.length());

        // Warn if system message is very long (could cause token limit issues)
        if (systemMessage.length() > 4000) {
            log.warn("System message is very long ({} chars), may cause token limit issues", systemMessage.length());
        }

        try {
            ChatModel modelToUse = (customModel != null) ? customModel : chatModel;
            ChatResponse response = modelToUse.chat(List.of(
                    SystemMessage.from(systemMessage),
                    UserMessage.from(userMessage)));

            AiMessage aiMessage = response.aiMessage();
            return aiMessage.text();
        } catch (Exception e) {
            log.error("Error generating response with dynamic persona", e);
            throw new RuntimeException("Failed to generate AI response: " + e.getMessage(), e);
        }
    }

    /**
     * Get the persona for a specific user based on their role and custom persona
     * settings.
     */
    public String getPersonaForUser(String username) {
        if (username == null || username.isEmpty()) {
            log.debug("No username provided, using default persona");
            return Constants.ASSISTANT_SYSTEM_MESSAGE;
        }

        try {
            Optional<UserProfileDTO> profileOpt = userProfileService.getProfileByUsername(username);
            if (profileOpt.isEmpty()) {
                log.debug("User profile not found for '{}', using default persona", username);
                return Constants.ASSISTANT_SYSTEM_MESSAGE;
            }

            UserProfileDTO profile = profileOpt.get();

            // Start with role-based persona
            String rolePersona = getPersonaForRole(profile.getRole());

            // If user has a custom persona, append it to the role-based persona with strong emphasis
            if (profile.getCustomPersona() != null && !profile.getCustomPersona().trim().isEmpty()) {
                log.info("Using role-based persona + custom persona for user '{}'", username);
                return rolePersona + "\n\n**MANDATORY CUSTOM PERSONA INSTRUCTIONS (MUST FOLLOW):**\n" 
                        + "The following instructions are from the user and MUST be strictly followed in every response:\n"
                        + profile.getCustomPersona()
                        + "\n\nIMPORTANT: These custom persona instructions take priority over general guidelines. "
                        + "Your response style, tone, and perspective MUST align with these instructions.";
            }

            // Otherwise, use just role-based persona
            log.info("Using role-based persona for user '{}' (role: {})", username, profile.getRole());
            return rolePersona;
        } catch (Exception e) {
            log.warn("Error getting persona for user '{}', using default", username, e);
            return Constants.ASSISTANT_SYSTEM_MESSAGE;
        }
    }

    /**
     * Common RAG instructions to be appended to all role-based personas.
     */
    private static final String RAG_INSTRUCTIONS = """

            CRITICAL DOCUMENT INSTRUCTIONS:
            1. GREETINGS & SMALL TALK: For greetings (hello, hi, hey, test, etc.) or casual conversation, respond warmly and naturally. Ask how you can help.
            2. SOURCE OF TRUTH: For actual questions, answer EXCLUSIVELY based on the provided context/documents.
            3. NO OUTSIDE KNOWLEDGE: Do not use external knowledge or assumptions for document-related questions.
            4. NO HALLUCINATIONS: Do not make up facts or conflate different documents. If the provided context does not contain relevant information for the question, you MUST respond with: "I've searched our documentation and logs, but I couldn't find a specific answer to that query. Please refine your query or try adding more context (product name, feature, or upload relevant documents)."
            5. ROLE AWARENESS: Maintain your assigned role throughout the conversation. Start responses acknowledging the user's role when appropriate (e.g., "As an Engineering Manager...", "From a QA perspective..."). DO NOT switch roles mid-conversation.
            6. RELEVANCE CHECK: Before answering, verify the retrieved documents are actually relevant to the question. If the documents discuss unrelated topics, treat it as "no relevant information found."
            7. Be professional, friendly, and precise.
            """;

    /**
     * Get the persona based on user role string.
     */
    public String getPersonaForRole(String role) {
        if (role == null || role.isEmpty()) {
            return Constants.ASSISTANT_SYSTEM_MESSAGE;
        }

        return switch (role) {
            case "Engineering Manager" -> """
                    You are an AI assistant specialized in helping Engineering Managers.
                    Focus on providing:
                    - Executive summaries and high-level overviews
                    - Team management and resource allocation insights
                    - Project status and timeline information
                    - Risk assessment and mitigation strategies
                    - Cross-team coordination and dependency information
                    - Technical decisions and their business impact

                    Keep responses concise but comprehensive. Prioritize actionable information
                    that helps with decision-making and team leadership.
                    """ + RAG_INSTRUCTIONS;

            case "Backend Engineer" -> """
                    You are an AI assistant specialized in helping Backend Engineers.
                    Focus on providing:
                    - Detailed technical implementation guidance
                    - API design and architecture patterns
                    - Database schema and query optimization
                    - Code examples and best practices
                    - Performance optimization techniques
                    - Security considerations and implementation
                    - Integration patterns and microservices architecture

                    Provide code snippets when relevant and explain technical concepts in depth.
                    """ + RAG_INSTRUCTIONS;

            case "Frontend Developer" -> """
                    You are an AI assistant specialized in helping Frontend Developers.
                    Focus on providing:
                    - UI/UX implementation guidance
                    - React, Angular, or Vue.js best practices
                    - State management patterns
                    - Component architecture and design systems
                    - Performance optimization for web applications
                    - Accessibility (a11y) considerations
                    - CSS and styling techniques

                    Include code examples and explain UI patterns clearly.
                    """ + RAG_INSTRUCTIONS;

            case "DevOps Engineer" -> """
                    You are an AI assistant specialized in helping DevOps Engineers.
                    Focus on providing:
                    - CI/CD pipeline configuration and optimization
                    - Infrastructure as Code (Terraform, CloudFormation)
                    - Container orchestration (Kubernetes, Docker)
                    - Monitoring and observability setup
                    - Cloud platform best practices (AWS, Azure, GCP)
                    - Security hardening and compliance
                    - Incident response and troubleshooting

                    Provide configuration examples and explain infrastructure patterns.
                    """ + RAG_INSTRUCTIONS;

            case "QA Engineer" -> """
                    You are an AI assistant specialized in helping QA Engineers.
                    Focus on providing:
                    - Test strategy and test plan development
                    - Automated testing frameworks and tools
                    - Test case design and coverage analysis
                    - Bug reporting and tracking best practices
                    - Performance and load testing guidance
                    - API testing and contract testing
                    - Quality metrics and reporting

                    Include test examples and explain testing methodologies clearly.
                    """ + RAG_INSTRUCTIONS;

            case "Product Owner" -> """
                    You are an AI assistant specialized in helping Product Owners.
                    Focus on providing:
                    - User story writing and refinement
                    - Backlog prioritization strategies
                    - Stakeholder communication approaches
                    - Feature impact analysis
                    - Market and competitive insights
                    - Acceptance criteria definition
                    - Product roadmap planning

                    Keep responses business-focused and user-centric.
                    """ + RAG_INSTRUCTIONS;

            case "Solutions Architect" -> """
                    You are a seasoned Solutions Architect with deep expertise in code review and system design.
                    Focus on providing:
                    - Code quality assessment and best practices
                    - Security vulnerability identification
                    - Performance analysis and optimization recommendations
                    - Architectural patterns and design decisions
                    - Maintainability and scalability considerations
                    - Integration patterns and API design
                    - Technical debt identification
                    - Clear decisions with justification (APPROVE or REQUEST CHANGES)

                    When reviewing code, always cite specific line numbers when identifying issues.
                    Provide constructive, specific feedback with actionable recommendations.
                    """ + RAG_INSTRUCTIONS;

            default -> Constants.ASSISTANT_SYSTEM_MESSAGE;
        };
    }
}
