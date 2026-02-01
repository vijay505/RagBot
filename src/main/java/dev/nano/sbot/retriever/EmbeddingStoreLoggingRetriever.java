package dev.nano.sbot.retriever;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;

/**
 * Logging-enhanced ContentRetriever for improved transparency and debugging.
 * Logs relevant content discovered during retrieval operations at INFO level.
 * 
 * @author vvarakavi
 * @since 1.0
 */
public class EmbeddingStoreLoggingRetriever implements ContentRetriever {
	
	 private static final Logger log = LoggerFactory.getLogger(EmbeddingStoreLoggingRetriever.class);

    private final ContentRetriever retriever;
    
    public EmbeddingStoreLoggingRetriever(ContentRetriever retriever) {
		this.retriever = retriever;
    }

    @Override
    public List<Content> retrieve(Query query) {
        List<Content> contents = retriever.retrieve(query);
        contents.forEach(content -> {
            log.debug("=======================================================");
            log.debug("Found relevant content: {}", content.textSegment().text());
        });
        return contents;
    }
}