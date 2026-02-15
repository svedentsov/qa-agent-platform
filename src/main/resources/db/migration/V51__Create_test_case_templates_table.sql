CREATE TABLE IF NOT EXISTS test_case_templates (
                                                   id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(255) NOT NULL,
    description TEXT,
    type VARCHAR(50) NOT NULL,
    category VARCHAR(50) NOT NULL,
    default_priority VARCHAR(20) DEFAULT 'MEDIUM',
    structure JSONB,
    prompt_template TEXT,
    examples JSONB,
    tags JSONB,
    is_default BOOLEAN DEFAULT FALSE,
    is_active BOOLEAN DEFAULT TRUE,
    created_by VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
                             );

CREATE INDEX IF NOT EXISTS idx_test_case_templates_type ON test_case_templates(type);
CREATE INDEX IF NOT EXISTS idx_test_case_templates_category ON test_case_templates(category);
CREATE UNIQUE INDEX IF NOT EXISTS idx_test_case_templates_unique_default
    ON test_case_templates(type)
    WHERE is_default = TRUE AND is_active = TRUE;

-- Используем ON CONFLICT DO NOTHING, чтобы миграция не падала при повторном запуске
INSERT INTO test_case_templates (name, description, type, category, default_priority, is_default, is_active, prompt_template)
VALUES
    ('Стандартный функциональный тест', 'Базовый шаблон', 'POSITIVE', 'FUNCTIONAL', 'MEDIUM', TRUE, TRUE,
     $$Создай детальный POSITIVE тест-кейс.

Контекст: {{context}}
Пункт: {{draftItem}}

Включи:
- Название
- Предусловия
- Шаги
- Ожидаемый результат$$),

    ('Негативный тест', 'Обработка ошибок', 'NEGATIVE', 'FUNCTIONAL', 'HIGH', TRUE, TRUE,
     $$Создай детальный NEGATIVE тест-кейс.

Контекст: {{context}}
Пункт: {{draftItem}}

Включи валидацию и коды ошибок.$$),

    ('Security тест', 'Тестирование безопасности', 'SECURITY', 'SECURITY', 'HIGH', TRUE, TRUE,
     $$Создай SECURITY тест-кейс (OWASP).

Контекст: {{context}}
Пункт: {{draftItem}}$$
    )
    ON CONFLICT DO NOTHING;