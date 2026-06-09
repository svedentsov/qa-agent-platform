CREATE TABLE IF NOT EXISTS knowledge_decomposition_categories (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    key VARCHAR(80) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description TEXT NOT NULL,
    formation_rules TEXT,
    output_template_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    validation_rules_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    matching_hints_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    examples_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    default_fragment_type VARCHAR(80) NOT NULL,
    default_requirement_type VARCHAR(40),
    default_priority VARCHAR(40),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    scope_type VARCHAR(20) NOT NULL DEFAULT 'GLOBAL',
    space_id UUID REFERENCES knowledge_spaces(id) ON DELETE CASCADE,
    project_id UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_knowledge_decomposition_categories_key
        CHECK (key ~ '^[A-Z][A-Z0-9_]*$'),
    CONSTRAINT chk_knowledge_decomposition_categories_scope
        CHECK (scope_type IN ('GLOBAL', 'SPACE', 'PROJECT')),
    CONSTRAINT chk_knowledge_decomposition_categories_fragment_type
        CHECK (default_fragment_type IN (
            'OVERVIEW',
            'FEATURE_GOAL',
            'BUSINESS_RULE',
            'WORKFLOW',
            'INTEGRATION_FLOW',
            'INTEGRATION_EVENT',
            'API_CONTRACT',
            'CONFIGURATION',
            'DATA_CONTRACT',
            'TEST_DATA',
            'DEPENDENCY',
            'NON_FUNCTIONAL_REQUIREMENT',
            'OPEN_QUESTION',
            'REFERENCE',
            'REQUIREMENT'
        )),
    CONSTRAINT chk_knowledge_decomposition_categories_requirement_type
        CHECK (
            default_requirement_type IS NULL
            OR default_requirement_type IN (
                'FUNCTIONAL',
                'NON_FUNCTIONAL',
                'BUSINESS_RULE',
                'CONSTRAINT',
                'SECURITY',
                'PERFORMANCE',
                'USABILITY',
                'AVAILABILITY'
            )
        ),
    CONSTRAINT chk_knowledge_decomposition_categories_priority
        CHECK (
            default_priority IS NULL
            OR default_priority IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'OPTIONAL')
        ),
    CONSTRAINT chk_knowledge_decomposition_categories_scope_target
        CHECK (
            (scope_type = 'GLOBAL' AND space_id IS NULL AND project_id IS NULL)
            OR (scope_type = 'SPACE' AND space_id IS NOT NULL AND project_id IS NULL)
            OR (scope_type = 'PROJECT' AND project_id IS NOT NULL)
        )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_knowledge_decomposition_categories_global_key
    ON knowledge_decomposition_categories(key)
    WHERE scope_type = 'GLOBAL';

CREATE UNIQUE INDEX IF NOT EXISTS uq_knowledge_decomposition_categories_space_key
    ON knowledge_decomposition_categories(space_id, key)
    WHERE scope_type = 'SPACE' AND space_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_knowledge_decomposition_categories_project_key
    ON knowledge_decomposition_categories(project_id, key)
    WHERE scope_type = 'PROJECT' AND project_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_decomposition_categories_scope
    ON knowledge_decomposition_categories(scope_type, space_id, project_id, enabled, sort_order, name);

