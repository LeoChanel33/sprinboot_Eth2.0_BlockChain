-- MySQL 8.4: run against the same database as chat_memory_conversation.
-- Additive and repeatable; existing messages and conversation metadata are retained.
SET @chat_focus_exists = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'chat_memory_conversation' AND column_name = 'focus_json'
);
SET @chat_focus_ddl = IF(@chat_focus_exists = 0,
    'ALTER TABLE chat_memory_conversation ADD COLUMN focus_json JSON NULL AFTER primary_index',
    'SELECT 1');
PREPARE chat_focus_migration FROM @chat_focus_ddl;
EXECUTE chat_focus_migration;
DEALLOCATE PREPARE chat_focus_migration;
