package dev.nano.sbot.configuration;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.servers.Server;

/**
 * OpenAPI/Swagger configuration for RagBot API documentation.
 * Access Swagger UI at: http://localhost:8080/swagger-ui.html
 * Access OpenAPI JSON at: http://localhost:8080/v3/api-docs
 */
@Configuration
public class OpenApiConfiguration {

    @Value("${server.port:8080}")	
    private String serverPort;	

    @Bean
    public OpenAPI ragBotOpenAPI() {
        Server devServer = new Server();
        devServer.setUrl("http://localhost:" + serverPort);
        devServer.setDescription("Development Server");

        Contact contact = new Contact();
        contact.setName("RagBot Support");
        contact.setEmail("support@ragbot.dev");

        License mitLicense = new License()
                .name("MIT License")
                .url("https://opensource.org/licenses/MIT");

        Info info = new Info()
                .title("RagBot - AI-Powered Document Analysis API")
                .version("1.0.0")
                .contact(contact)
                .description("""
                    Enterprise RAG (Retrieval-Augmented Generation) system with intelligent single-source optimization.
                    
                    **Key Features:**
                    -  Single-source optimization: Direct LLM analysis for 1 document (faster, more accurate)
                    -  Multi-source RAG: Semantic search across multiple documents using vector embeddings
                    -  Document analysis: PDF, Excel, Word, PowerPoint, CSV, logs, code files
                    -  Image analysis: OCR and AI vision for screenshots and diagrams
                    -  Confluence integration: Load and analyze Confluence pages
                    -  AI Q&A: Context-aware responses using in-house Ollama models
                    
                    **Architecture:**
                    - Backend: Spring Boot 3.x + LangChain4j
                    - AI Models: Ollama (local inference)
                    - Embeddings: all-minilm-l6-v2
                    - Vector Store: In-memory (scalable to persistent stores)
                    
                    **Adaptive Pipeline:**
                    - 1 document/URL - Direct LLM analysis (no embeddings)
                    - 2+ documents/URLs - RAG pipeline with vector search
                    """)
                .license(mitLicense);

        return new OpenAPI()
                .info(info)
                .servers(List.of(devServer));
    }
}
