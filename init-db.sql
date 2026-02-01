-- PostgreSQL Extensions Initialization
-- This script runs BEFORE Flyway migrations via docker-entrypoint-initdb.d
-- Only contains extension creation - all tables are managed by Flyway

-- Enable pgvector extension for vector similarity search
CREATE EXTENSION IF NOT EXISTS vector;

-- Enable uuid-ossp for UUID generation
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- Note: All table creation and schema changes are now managed by Flyway
-- See: src/main/resources/db/migration/ for versioned migration scripts
