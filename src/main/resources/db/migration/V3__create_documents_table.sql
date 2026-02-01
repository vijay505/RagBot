-- V3: Create documents table for tracking uploaded files
-- This table stores document metadata and content for the RAG system

CREATE TABLE IF NOT EXISTS documents (
    id BIGSERIAL PRIMARY KEY,
    filename VARCHAR(500) NOT NULL,
    content TEXT,
    upload_date TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    content_type VARCHAR(100),
    size BIGINT
);

-- Index for filename lookups
CREATE INDEX IF NOT EXISTS documents_filename_idx ON documents(filename);
