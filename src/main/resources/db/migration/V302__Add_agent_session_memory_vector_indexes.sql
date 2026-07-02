CREATE INDEX IF NOT EXISTS idx_vector_store_agent_session_memory_session
    ON vector_store ((metadata ->> 'sessionId'))
    WHERE metadata ->> 'doc_type' = 'agent_session_memory'
      AND COALESCE(metadata ->> 'index_status', 'INDEXED') = 'INDEXED';

CREATE INDEX IF NOT EXISTS idx_vector_store_agent_session_memory_message
    ON vector_store ((metadata ->> 'messageId'))
    WHERE metadata ->> 'doc_type' = 'agent_session_memory';

CREATE INDEX IF NOT EXISTS idx_vector_store_agent_session_memory_role
    ON vector_store ((metadata ->> 'role'))
    WHERE metadata ->> 'doc_type' = 'agent_session_memory'
      AND COALESCE(metadata ->> 'index_status', 'INDEXED') = 'INDEXED';
