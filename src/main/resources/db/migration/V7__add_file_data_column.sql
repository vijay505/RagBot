-- V7: Add file_data column to store original binary file content
-- This enables PDF viewing and document download capabilities

ALTER TABLE documents ADD COLUMN IF NOT EXISTS file_data BYTEA;
ALTER TABLE documents ADD COLUMN IF NOT EXISTS mime_type VARCHAR(255);

-- Add comment for documentation
COMMENT ON COLUMN documents.file_data IS 'Original binary file content for viewable documents like PDFs';
COMMENT ON COLUMN documents.mime_type IS 'MIME type of the original file (e.g., application/pdf)';