ALTER TABLE knowledge_analysis_fragments
    ADD COLUMN IF NOT EXISTS category_id UUID REFERENCES knowledge_decomposition_categories(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS category_key VARCHAR(80),
    ADD COLUMN IF NOT EXISTS artifact_payload_json JSONB NOT NULL DEFAULT '{}'::jsonb;

CREATE INDEX IF NOT EXISTS idx_knowledge_analysis_fragments_run_category
    ON knowledge_analysis_fragments(run_id, category_key);

ALTER TABLE knowledge_pages
    ADD COLUMN IF NOT EXISTS decomposition_category_id UUID REFERENCES knowledge_decomposition_categories(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS decomposition_category_key VARCHAR(80),
    ADD COLUMN IF NOT EXISTS artifact_payload_json JSONB NOT NULL DEFAULT '{}'::jsonb;

CREATE INDEX IF NOT EXISTS idx_knowledge_pages_decomposition_category
    ON knowledge_pages(decomposition_category_key)
    WHERE decomposition_category_key IS NOT NULL;

INSERT INTO knowledge_decomposition_categories (
    key,
    name,
    description,
    formation_rules,
    output_template_json,
    validation_rules_json,
    matching_hints_json,
    examples_json,
    default_fragment_type,
    default_requirement_type,
    default_priority,
    sort_order,
    scope_type
)
VALUES
    ('FEATURE_GOAL', 'Цель функции', 'Цель, назначение или пользовательская ценность продуктовой возможности.', 'Один фрагмент должен описывать одну цель или ожидаемый результат. Не смешивать детали реализации, если они не определяют саму цель.', '{"goal":"","benefit":"","successCriteria":[]}'::jsonb, '{"requiredAny":["goal","benefit"]}'::jsonb, '{"keywords":["goal","objective","purpose","цель","назначение","результат","ценность"]}'::jsonb, '["Пользователь должен видеть статус оплаты после оформления заказа."]'::jsonb, 'FEATURE_GOAL', 'FUNCTIONAL', 'MEDIUM', 10, 'GLOBAL'),
    ('BUSINESS_RULE', 'Бизнес-правило', 'Правила, проверки, ограничения и условное бизнес-поведение.', 'Один фрагмент должен описывать одно правило или тесно связанную группу правил. Сохранять условия, действия и исключения.', '{"condition":"","action":"","exceptions":[]}'::jsonb, '{"requiredAny":["condition","action"]}'::jsonb, '{"keywords":["rule","condition","validation","limit","правило","условие","валидация","ограничение"]}'::jsonb, '["Скидка применяется только если сумма заказа больше 5000 рублей."]'::jsonb, 'BUSINESS_RULE', 'BUSINESS_RULE', 'HIGH', 20, 'GLOBAL'),
    ('WORKFLOW', 'Процесс', 'Пользовательский или системный процесс с упорядоченными шагами и ожидаемым результатом.', 'Последовательность должна оставаться проверяемой. API-контракты, события и конфигурацию выделять отдельно, если они самостоятельны.', '{"actors":[],"steps":[],"expectedResult":""}'::jsonb, '{"requiredAny":["steps","expectedResult"]}'::jsonb, '{"keywords":["workflow","scenario","flow","steps","процесс","сценарий","шаги","последовательность"]}'::jsonb, '["Пользователь оформляет заказ, оплачивает его и получает подтверждение."]'::jsonb, 'WORKFLOW', 'FUNCTIONAL', 'HIGH', 30, 'GLOBAL'),
    ('INTEGRATION_FLOW', 'Интеграционный поток', 'Синхронизация между системами, внешние вызовы и интеграционное поведение.', 'Фиксировать источник, получателя, триггер, краткое описание payload и обработку ошибок, если они есть в источнике.', '{"source":"","target":"","trigger":"","payload":"","failureHandling":""}'::jsonb, '{"requiredAny":["source","target","trigger"]}'::jsonb, '{"keywords":["integration","sync","external system","интеграция","синхронизация","внешняя система"]}'::jsonb, '["Сервис заказов отправляет данные платежному шлюзу после подтверждения корзины."]'::jsonb, 'INTEGRATION_FLOW', 'FUNCTIONAL', 'HIGH', 40, 'GLOBAL'),
    ('INTEGRATION_EVENT', 'Интеграционное событие', 'Асинхронные события, топики, очереди и контракты event payload.', 'Один фрагмент должен описывать одно событие или топик либо тесно связанную пару событий. Сохранять имя топика и поля payload.', '{"eventName":"","topic":"","producer":"","consumer":"","payload":{}}'::jsonb, '{"requiredAny":["eventName","topic","payload"]}'::jsonb, '{"keywords":["event","topic","queue","kafka","rabbit","событие","топик","очередь","сообщение"]}'::jsonb, '["В топик payment.created публикуется событие с paymentId и status."]'::jsonb, 'INTEGRATION_EVENT', 'FUNCTIONAL', 'HIGH', 50, 'GLOBAL'),
    ('API_CONTRACT', 'API-контракт', 'Контракты REST, GraphQL или RPC endpoints, payload и правила ответа.', 'Один фрагмент должен описывать один endpoint или операцию. Сохранять method, path, request, response и ошибки.', '{"method":"","path":"","request":{},"response":{},"errors":[]}'::jsonb, '{"requiredAny":["method","path","request","response"]}'::jsonb, '{"keywords":["api","endpoint","request","response","rest","graphql","запрос","ответ","эндпоинт","контракт"]}'::jsonb, '["POST /api/payments принимает сумму и возвращает paymentId."]'::jsonb, 'API_CONTRACT', 'FUNCTIONAL', 'HIGH', 60, 'GLOBAL'),
    ('CONFIGURATION', 'Конфигурация', 'Настройки, параметры, feature flags и эксплуатационные лимиты.', 'Фиксировать имя параметра, значение по умолчанию, допустимые значения и влияние. Не смешивать несвязанные настройки.', '{"parameter":"","defaultValue":"","allowedValues":[],"impact":""}'::jsonb, '{"requiredAny":["parameter","defaultValue","allowedValues"]}'::jsonb, '{"keywords":["config","setting","parameter","feature flag","конфиг","настройка","параметр","лимит"]}'::jsonb, '["payment.timeout.seconds по умолчанию равен 30."]'::jsonb, 'CONFIGURATION', 'CONSTRAINT', 'MEDIUM', 70, 'GLOBAL'),
    ('DATA_CONTRACT', 'Контракт данных', 'Требования к DTO, схеме, payload и модели данных.', 'Держать схему и ограничения полей вместе. Сохранять обязательные поля и заметки о совместимости.', '{"entity":"","fields":[],"requiredFields":[],"compatibilityNotes":""}'::jsonb, '{"requiredAny":["entity","fields","requiredFields"]}'::jsonb, '{"keywords":["contract","schema","payload","dto","json","data model","контракт","схема","модель данных","поле"]}'::jsonb, '["OrderDto содержит orderId, status и totalAmount."]'::jsonb, 'DATA_CONTRACT', 'FUNCTIONAL', 'HIGH', 80, 'GLOBAL'),
    ('TEST_DATA', 'Тестовые данные', 'Фикстуры, примеры, граничные значения и входные данные для data-driven тестирования.', 'Сохранять точные значения примеров, когда это возможно. Отделять переиспользуемые фикстуры от разовых примеров.', '{"dataset":"","records":[],"constraints":[]}'::jsonb, '{"requiredAny":["dataset","records","constraints"]}'::jsonb, '{"keywords":["test data","fixture","sample","тестовые данные","пример данных","фикстура","граничное значение"]}'::jsonb, '["Для проверки лимита использовать заказ на 5000 и 5001 рублей."]'::jsonb, 'TEST_DATA', 'CONSTRAINT', 'MEDIUM', 90, 'GLOBAL'),
    ('NON_FUNCTIONAL_REQUIREMENT', 'Нефункциональное требование', 'Ограничения производительности, безопасности, доступности, удобства и надежности.', 'Фиксировать измеримый порог, область действия и условия измерения, если они есть.', '{"qualityAttribute":"","threshold":"","scope":"","measurement":""}'::jsonb, '{"requiredAny":["qualityAttribute","threshold"]}'::jsonb, '{"keywords":["sla","latency","performance","security","availability","нагрузка","доступность","безопасность","надежность","производительность"]}'::jsonb, '["Ответ API должен занимать не более 300 мс при p95."]'::jsonb, 'NON_FUNCTIONAL_REQUIREMENT', 'NON_FUNCTIONAL', 'HIGH', 100, 'GLOBAL'),
    ('OPEN_QUESTION', 'Открытый вопрос', 'Нерешенные вопросы, TBD и неясные требования, требующие проверки человеком.', 'Явно сохранять вопрос и недостающее решение. Не помечать как источник тестовой модели, пока вопрос не уточнен.', '{"question":"","missingDecision":"","impact":""}'::jsonb, '{"requiredAny":["question","missingDecision"]}'::jsonb, '{"keywords":["open question","question","todo","tbd","вопрос","неясно","уточнить","решение"]}'::jsonb, '["Неясно, кто подтверждает возврат средств после отмены заказа."]'::jsonb, 'OPEN_QUESTION', NULL, 'LOW', 110, 'GLOBAL'),
    ('REFERENCE', 'Справочная информация', 'Глоссарий, приложения, вспомогательные заметки и справочный контент.', 'Сохранять полезный контекст, но не считать его проверяемым требованием без явного поведения.', '{"referenceType":"","summary":"","links":[]}'::jsonb, '{"requiredAny":["referenceType","summary"]}'::jsonb, '{"keywords":["reference","appendix","glossary","ссылка","глоссарий","справочник","справка","приложение"]}'::jsonb, '["Глоссарий определяет термин abandoned cart."]'::jsonb, 'REFERENCE', NULL, 'OPTIONAL', 120, 'GLOBAL'),
    ('REQUIREMENT', 'Требование', 'Общее проверяемое требование, которое не подходит под более точную категорию.', 'Использовать только когда специализированная категория не подходит. Фрагмент должен оставаться полным и проверяемым.', '{"requirement":"","acceptanceHints":[]}'::jsonb, '{"requiredAny":["requirement"]}'::jsonb, '{"keywords":["requirement","must","should","должен","требование","проверяемость"]}'::jsonb, '["Система должна сохранять историю изменений заказа."]'::jsonb, 'REQUIREMENT', 'FUNCTIONAL', 'MEDIUM', 130, 'GLOBAL')
ON CONFLICT DO NOTHING;

COMMENT ON TABLE knowledge_decomposition_categories IS 'Configurable artifact categories used by knowledge decomposition agents.';
COMMENT ON COLUMN knowledge_decomposition_categories.formation_rules IS 'Human-readable rules for forming a fragment in this category.';
COMMENT ON COLUMN knowledge_decomposition_categories.output_template_json IS 'Structured template expected from extraction agents for this category.';
COMMENT ON COLUMN knowledge_decomposition_categories.validation_rules_json IS 'Machine-readable validation hints for category-specific review.';
COMMENT ON COLUMN knowledge_decomposition_categories.matching_hints_json IS 'Keywords and patterns used by fallback classification.';
COMMENT ON COLUMN knowledge_analysis_fragments.category_key IS 'Decomposition category selected for the preview fragment.';
COMMENT ON COLUMN knowledge_pages.decomposition_category_key IS 'Decomposition category persisted from an analysis fragment.';
