package dev.nano.sbot.configuration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.onnx.allminilml6v2.AllMiniLmL6V2EmbeddingModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.model.openai.OpenAiEmbeddingModel;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.content.retriever.EmbeddingStoreContentRetriever;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.EmbeddingStoreIngestor;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import dev.nano.sbot.retriever.EmbeddingStoreLoggingRetriever;
import dev.nano.sbot.retriever.HybridContentRetriever;
import dev.nano.sbot.service.ConfluenceDocumentLoader;
import dev.nano.sbot.service.DocumentLoaderFactory;
import dev.nano.sbot.service.HttpDocumentLoader;
import dev.nano.sbot.service.HybridSearchService;
import dev.nano.sbot.service.SpringBootAssistant;


@Configuration
public class LangChainConfiguration {

	@Value("${langchain.timeout:180}")
	private Long timeout;
	
	@Value("${langchain.visionTimeout:600}")
	private Long visionTimeout;

	@Value("${ollama.base-url:http://localhost:11434}")
	private String ollamaBaseUrl;

	@Value("${ollama.model-name:mistral:7b-instruct-v0.3-q2_K}")
	private String ollamaModelName;

	@Value("${ollama.vision-model-name:llama3.2-vision:latest}")
	private String ollamaVisionModelName;

	@Value("${rag.max-results:6}")
	private int maxResults;

	@Value("${rag.min-score:0.5}")
	private double minScore;
	
	@Value("${rag.hybrid.enabled:true}")
	private boolean hybridEnabled;

	// PostgreSQL + pgvector configuration
	@Value("${database.host:localhost}")
	private String dbHost;

	@Value("${database.port:5436}")
	private int dbPort;

	@Value("${database.name:ragbot}")
	private String dbName;

	@Value("${database.user:postgres}")
	private String dbUser;

	@Value("${database.password:postgres}")
	private String dbPassword;

	@Value("${database.table:embeddings}")
	private String dbTable;

	@Value("${database.dimension:384}")
	private int embeddingDimension;
	
	@Value("${ollama.num-ctx:2048}")
	private Integer numCtx;

	@Value("${ollama.temperature:0.1}")
	private Double temperature;
	
	// Embedding model configuration
	@Value("${embedding.provider:local}")
	private String embeddingProvider;
	
	@Value("${embedding.model-name:}")
	private String embeddingModelName;
	
	@Value("${langchain.api.key:}")
	private String openAiApiKey;

	private final List<Document> documents;

	public LangChainConfiguration(List<Document> documents) {        
		this.documents = documents;
	}

	private static final Logger log = LoggerFactory.getLogger(LangChainConfiguration.class);

	@Primary
	@Bean(name = "textChatModel")
	public ChatModel textChatModel() {
		// We define the parameters as a Map, but pass it via customConfig
		Map<String, Object> params = new HashMap<>();
		// Reduces VRAM footprint to stay on GPU
		params.put("num_ctx", numCtx); 
		// Accuracy for document analysis
		params.put("temperature", temperature); 
		// Requests GPU allocation
		params.put("num_gpu", 1); 

		return OllamaChatModel.builder().baseUrl(ollamaBaseUrl).modelName(ollamaModelName)
				.timeout(java.time.Duration.ofSeconds(timeout)).maxRetries(0).build();
	}

	 @Bean(name = "visionChatModel")
	public ChatModel visionChatModel() {
	    // Vision models need longer timeout - use 10 minutes (600 seconds)
	    log.info("Creating Vision ChatModel with baseUrl: {}, model: {}, visionTimeout: {} seconds", 
	             ollamaBaseUrl, ollamaVisionModelName, visionTimeout);
	    
	    try {
	        return OllamaChatModel.builder()
	                .baseUrl(ollamaBaseUrl)        
	                .modelName(ollamaVisionModelName)            
	                .timeout(java.time.Duration.ofSeconds(visionTimeout))
	                .maxRetries(0)
	                .build();
	    } catch (Exception e) {
	        log.warn("Failed to create Vision ChatModel. Vision features will be limited. " +
	                "To enable vision, install a vision-capable model: ollama pull {}", ollamaVisionModelName, e);
	        return null; // Return null to allow graceful degradation
	    }
	}

