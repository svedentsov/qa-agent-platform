-- Таблица для хранения запросов на утверждение (Human-in-the-Loop)
CREATE TABLE IF NOT EXISTS pending_approvals
(
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    action_to_approve TEXT                    NOT NULL,
    approver         VARCHAR(255),
    context          TEXT,
    status           VARCHAR(50)             NOT NULL DEFAULT 'PENDING',
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at       TIMESTAMP WITH TIME ZONE,
    approved_by      VARCHAR(255),
    approved_at      TIMESTAMP WITH TIME ZONE,
    rejected_by      VARCHAR(255),
    rejected_at      TIMESTAMP WITH TIME ZONE,
    rejection_reason TEXT,
    comment          TEXT
);

CREATE INDEX IF NOT EXISTS idx_pa_status ON pending_approvals (status);
CREATE INDEX IF NOT EXISTS idx_pa_approver ON pending_approvals (approver);
CREATE INDEX IF NOT EXISTS idx_pa_expires_at ON pending_approvals (expires_at);
CREATE INDEX IF NOT EXISTS idx_pa_created_at ON pending_approvals (created_at DESC);

-- Комментарии
COMMENT ON TABLE pending_approvals IS 'Запросы на утверждение для Human-in-the-Loop механизма';
COMMENT ON COLUMN pending_approvals.action_to_approve IS 'Действие, требующее утверждения';
COMMENT ON COLUMN pending_approvals.approver IS 'Назначенный утверждающий';
COMMENT ON COLUMN pending_approvals.context IS 'Контекст действия (JSON)';
COMMENT ON COLUMN pending_approvals.status IS 'Статус: PENDING, APPROVED, REJECTED, EXPIRED, CANCELLED';
COMMENT ON COLUMN pending_approvals.expires_at IS 'Время истечения запроса';
COMMENT ON COLUMN pending_approvals.approved_by IS 'Кто утвердил';
COMMENT ON COLUMN pending_approvals.rejected_by IS 'Кто отклонил';
COMMENT ON COLUMN pending_approvals.rejection_reason IS 'Причина отклонения';