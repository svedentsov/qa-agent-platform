-- Расширение таблицы pending_approvals для работы с тест-кейсами
ALTER TABLE pending_approvals
ADD COLUMN IF NOT EXISTS test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
ADD COLUMN IF NOT EXISTS draft_id UUID REFERENCES test_case_checklist_drafts(id) ON DELETE CASCADE,
ADD COLUMN IF NOT EXISTS project_id UUID REFERENCES test_case_projects(id) ON DELETE CASCADE,
ADD COLUMN IF NOT EXISTS approval_type VARCHAR(50);

CREATE INDEX IF NOT EXISTS idx_pa_test_case ON pending_approvals(test_case_id);
CREATE INDEX IF NOT EXISTS idx_pa_draft ON pending_approvals(draft_id);
CREATE INDEX IF NOT EXISTS idx_pa_project ON pending_approvals(project_id);

COMMENT ON COLUMN pending_approvals.test_case_id IS 'Связанный тест-кейс';
COMMENT ON COLUMN pending_approvals.draft_id IS 'Связанный черновик';
COMMENT ON COLUMN pending_approvals.project_id IS 'Проект, к которому относится запрос';
COMMENT ON COLUMN pending_approvals.approval_type IS 'Тип: GENERATION, REVIEW, EDIT, DETAILING';