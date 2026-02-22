-- Добавление связи с тест-кейсами в историю выполнения агентов
ALTER TABLE agent_execution_history
ADD COLUMN IF NOT EXISTS test_case_id UUID REFERENCES test_cases(id) ON DELETE SET NULL,
ADD COLUMN IF NOT EXISTS project_id UUID REFERENCES test_case_projects(id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_aeh_test_case ON agent_execution_history(test_case_id);
CREATE INDEX IF NOT EXISTS idx_aeh_project ON agent_execution_history(project_id);

COMMENT ON COLUMN agent_execution_history.test_case_id IS 'Связанный тест-кейс';
COMMENT ON COLUMN agent_execution_history.project_id IS 'Проект, в рамках которого выполнялся агент';