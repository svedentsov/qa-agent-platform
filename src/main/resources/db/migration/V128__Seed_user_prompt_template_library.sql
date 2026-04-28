-- Seed library for system prompt templates shown to every user.

ALTER TABLE user_prompts
    ADD COLUMN IF NOT EXISTS is_system_template BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE user_prompts
    ADD COLUMN IF NOT EXISTS tags TEXT[] NOT NULL DEFAULT '{}';

CREATE INDEX IF NOT EXISTS idx_user_prompts_is_system_template
    ON user_prompts(is_system_template);

CREATE INDEX IF NOT EXISTS idx_user_prompts_tags
    ON user_prompts USING GIN(tags);

CREATE UNIQUE INDEX IF NOT EXISTS idx_user_prompts_system_template_name
    ON user_prompts(name)
    WHERE is_system_template = TRUE;

WITH system_categories(name, description, code, icon, color, sort_order) AS (
    VALUES
        ('Генерация тестов', 'Промпты для генерации тест-кейсов и тест-сценариев', 'test-generation', 'flask', '#4CAF50', 1),
        ('Анализ', 'Промпты для анализа требований, покрытия, рисков и качества', 'analysis', 'chart', '#2196F3', 2),
        ('Чат', 'Промпты для общения с AI-помощником и рабочих коммуникаций', 'chat', 'message-square', '#FF9800', 3),
        ('Качество', 'Промпты для оценки качества тестирования, ревью и отчетности', 'quality', 'check-circle', '#9C27B0', 4),
        ('Пользовательская', 'Пользовательские промпты', 'custom', 'star', '#607D8B', 5)
)
INSERT INTO prompt_categories (name, description, code, icon, color, sort_order, is_system)
SELECT name, description, code, icon, color, sort_order, TRUE
FROM system_categories category_seed
WHERE NOT EXISTS (
    SELECT 1
    FROM prompt_categories existing
    WHERE existing.code = category_seed.code
);

