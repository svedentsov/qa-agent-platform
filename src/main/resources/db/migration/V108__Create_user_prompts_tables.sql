-- Миграция для создания таблиц подсистемы пользовательских промптов
-- Поддержка глобальных промптов пользователей с категориями и переменными

-- Таблица категорий промптов
CREATE TABLE IF NOT EXISTS prompt_categories (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id VARCHAR(255),
    name VARCHAR(255) NOT NULL,
    description TEXT,
    code VARCHAR(50),
    icon VARCHAR(50),
    color VARCHAR(20),
    sort_order INTEGER DEFAULT 0,
    is_system BOOLEAN DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

-- Индексы для категорий
CREATE INDEX IF NOT EXISTS idx_prompt_categories_user_id ON prompt_categories(user_id);
CREATE INDEX IF NOT EXISTS idx_prompt_categories_code ON prompt_categories(code);
CREATE INDEX IF NOT EXISTS idx_prompt_categories_is_system ON prompt_categories(is_system);

-- Уникальность кода для системных категорий
CREATE UNIQUE INDEX IF NOT EXISTS idx_prompt_categories_unique_code ON prompt_categories(code) WHERE code IS NOT NULL;

-- Таблица пользовательских промптов
CREATE TABLE IF NOT EXISTS user_prompts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id VARCHAR(255) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    category_id UUID REFERENCES prompt_categories(id) ON DELETE SET NULL,
    content TEXT NOT NULL,
    variables JSONB,
    usage_count BIGINT DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

-- Индексы для промптов
CREATE INDEX IF NOT EXISTS idx_user_prompts_user_id ON user_prompts(user_id);
CREATE INDEX IF NOT EXISTS idx_user_prompts_category_id ON user_prompts(category_id);
CREATE INDEX IF NOT EXISTS idx_user_prompts_usage_count ON user_prompts(usage_count DESC);

-- Полнотекстовый поиск по названию и содержимому промпта
CREATE INDEX IF NOT EXISTS idx_user_prompts_search ON user_prompts 
    USING GIN (to_tsvector('russian', name || ' ' || COALESCE(content, '')));

-- Триггер для обновления updated_at
CREATE OR REPLACE FUNCTION update_user_prompts_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trigger_user_prompts_updated_at
    BEFORE UPDATE ON user_prompts
    FOR EACH ROW
    EXECUTE FUNCTION update_user_prompts_updated_at();

CREATE TRIGGER trigger_prompt_categories_updated_at
    BEFORE UPDATE ON prompt_categories
    FOR EACH ROW
    EXECUTE FUNCTION update_user_prompts_updated_at();

-- Комментарии к таблицам
COMMENT ON TABLE prompt_categories IS 'Категории промптов: системные и пользовательские';
COMMENT ON TABLE user_prompts IS 'Глобальные промпты пользователей с поддержкой переменных';

COMMENT ON COLUMN prompt_categories.user_id IS 'ID пользователя-владельца. NULL для системных категорий';
COMMENT ON COLUMN prompt_categories.code IS 'Уникальный код для системных категорий';
COMMENT ON COLUMN prompt_categories.is_system IS 'Системные категории нельзя удалить';

COMMENT ON COLUMN user_prompts.variables IS 'JSON-схема переменных промпта';
COMMENT ON COLUMN user_prompts.usage_count IS 'Счётчик использований для сортировки по популярности';