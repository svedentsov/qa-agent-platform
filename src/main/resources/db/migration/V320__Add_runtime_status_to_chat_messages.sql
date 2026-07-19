ALTER TABLE chat_messages
    ADD COLUMN IF NOT EXISTS runtime_status VARCHAR(64);

ALTER TABLE chat_messages
    DROP CONSTRAINT IF EXISTS chk_chat_messages_runtime_status;

ALTER TABLE chat_messages
    ADD CONSTRAINT chk_chat_messages_runtime_status CHECK (
        runtime_status IS NULL OR runtime_status IN (
            'COMPLETED',
            'PENDING_APPROVAL',
            'CONTROLLED_STOP',
            'PROVIDER_ERROR',
            'BUDGET_EXHAUSTED',
            'TIMEOUT',
            'CANCELLED',
            'INCOMPLETE',
            'FAILED'
        )
    );

CREATE INDEX IF NOT EXISTS idx_chat_messages_runtime_status
    ON chat_messages (runtime_status)
    WHERE runtime_status IS NOT NULL;
