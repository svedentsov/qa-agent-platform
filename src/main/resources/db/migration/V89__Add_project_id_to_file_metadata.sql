-- Добавляем поле project_id в таблицу file_metadata для привязки файлов к проектам тест-кейсов
ALTER TABLE file_metadata ADD COLUMN IF NOT EXISTS project_id UUID;

-- Добавляем внешний ключ к таблице test_case_projects
ALTER TABLE file_metadata 
ADD CONSTRAINT fk_file_metadata_project 
FOREIGN KEY (project_id) REFERENCES test_case_projects(id) ON DELETE SET NULL;

-- Создаем индекс для быстрого поиска файлов по проекту
CREATE INDEX IF NOT EXISTS idx_file_metadata_project_id ON file_metadata(project_id);