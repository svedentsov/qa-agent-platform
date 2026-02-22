-- Таблица уведомлений пользователей
CREATE TABLE IF NOT EXISTS notifications
(
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             VARCHAR(255)            NOT NULL,
    type                VARCHAR(50)             NOT NULL,
    title               VARCHAR(500)            NOT NULL,
    message             TEXT,
    severity            VARCHAR(20)             NOT NULL DEFAULT 'INFO',
    related_entity_type VARCHAR(50),
    related_entity_id   UUID,
    is_read             BOOLEAN                 NOT NULL DEFAULT FALSE,
    read_at             TIMESTAMP WITH TIME ZONE,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    expires_at          TIMESTAMP WITH TIME ZONE
);

CREATE INDEX IF NOT EXISTS idx_notifications_user ON notifications(user_id);
CREATE INDEX IF NOT EXISTS idx_notifications_unread ON notifications(user_id, is_read) WHERE is_read = FALSE;
CREATE INDEX IF NOT EXISTS idx_notifications_type ON notifications(type);
CREATE INDEX IF NOT EXISTS idx_notifications_created ON notifications(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_notifications_entity ON notifications(related_entity_type, related_entity_id);

COMMENT ON TABLE notifications IS 'Уведомления пользователей';
COMMENT ON COLUMN notifications.type IS 'Тип: PIPELINE_COMPLETED, APPROVAL_REQUIRED, AGENT_FAILURE, etc.';
COMMENT ON COLUMN notifications.severity IS 'Уровень: INFO, WARNING, ERROR, SUCCESS';
COMMENT ON COLUMN notifications.related_entity_type IS 'Тип связанной сущности: TEST_CASE, PIPELINE, APPROVAL';
COMMENT ON COLUMN notifications.related_entity_id IS 'ID связанной сущности';