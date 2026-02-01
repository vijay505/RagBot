-- V8: Make session_id nullable in conversations table
-- This is part of the migration from sessionId-based to conversationId-based tracking
-- The conversationId (primary key) is now the preferred identifier

-- Remove NOT NULL constraint from session_id
ALTER TABLE conversations ALTER COLUMN session_id DROP NOT NULL;

-- Drop the unique constraint on session_id (we'll keep the index for backward compatibility)
ALTER TABLE conversations DROP CONSTRAINT IF EXISTS conversations_session_id_key;

-- Add comment explaining the change
COMMENT ON COLUMN conversations.session_id IS 'DEPRECATED: Use conversation id (primary key) instead. Kept for backward compatibility.';