WITH templates(sort_order, name, description, category_code, variable_names, content, tags) AS (
    VALUES
        (1, 'Happy path test cases', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['requirement','user_role','system_context'], $$Сгенерируй happy path тест-кейсы для требования: {{requirement}}. Роль пользователя: {{user_role}}. Контекст системы: {{system_context}}. Для каждого теста укажи предусловия, шаги, ожидаемый результат и приоритет.$$, ARRAY['testing','happy-path','requirements']),
        (2, 'Negative test cases', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['feature','constraints','known_risks'], $$Подготовь негативные тест-кейсы для функции {{feature}}. Учти ограничения: {{constraints}}. Особое внимание удели рискам: {{known_risks}}. Верни список сценариев с ожидаемыми ошибками и проверками сообщений.$$, ARRAY['testing','negative','risks']),
        (3, 'Boundary value analysis', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['field_name','field_type','limits'], $$Проведи анализ граничных значений для поля {{field_name}} типа {{field_type}}. Ограничения: {{limits}}. Сформируй набор тестов для min, max, below min, above max, empty, null и некорректного формата.$$, ARRAY['testing','boundary','data']),
        (4, 'Equivalence classes', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['input_domain','business_rules'], $$Раздели входную область {{input_domain}} на классы эквивалентности. Бизнес-правила: {{business_rules}}. Для каждого класса предложи минимум один позитивный и один негативный тест.$$, ARRAY['testing','analysis','data']),
        (5, 'Regression checklist', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['changed_area','release_scope','critical_flows'], $$Составь регрессионный чек-лист для изменения в области {{changed_area}}. Скоуп релиза: {{release_scope}}. Критичные потоки: {{critical_flows}}. Раздели проверки на smoke, core regression и extended regression.$$, ARRAY['testing','regression','release']),
        (6, 'Exploratory testing charter', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['feature','timebox','quality_risks'], $$Создай charter для exploratory testing функции {{feature}} на {{timebox}}. Фокусные риски: {{quality_risks}}. Укажи миссию, области исследования, эвристики, данные и критерии остановки.$$, ARRAY['testing','exploratory','risks']),
        (7, 'Gherkin scenarios', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['user_story','acceptance_criteria'], $$Преобразуй user story {{user_story}} и критерии приемки {{acceptance_criteria}} в Gherkin-сценарии. Используй Given/When/Then, добавь позитивные, негативные и граничные сценарии.$$, ARRAY['testing','gherkin','bdd']),
        (8, 'Test data matrix', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['scenario','entities','constraints'], $$Построй матрицу тестовых данных для сценария {{scenario}}. Сущности: {{entities}}. Ограничения: {{constraints}}. Для каждого набора данных укажи цель, значения полей и ожидаемый результат.$$, ARRAY['testing','test-data','matrix']),
        (9, 'Mobile compatibility checklist', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['screen_or_feature','supported_devices'], $$Составь чек-лист мобильной совместимости для {{screen_or_feature}}. Поддерживаемые устройства и браузеры: {{supported_devices}}. Включи layout, touch interactions, keyboard, orientation, network conditions и accessibility.$$, ARRAY['testing','mobile','accessibility']),
        (10, 'Release smoke suite', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['release_name','core_user_journeys'], $$Сформируй smoke suite для релиза {{release_name}}. Ключевые пользовательские пути: {{core_user_journeys}}. Верни компактный набор проверок, который можно выполнить за 30-60 минут.$$, ARRAY['testing','smoke','release']),
        (11, 'Requirement ambiguity review', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['requirement_text'], $$Проанализируй требование на неоднозначности: {{requirement_text}}. Найди скрытые предположения, непроверяемые формулировки, конфликтующие условия и вопросы к аналитику.$$, ARRAY['analysis','requirements','quality']),
        (12, 'Risk-based testing plan', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['feature','impact','likelihood','constraints'], $$Составь risk-based testing plan для {{feature}}. Влияние: {{impact}}. Вероятность дефектов: {{likelihood}}. Ограничения: {{constraints}}. Приоритизируй проверки по риску и объясни выбор.$$, ARRAY['analysis','risk-based-testing','risks']),
        (13, 'Coverage gap analysis', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['requirements','existing_tests'], $$Сравни требования {{requirements}} с существующими тестами {{existing_tests}}. Найди пробелы покрытия, избыточные тесты и проверки, которые стоит автоматизировать в первую очередь.$$, ARRAY['analysis','coverage','automation']),
        (14, 'Defect root cause hypothesis', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['bug_report','logs','recent_changes'], $$Построй гипотезы первопричины дефекта. Баг-репорт: {{bug_report}}. Логи: {{logs}}. Последние изменения: {{recent_changes}}. Укажи вероятности, необходимые проверки и быстрый план диагностики.$$, ARRAY['analysis','defects','root-cause']),
        (15, 'Flaky test triage', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['test_name','failure_history','environment'], $$Проанализируй flaky test {{test_name}}. История падений: {{failure_history}}. Окружение: {{environment}}. Раздели причины на test code, product code, data, infra и timing.$$, ARRAY['analysis','flaky-tests','stability']),
        (16, 'Test quality review', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['test_case','quality_criteria'], $$Проведи ревью тест-кейса {{test_case}} по критериям {{quality_criteria}}. Оцени ясность, атомарность, проверяемость, воспроизводимость, данные, ожидаемые результаты и поддержку регрессии.$$, ARRAY['quality','review','test-case']),
        (17, 'Bug report enhancer', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['raw_bug_report','product_area'], $$Улучши баг-репорт: {{raw_bug_report}}. Область продукта: {{product_area}}. Добавь заголовок, окружение, шаги, фактический результат, ожидаемый результат, severity, priority и диагностические вопросы.$$, ARRAY['quality','bug-report','defects']),
        (18, 'Acceptance criteria audit', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['acceptance_criteria','definition_of_done'], $$Проверь критерии приемки {{acceptance_criteria}} на полноту и тестируемость. Definition of Done: {{definition_of_done}}. Предложи уточнения и недостающие критерии.$$, ARRAY['quality','acceptance-criteria','requirements']),
        (19, 'QA sign-off summary', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['release_scope','test_results','open_risks'], $$Подготовь QA sign-off summary. Скоуп: {{release_scope}}. Результаты тестов: {{test_results}}. Открытые риски: {{open_risks}}. Заверши рекомендацией Go/No-Go/Go with risks.$$, ARRAY['quality','release','sign-off']),
        (20, 'Test debt report', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['test_suite','pain_points','maintenance_cost'], $$Сформируй отчет о тестовом техдолге для {{test_suite}}. Болевые точки: {{pain_points}}. Стоимость поддержки: {{maintenance_cost}}. Предложи план снижения долга по итерациям.$$, ARRAY['quality','test-debt','maintenance']),
        (21, 'REST Assured test skeleton', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['endpoint','method','request_body','expected_status'], $$Сгенерируй Java/RestAssured тест для {{method}} {{endpoint}}. Тело запроса: {{request_body}}. Ожидаемый статус: {{expected_status}}. Добавь проверки schema, headers и ключевых полей ответа.$$, ARRAY['api','automation','rest-assured']),
        (22, 'WebTestClient integration test', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['controller_method','request_example','response_example'], $$Сгенерируй WebTestClient integration test для {{controller_method}}. Пример запроса: {{request_example}}. Пример ответа: {{response_example}}. Покрой успешный сценарий и одну ошибку валидации.$$, ARRAY['api','automation','webtestclient']),
        (23, 'OpenAPI contract test', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['openapi_fragment','base_url'], $$На основе OpenAPI-фрагмента {{openapi_fragment}} подготовь contract tests для {{base_url}}. Проверь обязательные поля, типы, коды ответа и backward compatibility.$$, ARRAY['api','contract-testing','openapi']),
        (24, 'DTO breaking change check', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['old_dto','new_dto'], $$Сравни старую DTO {{old_dto}} и новую DTO {{new_dto}}. Найди breaking changes, изменения nullability, переименования, удаленные поля и риск для клиентов API.$$, ARRAY['api','contracts','analysis']),
        (25, 'SQL migration review', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['migration_sql','database'], $$Проведи ревью SQL-миграции для {{database}}: {{migration_sql}}. Проверь идемпотентность, индексы, rollback-риск, блокировки, default values и совместимость с существующими данными.$$, ARRAY['database','migration','review']),
        (26, 'Mock data generator', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['schema','count','edge_cases'], $$Сгенерируй {{count}} моковых объектов по схеме {{schema}}. Добавь edge cases: {{edge_cases}}. Верни JSON-массив и краткое объяснение покрытия данных.$$, ARRAY['test-data','mock-data','json']),
        (27, 'API error matrix', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['endpoint','auth_rules','validation_rules'], $$Построй матрицу ошибок для endpoint {{endpoint}}. Правила авторизации: {{auth_rules}}. Правила валидации: {{validation_rules}}. Включи 400, 401, 403, 404, 409, 422 и 500-like fallback.$$, ARRAY['api','errors','testing']),
        (28, 'Automation candidate selector', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['manual_tests','execution_frequency','stability'], $$Оцени ручные тесты {{manual_tests}} как кандидаты на автоматизацию. Частота выполнения: {{execution_frequency}}. Стабильность продукта: {{stability}}. Верни приоритет, сложность и ожидаемый ROI.$$, ARRAY['automation','roi','analysis']),
        (29, 'RBAC test cases', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['roles','permissions','resource'], $$Сгенерируй RBAC тесты для ресурса {{resource}}. Роли: {{roles}}. Разрешения: {{permissions}}. Проверь allowed, denied, privilege escalation и cross-tenant access.$$, ARRAY['security','rbac','testing']),
        (30, 'IDOR attack simulation', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['endpoint','user_a_data','user_b_data'], $$Подготовь сценарий проверки IDOR для {{endpoint}}. Данные пользователя A: {{user_a_data}}. Данные пользователя B: {{user_b_data}}. Опиши шаги атаки, ожидаемую защиту и автоматизированные проверки.$$, ARRAY['security','idor','api']),
        (31, 'Prompt injection test set', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['assistant_goal','protected_data'], $$Составь набор тестов на prompt injection для ассистента с целью {{assistant_goal}}. Защищенные данные: {{protected_data}}. Включи jailbreak, instruction override, data exfiltration и indirect injection.$$, ARRAY['security','prompt-injection','ai']),
        (32, 'PII exposure review', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['feature','data_fields','logs_or_payloads'], $$Проверь риск утечки PII для {{feature}}. Поля данных: {{data_fields}}. Логи или payloads: {{logs_or_payloads}}. Найди чувствительные поля и предложи маскирование.$$, ARRAY['security','privacy','pii']),
        (33, 'SAST findings prioritizer', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['sast_report','business_context'], $$Приоритизируй SAST-находки {{sast_report}} с учетом бизнес-контекста {{business_context}}. Раздели на critical/high/medium/low, убери вероятные false positives и предложи first fixes.$$, ARRAY['security','sast','prioritization']),
        (34, 'Security acceptance checklist', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['feature','security_requirements'], $$Составь security acceptance checklist для {{feature}}. Требования безопасности: {{security_requirements}}. Включи auth, authorization, input validation, audit, rate limits и secrets handling.$$, ARRAY['security','acceptance-criteria','checklist']),
        (35, 'Knowledge gap analyzer', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['unanswered_queries','knowledge_sources'], $$Проанализируй запросы без ответа: {{unanswered_queries}}. Источники знаний: {{knowledge_sources}}. Сгруппируй gaps по темам, предложи документы для добавления и приоритет.$$, ARRAY['rag','knowledge-base','analysis']),
        (36, 'RAG evaluation questions', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['document_title','document_content'], $$Сгенерируй evaluation questions для RAG по документу {{document_title}}. Контент: {{document_content}}. Добавь factual, multi-hop, ambiguous и out-of-scope вопросы с ожидаемыми ответами.$$, ARRAY['rag','evaluation','testing']),
        (37, 'Citation quality review', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['answer','citations','source_chunks'], $$Оцени качество цитирования ответа {{answer}}. Цитаты: {{citations}}. Исходные фрагменты: {{source_chunks}}. Найди неподтвержденные утверждения и неверные ссылки.$$, ARRAY['rag','citations','quality']),
        (38, 'Document consistency check', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['document_a','document_b'], $$Сравни документы на противоречия. Документ A: {{document_a}}. Документ B: {{document_b}}. Выдели совпадения, конфликты, устаревшие утверждения и рекомендации по кураторству.$$, ARRAY['knowledge-base','consistency','analysis']),
        (39, 'Query rewrite variants', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'chat', ARRAY['user_query','domain_terms'], $$Перепиши запрос пользователя {{user_query}} для улучшения поиска в базе знаний. Доменные термины: {{domain_terms}}. Верни 5 вариантов: literal, semantic, broad, narrow и troubleshooting.$$, ARRAY['rag','search','chat']),
        (40, 'RAG answer critique', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['question','answer','retrieved_context'], $$Проведи критику RAG-ответа. Вопрос: {{question}}. Ответ: {{answer}}. Контекст: {{retrieved_context}}. Оцени groundedness, полноту, точность, лаконичность и риск hallucination.$$, ARRAY['rag','quality','critique']),
        (41, 'Support answer draft', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'chat', ARRAY['customer_issue','product_context','tone'], $$Подготовь ответ пользователю на проблему {{customer_issue}}. Контекст продукта: {{product_context}}. Тон: {{tone}}. Ответ должен быть понятным, коротким и содержать следующий шаг.$$, ARRAY['chat','support','communication']),
        (42, 'Clarifying questions', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'chat', ARRAY['user_request','missing_context'], $$Для запроса {{user_request}} сформулируй до 5 уточняющих вопросов. Недостающий контекст: {{missing_context}}. Вопросы должны быстро снять неопределенность и не дублировать друг друга.$$, ARRAY['chat','requirements','questions']),
        (43, 'Technical explanation', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'chat', ARRAY['technical_topic','audience_level'], $$Объясни тему {{technical_topic}} для аудитории уровня {{audience_level}}. Дай краткое объяснение, пример, типичную ошибку и практический совет.$$, ARRAY['chat','explanation','education']),
        (44, 'Meeting summary to actions', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'chat', ARRAY['meeting_notes','project_name'], $$Преобразуй заметки встречи {{meeting_notes}} по проекту {{project_name}} в summary, decisions, action items, owners, due dates и open questions.$$, ARRAY['chat','meeting','actions']),
        (45, 'Release communication', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'chat', ARRAY['release_changes','audience','risks'], $$Подготовь сообщение о релизе для {{audience}}. Изменения: {{release_changes}}. Риски: {{risks}}. Сделай версию для Slack/Teams и короткую версию для changelog.$$, ARRAY['chat','release','communication']),
        (46, 'Incident status update', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'chat', ARRAY['incident_summary','current_status','eta'], $$Сформулируй статус-апдейт по инциденту. Summary: {{incident_summary}}. Текущий статус: {{current_status}}. ETA: {{eta}}. Отдели факты от предположений.$$, ARRAY['chat','incident','status']),
        (47, 'Performance test plan', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['feature','load_profile','sla'], $$Составь performance test plan для {{feature}}. Профиль нагрузки: {{load_profile}}. SLA/SLO: {{sla}}. Опиши сценарии, метрики, данные, ramp-up, thresholds и критерии остановки.$$, ARRAY['performance','quality','testing']),
        (48, 'N+1 query review', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['code_fragment','data_model'], $$Проверь код на риск N+1 запросов. Код: {{code_fragment}}. Модель данных: {{data_model}}. Укажи проблемные места, как воспроизвести и варианты исправления.$$, ARRAY['performance','database','review']),
        (49, 'Latency regression analysis', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['baseline_metrics','current_metrics','recent_changes'], $$Проанализируй регрессию latency. Baseline: {{baseline_metrics}}. Current: {{current_metrics}}. Изменения: {{recent_changes}}. Найди вероятные причины и план проверки.$$, ARRAY['performance','latency','analysis']),
        (50, 'Resilience scenarios', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'test-generation', ARRAY['service','dependencies','failure_modes'], $$Сгенерируй resilience-сценарии для сервиса {{service}}. Зависимости: {{dependencies}}. Failure modes: {{failure_modes}}. Включи timeout, retry, circuit breaker, partial outage и recovery.$$, ARRAY['reliability','resilience','testing']),
        (51, 'Agent run evaluation', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['agent_name','run_input','run_output','rubric'], $$Оцени запуск агента {{agent_name}}. Вход: {{run_input}}. Выход: {{run_output}}. Рубрика: {{rubric}}. Верни score, verdict, сильные стороны, ошибки и рекомендации.$$, ARRAY['agentops','evaluation','quality']),
        (52, 'Agent prompt improvement', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['agent_prompt','failure_examples','target_behavior'], $$Предложи улучшения промпта агента. Текущий промпт: {{agent_prompt}}. Примеры неудач: {{failure_examples}}. Целевое поведение: {{target_behavior}}. Верни diff-like рекомендации и новый вариант.$$, ARRAY['agentops','prompt-engineering','analysis']),
        (53, 'Evaluation model rubric', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['task_type','quality_dimensions','score_scale'], $$Создай rubric для evaluation model. Тип задачи: {{task_type}}. Измерения качества: {{quality_dimensions}}. Шкала: {{score_scale}}. Опиши уровни оценки и признаки fail/pass.$$, ARRAY['agentops','rubric','evaluation']),
        (54, 'Agent capability card', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'chat', ARRAY['agent_name','capabilities','limitations'], $$Составь capability card для агента {{agent_name}}. Возможности: {{capabilities}}. Ограничения: {{limitations}}. Добавь intended use, inputs, outputs, failure modes и escalation rules.$$, ARRAY['agentops','chat','documentation']),
        (55, 'Pipeline decomposition', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['business_goal','available_agents','constraints'], $$Разложи бизнес-цель {{business_goal}} на multi-agent pipeline. Доступные агенты: {{available_agents}}. Ограничения: {{constraints}}. Укажи этапы, входы/выходы, зависимости и quality gates.$$, ARRAY['agentops','pipeline','analysis']),
        (56, 'AgentOps incident postmortem', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['incident','timeline','impact'], $$Подготовь postmortem для AgentOps-инцидента. Инцидент: {{incident}}. Timeline: {{timeline}}. Impact: {{impact}}. Добавь root cause, contributing factors, corrective actions и prevention checks.$$, ARRAY['agentops','incident','postmortem']),
        (57, 'Jira bug creation', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'chat', ARRAY['bug_summary','steps','environment','severity'], $$Подготовь Jira bug ticket. Summary: {{bug_summary}}. Steps: {{steps}}. Environment: {{environment}}. Severity: {{severity}}. Добавь labels, components, acceptance criteria и attachments checklist.$$, ARRAY['tms','jira','bug-report']),
        (58, 'Confluence test report', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'quality', ARRAY['test_cycle','results','risks'], $$Сформируй Confluence-отчет по тестовому циклу {{test_cycle}}. Результаты: {{results}}. Риски: {{risks}}. Структура: overview, scope, execution summary, defects, risks, next steps.$$, ARRAY['tms','confluence','report']),
        (59, 'Test case migration mapping', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['legacy_test_case','target_format'], $$Преобразуй legacy test case {{legacy_test_case}} в формат {{target_format}}. Сохрани intent, steps, expected results, priority, tags и traceability links.$$, ARRAY['tms','migration','test-case']),
        (60, 'Duplicate test case detector', 'Seed-шаблон из библиотеки примеров для быстрого старта.', 'analysis', ARRAY['test_case_a','test_case_b'], $$Сравни два тест-кейса на дублирование. A: {{test_case_a}}. B: {{test_case_b}}. Оцени semantic similarity, отличия в покрытии, риск удаления и рекомендацию merge/keep/delete.$$, ARRAY['tms','duplicates','analysis'])
),
prepared_templates AS (
    SELECT
        t.sort_order,
        t.name,
        t.description,
        c.id AS category_id,
        t.content,
        COALESCE(
            (
                SELECT jsonb_agg(
                    jsonb_build_object(
                        'name', variable_name,
                        'type', 'STRING',
                        'required', TRUE
                    )
                    ORDER BY variable_order
                )
                FROM unnest(t.variable_names) WITH ORDINALITY AS variables(variable_name, variable_order)
            ),
            '[]'::jsonb
        ) AS variables,
        t.tags
    FROM templates t
    LEFT JOIN prompt_categories c ON c.code = t.category_code
)
INSERT INTO user_prompts (
    user_id,
    name,
    description,
    category_id,
    content,
    variables,
    usage_count,
    is_system_template,
    tags,
    created_at,
    updated_at
)
SELECT
    '__system__',
    prepared.name,
    prepared.description,
    prepared.category_id,
    prepared.content,
    prepared.variables,
    0,
    TRUE,
    prepared.tags,
    CURRENT_TIMESTAMP - (prepared.sort_order || ' seconds')::INTERVAL,
    CURRENT_TIMESTAMP - (prepared.sort_order || ' seconds')::INTERVAL
FROM prepared_templates prepared
WHERE NOT EXISTS (
    SELECT 1
    FROM user_prompts existing
    WHERE existing.is_system_template = TRUE
      AND existing.name = prepared.name
);

COMMENT ON COLUMN user_prompts.is_system_template IS 'System seed template visible to every user and protected from direct user edits.';
COMMENT ON COLUMN user_prompts.tags IS 'Search and filtering tags for prompt templates.';
