package dev.nano.sbot.service;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.nano.sbot.constant.Constants;

/**
 * AI Service interface for documentation assistance using RAG.
 * Implemented by LangChain4j's AiServices at runtime.
 * 
 * @author vvarakavi
 * @since 1.0
 */
public interface SpringBootAssistant {

    @SystemMessage(Constants.ASSISTANT_SYSTEM_MESSAGE)
    String chat(@UserMessage String userMessage);
}