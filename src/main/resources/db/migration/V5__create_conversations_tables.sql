-- V5: Create conversation history tables for chat persistence

-- Conversations table stores chat sessions
CREATE TABLE IF NOT EXISTS conversations (
    id BIGSERIAL PRIMARY KEY,
    session_id VARCHAR(255) UNIQUE NOT NULL,
    username VARCHAR(100),
    last_activity TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Messages table stores individual chat messages
CREATE TABLE IF NOT EXISTS messages (
    id BIGSERIAL PRIMARY KEY,
    conversation_id BIGINT NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    role VARCHAR(50) NOT NULL,
    content TEXT NOT NULL,
    timestamp TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Index for efficient message retrieval by conversation
CREATE INDEX IF NOT EXISTS messages_conversation_id_idx ON messages(conversation_id);

-- Index for session lookups
CREATE INDEX IF NOT EXISTS conversations_session_id_idx ON conversations(session_id);

-- Index for user's conversations
CREATE INDEX IF NOT EXISTS conversations_username_idx ON conversations(username);