	@Bean
	public EmbeddingModel embeddingModel() {
		log.info("Creating EmbeddingModel with provider: {}", embeddingProvider);
		
		return switch (embeddingProvider.toLowerCase()) {
			case "ollama" -> {
				String modelName = embeddingModelName.isEmpty() ? "nomic-embed-text" : embeddingModelName;
				log.info("Using Ollama embedding model: {}", modelName);
				yield OllamaEmbeddingModel.builder()
						.baseUrl(ollamaBaseUrl)
						.modelName(modelName)
						.timeout(java.time.Duration.ofSeconds(timeout))
						.build();
			}
			case "openai" -> {
				String modelName = embeddingModelName.isEmpty() ? "text-embedding-3-small" : embeddingModelName;
				log.info("Using OpenAI embedding model: {}", modelName);
				if (openAiApiKey == null || openAiApiKey.isEmpty()) {
					throw new IllegalStateException("OpenAI API key required for OpenAI embeddings. Set OPENAI_API_KEY environment variable.");
				}
				yield OpenAiEmbeddingModel.builder()
						.apiKey(openAiApiKey)
						.modelName(modelName)
						.build();
			}
			default -> {
				// Default: local AllMiniLmL6V2 (384 dimensions, runs on CPU)
				log.info("Using local AllMiniLmL6V2 embedding model (384 dimensions)");
				yield new AllMiniLmL6V2EmbeddingModel();
			}
		};
	}

	@Bean
	public EmbeddingStore<TextSegment> embeddingStore(EmbeddingModel embeddingModel) {
		log.info("Creating PgVectorEmbeddingStore with host: {}, port: {}, database: {}, table: {}", 
				dbHost, dbPort, dbName, dbTable);

		EmbeddingStore<TextSegment> store = PgVectorEmbeddingStore.builder()
				.host(dbHost)
				.port(dbPort)
				.database(dbName)
				.user(dbUser)
				.password(dbPassword)
				.table(dbTable)
				.dimension(embeddingModel.dimension())
				.createTable(true)  // Auto-create table if not exists
				
				.build();

		if (documents.isEmpty()) {
			log.info("No documents to ingest.");
			return store;
		}

		EmbeddingStoreIngestor ingestor = EmbeddingStoreIngestor.builder()
				.documentSplitter(DocumentSplitters.recursive(1000, 200))
				.embeddingModel(embeddingModel)
				.embeddingStore(store)
				.build();

		log.info("Ingesting {} Spring Boot documents into PostgreSQL...", documents.size());
		ingestor.ingest(documents);
		log.info("Successfully ingested {} documents into pgvector embedding store.", documents.size());

		return store;
	}

	@Bean
	public ContentRetriever contentRetriever(
			EmbeddingModel embeddingModel,
			EmbeddingStore<TextSegment> embeddingStore,
			HybridSearchService hybridSearchService) {

		// Create base semantic retriever
		ContentRetriever baseRetriever = EmbeddingStoreContentRetriever.builder()
				.embeddingModel(embeddingModel)
				.embeddingStore(embeddingStore)
				.maxResults(maxResults)
				.minScore(minScore)
				.build();

		// Wrap with logging
		ContentRetriever loggingRetriever = new EmbeddingStoreLoggingRetriever(baseRetriever);

		// If hybrid search is enabled, wrap with HybridContentRetriever
		if (hybridEnabled) {
			log.info("Hybrid search ENABLED - using semantic + keyword search");
			return HybridContentRetriever.builder()
					.hybridSearchService(hybridSearchService)
					.fallbackRetriever(loggingRetriever)
					.maxResults(maxResults)
					.minScore(minScore)
					.hybridEnabled(true)
					.build();
		} else {
			log.info("Hybrid search DISABLED - using semantic search only");
			return loggingRetriever;
		}
	}

	@Bean
	public SpringBootAssistant springBootAssistant(ChatModel chatModel, ContentRetriever contentRetriever) {

		return AiServices.builder(SpringBootAssistant.class).chatModel(chatModel).contentRetriever(contentRetriever)
				.build();
	}

	@Bean
	public DocumentLoaderFactory documentLoaderFactory(ConfluenceDocumentLoader confluenceLoader,
			HttpDocumentLoader httpLoader) {
		return new DocumentLoaderFactory(confluenceLoader, httpLoader);
	}

}