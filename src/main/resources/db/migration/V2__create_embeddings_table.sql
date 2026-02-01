-- V2: Create embeddings table for vector storage (managed by langchain4j-pgvector)
-- This table stores document chunks with their vector embeddings for semantic search
-- Note: The actual table with correct dimensions is created by langchain4j-pgvector
-- This migration creates a placeholder that will be replaced on first app startup

-- Create embeddings table with flexible dimension
-- The dimension will be auto-adjusted by langchain4j-pgvector based on the embedding model
-- Default: 384 (AllMiniLmL6V2), can be: 768 (nomic-embed-text), 1536 (OpenAI text-embedding-3-small)
CREATE TABLE IF NOT EXISTS embeddings (
    embedding_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    text TEXT NOT NULL,
    metadata JSONB,
    embedding vector,  -- Dimension set by langchain4j-pgvector based on model
    text_search tsvector GENERATED ALWAYS AS (to_tsvector('english', text)) STORED
);

-- Full-text search index for keyword search
CREATE INDEX IF NOT EXISTS embeddings_text_search_idx
    ON embeddings USING gin(text_search);

-- Index for metadata filters (JSON queries)
CREATE INDEX IF NOT EXISTS embeddings_metadata_idx 
    ON embeddings USING gin (metadata);

-- Note: Vector indexes (HNSW/IVFFlat) are created after data is loaded
-- because they require the dimension to be known
