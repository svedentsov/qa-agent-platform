-- =====================================================
-- Таблицы для версионирования тест-кейсов
-- История изменений с возможностью отката
-- =====================================================

-- -----------------------------------------------------
-- Версии тест-кейсов
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_versions
(
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    
    -- Номер версии
    version_number INTEGER NOT NULL,
    
    -- Снимок данных
    title VARCHAR(512) NOT NULL,
    description TEXT,
    type VARCHAR(50) NOT NULL,
    priority VARCHAR(50) NOT NULL,
    status VARCHAR(50) NOT NULL,
    preconditions TEXT,
    steps JSONB NOT NULL,
    expected_result TEXT NOT NULL,
    test_data JSONB,
    tags TEXT[],
    automated BOOLEAN NOT NULL DEFAULT FALSE,
    
    -- Метаданные изменения
    change_type VARCHAR(50) NOT NULL, -- CREATED, UPDATED, STATUS_CHANGE, RESTORED
    change_summary TEXT, -- краткое описание изменений
    changed_fields TEXT[], -- список изменённых полей
    diff JSONB, -- diff изменений в формате JSON Patch
    
    -- Аудит
    changed_by VARCHAR(255) NOT NULL,
    changed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    
    -- Связь с предыдущей версией
    previous_version_id UUID REFERENCES test_case_versions(id) ON DELETE SET NULL,
    
    UNIQUE(test_case_id, version_number)
);

CREATE INDEX IF NOT EXISTS idx_test_case_versions_case ON test_case_versions(test_case_id);
CREATE INDEX IF NOT EXISTS idx_test_case_versions_number ON test_case_versions(test_case_id, version_number DESC);
CREATE INDEX IF NOT EXISTS idx_test_case_versions_changed_at ON test_case_versions(changed_at DESC);
CREATE INDEX IF NOT EXISTS idx_test_case_versions_changed_by ON test_case_versions(changed_by);

-- -----------------------------------------------------
-- Функция для создания новой версии
-- -----------------------------------------------------
CREATE OR REPLACE FUNCTION create_test_case_version(
    p_test_case_id UUID,
    p_change_type VARCHAR(50),
    p_change_summary TEXT,
    p_changed_fields TEXT[],
    p_changed_by VARCHAR(255)
) RETURNS UUID AS $$
DECLARE
    v_test_case RECORD;
    v_new_version INTEGER;
    v_previous_version_id UUID;
    v_new_version_id UUID;
BEGIN
    -- Получаем текущие данные тест-кейса
    SELECT * INTO v_test_case FROM test_cases WHERE id = p_test_case_id;
    
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Test case not found: %', p_test_case_id;
    END IF;
    
    -- Определяем номер новой версии
    SELECT COALESCE(MAX(version_number), 0) + 1 INTO v_new_version
    FROM test_case_versions WHERE test_case_id = p_test_case_id;
    
    -- Получаем ID предыдущей версии
    SELECT id INTO v_previous_version_id
    FROM test_case_versions 
    WHERE test_case_id = p_test_case_id AND version_number = v_new_version - 1;
    
    -- Создаем новую версию
    INSERT INTO test_case_versions (
        test_case_id, version_number,
        title, description, type, priority, status,
        preconditions, steps, expected_result, test_data, tags, automated,
        change_type, change_summary, changed_fields,
        changed_by, previous_version_id
    ) VALUES (
        p_test_case_id, v_new_version,
        v_test_case.title, v_test_case.description, v_test_case.type, 
        v_test_case.priority, v_test_case.status,
        v_test_case.preconditions, v_test_case.steps, 
        v_test_case.expected_result, v_test_case.test_data, 
        v_test_case.tags, v_test_case.automated,
        p_change_type, p_change_summary, p_changed_fields,
        p_changed_by, v_previous_version_id
    ) RETURNING id INTO v_new_version_id;
    
    RETURN v_new_version_id;
END;
$$ LANGUAGE plpgsql;

-- -----------------------------------------------------
-- Триггер для автоматического создания версий
-- -----------------------------------------------------
CREATE OR REPLACE FUNCTION auto_create_test_case_version()
RETURNS TRIGGER AS $$
DECLARE
    v_change_type VARCHAR(50);
    v_changed_fields TEXT[];
    v_change_summary TEXT;
BEGIN
    -- Пропускаем INSERT (версия создается отдельно)
    IF TG_OP = 'INSERT' THEN
        RETURN NEW;
    END IF;
    
    -- Определяем тип изменения
    IF NEW.status != OLD.status THEN
        v_change_type := 'STATUS_CHANGE';
        v_change_summary := 'Status changed from ' || OLD.status || ' to ' || NEW.status;
    ELSE
        v_change_type := 'UPDATED';
    END IF;
    
    -- Определяем измененные поля
    v_changed_fields := ARRAY[]::TEXT[];
    IF NEW.title != OLD.title THEN v_changed_fields := array_append(v_changed_fields, 'title'); END IF;
    IF NEW.description != OLD.description OR (NEW.description IS NULL AND OLD.description IS NOT NULL) OR (NEW.description IS NOT NULL AND OLD.description IS NULL) THEN 
        v_changed_fields := array_append(v_changed_fields, 'description'); 
    END IF;
    IF NEW.type != OLD.type THEN v_changed_fields := array_append(v_changed_fields, 'type'); END IF;
    IF NEW.priority != OLD.priority THEN v_changed_fields := array_append(v_changed_fields, 'priority'); END IF;
    IF NEW.preconditions != OLD.preconditions OR (NEW.preconditions IS NULL AND OLD.preconditions IS NOT NULL) OR (NEW.preconditions IS NOT NULL AND OLD.preconditions IS NULL) THEN 
        v_changed_fields := array_append(v_changed_fields, 'preconditions'); 
    END IF;
    IF NEW.steps != OLD.steps THEN v_changed_fields := array_append(v_changed_fields, 'steps'); END IF;
    IF NEW.expected_result != OLD.expected_result THEN v_changed_fields := array_append(v_changed_fields, 'expected_result'); END IF;
    IF NEW.test_data != OLD.test_data OR (NEW.test_data IS NULL AND OLD.test_data IS NOT NULL) OR (NEW.test_data IS NOT NULL AND OLD.test_data IS NULL) THEN 
        v_changed_fields := array_append(v_changed_fields, 'test_data'); 
    END IF;
    IF NEW.automated != OLD.automated THEN v_changed_fields := array_append(v_changed_fields, 'automated'); END IF;
    
    -- Создаем версию только если есть изменения
    IF array_length(v_changed_fields, 1) > 0 OR v_change_type = 'STATUS_CHANGE' THEN
        PERFORM create_test_case_version(
            NEW.id,
            v_change_type,
            v_change_summary,
            v_changed_fields,
            COALESCE(NEW.updated_by, NEW.created_by)
        );
    END IF;
    
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER auto_create_version_on_update
    AFTER UPDATE ON test_cases
    FOR EACH ROW
    EXECUTE FUNCTION auto_create_test_case_version();

-- -----------------------------------------------------
-- Представление для истории версий
-- -----------------------------------------------------
CREATE OR REPLACE VIEW test_case_version_history AS
SELECT 
    tcv.*,
    tc.title as current_title,
    tc.status as current_status,
    pv.version_number as previous_version_number,
    pv.changed_by as previous_changed_by,
    pv.changed_at as previous_changed_at
FROM test_case_versions tcv
JOIN test_cases tc ON tcv.test_case_id = tc.id
LEFT JOIN test_case_versions pv ON tcv.previous_version_id = pv.id
ORDER BY tcv.test_case_id, tcv.version_number DESC;