-- V1: Enable required PostgreSQL extensions
-- These extensions are needed for vector search and UUID generation

CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
