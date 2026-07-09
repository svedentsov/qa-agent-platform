CREATE OR REPLACE FUNCTION pg_temp.comment_table_if_exists(_table_name text, _comment text)
RETURNS void
LANGUAGE plpgsql
AS $$
BEGIN
    IF to_regclass(format('public.%I', _table_name)) IS NOT NULL THEN
        EXECUTE format('COMMENT ON TABLE public.%I IS %L', _table_name, _comment);
    END IF;
END;
$$;

CREATE OR REPLACE FUNCTION pg_temp.comment_column_if_exists(_table_name text, _column_name text, _comment text)
RETURNS void
LANGUAGE plpgsql
AS $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = _table_name
          AND column_name = _column_name
    ) THEN
        EXECUTE format('COMMENT ON COLUMN public.%I.%I IS %L', _table_name, _column_name, _comment);
    END IF;
END;
$$;

SELECT pg_temp.comment_column_if_exists('agent_activity_log', 'activity_type', 'Тип активности агента. Допустимые значения: EDITING, VIEWING, COMMENTING, DELEGATING, APPROVING, TESTING, REVIEWING.');
SELECT pg_temp.comment_column_if_exists('agent_activity_log', 'details', 'Дополнительные детали активности в формате JSON.');
SELECT pg_temp.comment_column_if_exists('agent_activity_log', 'status', 'Статус сессии агента. Допустимые значения: ACTIVE, IDLE, DISCONNECTED.');
SELECT pg_temp.comment_column_if_exists('agent_activity_log', 'last_heartbeat', 'Время последнего heartbeat-сигнала от агента.');
SELECT pg_temp.comment_column_if_exists('requirements', 'type', 'Тип требования. Допустимые значения: FUNCTIONAL, NON_FUNCTIONAL, BUSINESS_RULE, CONSTRAINT, SECURITY, PERFORMANCE, USABILITY.');
SELECT pg_temp.comment_column_if_exists('requirements', 'priority', 'Приоритет требования. Допустимые значения: CRITICAL, HIGH, MEDIUM, LOW, OPTIONAL.');
SELECT pg_temp.comment_column_if_exists('requirements', 'source_type', 'Тип источника требования. Допустимые значения: FILE, KNOWLEDGE_BASE, MANUAL.');
SELECT pg_temp.comment_column_if_exists('requirements', 'status', 'Статус требования. Допустимые значения: NEW, APPROVED, REJECTED.');
SELECT pg_temp.comment_column_if_exists('requirement_test_case_links', 'link_type', 'Тип связи требования с тест-кейсом. Допустимые значения: COVERS, PARTIALLY_COVERS, RELATED.');
SELECT pg_temp.comment_column_if_exists('requirement_test_case_links', 'linked_by', 'Источник создания связи. Допустимые значения: AI, MANUAL.');
SELECT pg_temp.comment_column_if_exists('requirements', 'input_tokens', 'Количество входных токенов LLM, использованных при извлечении требования.');
SELECT pg_temp.comment_column_if_exists('requirements', 'output_tokens', 'Количество выходных токенов LLM, использованных при извлечении требования.');
SELECT pg_temp.comment_column_if_exists('prompt_categories', 'user_id', 'Идентификатор пользователя-владельца. NULL означает системную категорию.');
SELECT pg_temp.comment_column_if_exists('user_prompts', 'variables', 'JSON-схема переменных промпта.');
SELECT pg_temp.comment_table_if_exists('agentops_dashboard_snapshots', 'Кэшированные снимки агрегированной панели AgentOps.');
SELECT pg_temp.comment_column_if_exists('agentops_dashboard_snapshots', 'payload_json', 'Сериализованное содержимое ответа панели AgentOps.');
SELECT pg_temp.comment_column_if_exists('chat_messages', 'prompt_usages', 'Промпты, примененные к сообщению пользователя, в формате JSON с promptId, promptName, variables и renderedContentHash.');
SELECT pg_temp.comment_column_if_exists('user_prompts', 'is_system_template', 'Системный шаблон из базовой библиотеки, доступный всем пользователям и защищенный от прямого редактирования.');
SELECT pg_temp.comment_column_if_exists('user_prompts', 'tags', 'Теги для поиска и фильтрации шаблонов промптов.');
SELECT pg_temp.comment_column_if_exists('rag_audit_log', 'source_citations', 'Полный список структурированных цитат SourceCitation, включая текст, метаданные и версию, использованных для генерации ответа.');
SELECT pg_temp.comment_table_if_exists('knowledge_decomposition_runs', 'Запуски ручной декомпозиции крупных файлов базы знаний на тестируемые фрагменты требований.');
SELECT pg_temp.comment_column_if_exists('knowledge_pages', 'source_fragment_type', 'Тип исходного фрагмента: FULL_FILE для импортированной страницы файла, REQUIREMENT для созданных семантических фрагментов требований.');
SELECT pg_temp.comment_column_if_exists('knowledge_pages', 'test_model_source', 'Признак страниц, которые следует предпочитать как источники для генерации тестовой модели и трассируемости.');
SELECT pg_temp.comment_column_if_exists('knowledge_pages', 'source_page_id', 'Страница базы знаний, использованная как источник для созданных семантических фрагментов требований.');
SELECT pg_temp.comment_column_if_exists('knowledge_decomposition_runs', 'source_type', 'Тип источника запуска декомпозиции: FILE или PAGE.');
SELECT pg_temp.comment_column_if_exists('knowledge_decomposition_runs', 'source_id', 'Идентификатор источника запуска декомпозиции: file_id для FILE или knowledge_pages.id для PAGE.');
SELECT pg_temp.comment_column_if_exists('knowledge_pages', 'requirement_type', 'Классификация требования для декомпозированных страниц, используемых как источник тестовой модели.');
SELECT pg_temp.comment_column_if_exists('knowledge_pages', 'requirement_priority', 'Приоритет требования для декомпозированных страниц, используемых как источник тестовой модели.');
SELECT pg_temp.comment_column_if_exists('knowledge_pages', 'classification_confidence', 'Уверенность ИИ в классификации типа и приоритета требования, от 0.0 до 1.0.');
SELECT pg_temp.comment_column_if_exists('knowledge_pages', 'classification_reason', 'Краткое обоснование классификации требования.');
SELECT pg_temp.comment_table_if_exists('knowledge_analysis_fragments', 'Типизированные аналитические фрагменты, извлеченные при предпросмотре декомпозиции и сохраненных запусках.');
SELECT pg_temp.comment_table_if_exists('knowledge_decomposition_run_events', 'События временной шкалы запусков декомпозиции базы знаний.');
SELECT pg_temp.comment_table_if_exists('knowledge_decomposition_audit_logs', 'Выделенный журнал аудита действий конструктора аналитической декомпозиции: предпросмотр, ревью, объединение, разделение, генерация и сохранение.');
SELECT pg_temp.comment_table_if_exists('knowledge_decomposition_categories', 'Настраиваемые категории артефактов, используемые агентами декомпозиции базы знаний.');
SELECT pg_temp.comment_column_if_exists('knowledge_decomposition_categories', 'formation_rules', 'Человекочитаемые правила формирования фрагмента в этой категории.');
SELECT pg_temp.comment_column_if_exists('knowledge_decomposition_categories', 'output_template_json', 'Структурированный шаблон, ожидаемый от агентов извлечения для этой категории.');
SELECT pg_temp.comment_column_if_exists('knowledge_decomposition_categories', 'validation_rules_json', 'Машиночитаемые подсказки валидации для ревью конкретной категории.');
SELECT pg_temp.comment_column_if_exists('knowledge_decomposition_categories', 'matching_hints_json', 'Ключевые слова и паттерны, используемые резервной классификацией.');
SELECT pg_temp.comment_column_if_exists('knowledge_analysis_fragments', 'category_key', 'Категория декомпозиции, выбранная для фрагмента предпросмотра.');
SELECT pg_temp.comment_column_if_exists('knowledge_pages', 'decomposition_category_key', 'Категория декомпозиции, сохраненная из аналитического фрагмента.');
SELECT pg_temp.comment_column_if_exists('knowledge_decomposition_runs', 'config_json', 'Эффективная конфигурация декомпозиции, выбранная для запуска, включая категории, агентов и quality gates.');
SELECT pg_temp.comment_table_if_exists('agent_templates', 'Пользовательские шаблоны артефактных агентов, объединяющие источники, навыки, проверки и контракты артефактов.');
SELECT pg_temp.comment_table_if_exists('artifact_runs', 'Конкретные запуски шаблонов артефактных агентов.');
SELECT pg_temp.comment_table_if_exists('artifacts', 'Сгенерированные черновики артефактов и опубликованные записи.');
SELECT pg_temp.comment_column_if_exists('agent_templates', 'input_policy_json', 'Политика входных данных шаблона, включая предпочтения источников и конфигурацию агента декомпозиции по умолчанию.');
SELECT pg_temp.comment_column_if_exists('chat_sessions', 'active_branches', 'Выбор активных веток для каждого родительского сообщения: ключ parent_message_id, значение active_child_message_id.');
SELECT pg_temp.comment_table_if_exists('artifact_run_stages', 'Типизированные сохраненные этапы для инспекции и воспроизведения runtime артефактного агента.');
SELECT pg_temp.comment_table_if_exists('artifact_type_definitions', 'Конфигурационный реестр типов артефактов с политиками генерации, валидации, рендеринга, промптов, источников, цитирования, ревью, публикации, оценки и rollout.');
SELECT pg_temp.comment_column_if_exists('artifact_type_definitions', 'validation_profile_json', 'Общий профиль валидации для настраиваемых правил. Существующие ArtifactXValidationRules являются источниками совместимости и миграции, а не моделью расширения.');
SELECT pg_temp.comment_column_if_exists('artifact_type_definitions', 'payload_schema_json', 'Конфигурационная JSON Schema payload для типа артефакта. Runtime-схемы ответов сначала используют эту схему реестра, затем snapshots контрактов или синтезированные профильные схемы.');
SELECT pg_temp.comment_column_if_exists('rag_audit_log', 'task_id', 'Идентификатор асинхронной задачи из таблицы async_tasks, инициировавшей это RAG-взаимодействие.');
SELECT pg_temp.comment_table_if_exists('artifact_eval_runs', 'Офлайн-пакеты golden evaluation для запусков артефактных агентов.');
SELECT pg_temp.comment_table_if_exists('artifact_eval_results', 'Результаты golden evaluation по отдельным запускам внутри офлайн-пакета оценки артефактов.');
SELECT pg_temp.comment_table_if_exists('artifact_recipe_drafts', 'Миграционный слой Phase 5: материализованные черновики рецептов, заполненные из legacy agent_templates с ссылками происхождения и состоянием аудита схемы ответа.');
SELECT pg_temp.comment_column_if_exists('artifact_recipe_drafts', 'origin_json', 'Legacy-ссылки происхождения для трассируемости, отката и будущей очистки после окна совместимости.');
SELECT pg_temp.comment_column_if_exists('artifact_recipe_drafts', 'cleanup_status', 'Контрольный статус очистки legacy-данных. Записи остаются ACTIVE_COMPATIBILITY до явного закрытия окна совместимости.');
SELECT pg_temp.comment_table_if_exists('artifact_type_versions', 'Версионируемый публичный контракт типа артефакта. Production-версии неизменяемы, и у каждого типа артефакта может быть не больше одной production-версии.');
SELECT pg_temp.comment_column_if_exists('artifact_type_definitions', 'artifact_type_key', 'Публичный ключ типа артефакта, используемый API и UI. Legacy-поле artifact_type в верхнем регистре остается только для совместимости и исторических шаблонов.');
SELECT pg_temp.comment_column_if_exists('artifact_type_definitions', 'purpose', 'Пользовательское назначение публичного типа артефакта.');
SELECT pg_temp.comment_column_if_exists('artifact_type_definitions', 'action_label', 'Пользовательская подпись действия запуска.');
SELECT pg_temp.comment_column_if_exists('artifact_type_definitions', 'icon', 'Ключ UI-иконки публичного типа артефакта.');
SELECT pg_temp.comment_table_if_exists('artifact_type_assemblies', 'Runtime-конфигурация публичного типа артефакта. legacy_template_id временно указывает на совместимый исполнитель старых запусков и кода генерации.');
SELECT pg_temp.comment_column_if_exists('chat_messages', 'interaction_mode', 'Явный режим взаимодействия в UI чата для пользовательского сообщения: CHAT или AGENT.');
SELECT pg_temp.comment_column_if_exists('chat_messages', 'workflow_trace', 'События трассы workflow агента, отображаемые в UI чата.');
SELECT pg_temp.comment_column_if_exists('chat_messages', 'source_citations', 'Сохраненные цитаты источников, показываемые у сообщений ассистента после перезагрузки чата.');
SELECT pg_temp.comment_table_if_exists('rag_fast_facts', 'Предварительно извлеченный индекс фактов для быстрых ответов RAG.');
SELECT pg_temp.comment_table_if_exists('agent_runtime_trajectories', 'Редактированные сохраняемые траектории runtime агентов для воспроизведения, eval fixtures и отладки.');
SELECT pg_temp.comment_column_if_exists('agent_runtime_trajectories', 'trace_json', 'Безопасные для трассировки события workflow; сырые промпты, секреты и содержимое наблюдений должны быть отредактированы.');
SELECT pg_temp.comment_column_if_exists('agent_runtime_trajectories', 'replay_fixture_json', 'Минимальные метаданные фикстуры воспроизведения с хешами, длинами, именами событий и финальным статусом.');
SELECT pg_temp.comment_column_if_exists('agent_runtime_trajectories', 'eval_summary_json', 'Детерминированная сводка качества траектории для regression и eval gates.');
SELECT pg_temp.comment_table_if_exists('agent_session_lifecycle', 'Сохраняемое состояние жизненного цикла сессии агента для восстановления после перезапуска JVM.');
SELECT pg_temp.comment_column_if_exists('agent_session_lifecycle', 'clean_shutdown_marker', 'False означает, что последний runtime-turn начался, но не завершился штатно.');
SELECT pg_temp.comment_column_if_exists('agent_session_lifecycle', 'active_process_guard', 'True означает, что восстановление после перезапуска должно решить, можно ли продолжить активный процесс или его нужно приостановить.');
SELECT pg_temp.comment_table_if_exists('agent_async_delegations', 'Сохраняемое состояние аудита и восстановления для фоновых handles дочерней runtime-делегации.');
SELECT pg_temp.comment_column_if_exists('agent_async_delegations', 'session_id', 'Область сессии, удерживающая восстановленные handles изолированными после перезапуска JVM.');
SELECT pg_temp.comment_table_if_exists('agent_skill_candidates', 'Недоверенные кандидаты навыков, извлеченные из runtime/task evidence или фоновой проверки.');
SELECT pg_temp.comment_table_if_exists('agent_skill_proposals', 'Проверяемые предложения изменения библиотеки skills; запись в skills допускается только после статуса APPROVED.');
SELECT pg_temp.comment_table_if_exists('agent_skill_curator_audit_events', 'Аудит извлечения, review-решений и применения Agent Skill Curator.');
SELECT pg_temp.comment_table_if_exists('agent_learning_candidates', 'Подкрепленные evidence кандидаты на изменения памяти, навыков, промптов, test matrix и mode policy.');
SELECT pg_temp.comment_table_if_exists('agent_learning_evaluation_runs', 'Офлайн-детерминированные оценки learning-кандидатов на основе evidence траекторий.');
SELECT pg_temp.comment_table_if_exists('agent_learning_candidate_events', 'Аудит событий создания, оценки, promotion, canary и rollback для learning-кандидатов.');
SELECT pg_temp.comment_table_if_exists('agent_experience_records', 'Подкрепленные evidence записи рабочей памяти, извлеченные из runtime-опыта агента.');
SELECT pg_temp.comment_table_if_exists('agent_experience_audit_events', 'Аудит жизненного цикла записей памяти опыта.');
SELECT pg_temp.comment_table_if_exists('agent_experience_feedback', 'Обратная связь reviewer/runtime о качестве извлечения памяти опыта.');
SELECT pg_temp.comment_table_if_exists('agent_health_scans', 'Проверки здоровья Agent Doctor, построенные на runtime-телеметрии и evidence.');
SELECT pg_temp.comment_table_if_exists('agent_health_signals', 'Нормализованные сигналы здоровья, извлеченные из runtime-трасс.');
SELECT pg_temp.comment_table_if_exists('agent_diagnoses', 'Объяснимые диагнозы здоровья агентов с evidence и жизненным циклом.');
SELECT pg_temp.comment_table_if_exists('agent_repair_proposals', 'Безопасные предложения исправлений, которые не изменяют runtime-поверхности напрямую.');
SELECT pg_temp.comment_table_if_exists('agent_doctor_audit_events', 'Аудит сканирований Doctor, диагнозов и review исправлений.');
SELECT pg_temp.comment_table_if_exists('agent_post_run_reviews', 'Сохраняемые post-run записи самосовершенствования, привязанные к траектории, версии reviewer и fingerprint runtime-режима.');
SELECT pg_temp.comment_table_if_exists('agent_post_run_review_audit_events', 'Аудит событий жизненного цикла post-run ревью самосовершенствования.');
SELECT pg_temp.comment_table_if_exists('agent_task_workspaces', 'Изолированные Git worktree-рабочие области для запусков задач агентов.');
SELECT pg_temp.comment_table_if_exists('agent_task_workspace_events', 'Аудит временной шкалы переходов жизненного цикла task workspace и действий оператора.');
SELECT pg_temp.comment_table_if_exists('agent_task_workspace_checks', 'Подкрепленные evidence проверки, связанные с изолированными task workspaces.');
SELECT pg_temp.comment_table_if_exists('agent_task_workspace_defects', 'UI/test-дефекты и статус ретеста, связанные с изолированными task workspaces.');
SELECT pg_temp.comment_column_if_exists('agent_task_workspaces', 'agent_route_json', 'Зафиксированный snapshot маршрута агента с шагами orchestrator, worker, reviewer и gate.');
SELECT pg_temp.comment_column_if_exists('agent_task_workspaces', 'worktree_lifecycle_json', 'Evidence жизненного цикла агентской рабочей области: проверка base ref, блокировка, маркер liveness, include-list и политика очистки.');
SELECT pg_temp.comment_column_if_exists('agent_task_workspace_checks', 'route_step_id', 'Шаг маршрута, которому принадлежит evidence проверки, если запись создана worker-агентом.');
SELECT pg_temp.comment_column_if_exists('agent_task_workspace_defects', 'route_step_id', 'Шаг маршрута, которому принадлежит evidence дефекта, если запись создана worker-агентом.');
SELECT pg_temp.comment_column_if_exists('chat_messages', 'final_prompt', 'Финальный промпт, отправленный в LLM для генерации этого сообщения.');
SELECT pg_temp.comment_column_if_exists('chat_messages', 'total_tokens', 'Общее количество затраченных токенов prompt и completion.');
SELECT pg_temp.comment_column_if_exists('knowledge_pages', 'status', 'Статус индексации страницы в векторном хранилище: PENDING, INDEXING, SUCCESS, FAILED.');
SELECT pg_temp.comment_column_if_exists('chat_messages', 'attachments', 'Список прикрепленных ресурсов в формате JSON: файлы и страницы знаний с полями id, name и type.');
SELECT pg_temp.comment_column_if_exists('knowledge_integration_collections', 'sync_status', 'Статус синхронизации: PENDING, SYNCING, SYNCED, FAILED.');
SELECT pg_temp.comment_column_if_exists('integration_sync_states', 'entity_hash', 'SHA-256-хеш контента для определения изменений.');
SELECT pg_temp.comment_column_if_exists('agent_execution_history', 'agent_name', 'Имя агента, например test-case-generator.');
SELECT pg_temp.comment_column_if_exists('agent_execution_history', 'execution_id', 'Ссылка на запись в pipeline_executions, если запуск является частью пайплайна.');
SELECT pg_temp.comment_column_if_exists('agent_execution_history', 'status', 'Статус выполнения: SUCCESS, FAILURE, RUNNING.');
SELECT pg_temp.comment_column_if_exists('pipeline_execution_history', 'status', 'Статус выполнения пайплайна: RUNNING, COMPLETED, FAILED, CANCELLED, PENDING_APPROVAL.');
SELECT pg_temp.comment_column_if_exists('pipeline_execution_history', 'stage_results', 'JSON с результатами по этапам.');
SELECT pg_temp.comment_column_if_exists('custom_pipelines', 'stages', 'JSON-массив с конфигурацией этапов.');
SELECT pg_temp.comment_column_if_exists('custom_pipelines', 'tags', 'JSON-массив тегов для категоризации.');
SELECT pg_temp.comment_column_if_exists('pipeline_run_templates', 'arguments', 'JSON с аргументами запуска.');
SELECT pg_temp.comment_table_if_exists('pending_approvals', 'Запросы на утверждение для механизма Human-in-the-Loop.');
SELECT pg_temp.comment_column_if_exists('pending_approvals', 'context', 'Контекст действия в формате JSON.');
SELECT pg_temp.comment_column_if_exists('pending_approvals', 'status', 'Статус запроса на утверждение: PENDING, APPROVED, REJECTED, EXPIRED, CANCELLED.');
SELECT pg_temp.comment_column_if_exists('pending_approvals', 'approval_type', 'Тип утверждения: GENERATION, REVIEW, EDIT, DETAILING.');
SELECT pg_temp.comment_column_if_exists('notifications', 'type', 'Тип уведомления, например PIPELINE_COMPLETED, APPROVAL_REQUIRED или AGENT_FAILURE.');
SELECT pg_temp.comment_column_if_exists('notifications', 'severity', 'Уровень важности уведомления: INFO, WARNING, ERROR, SUCCESS.');
SELECT pg_temp.comment_column_if_exists('notifications', 'related_entity_type', 'Тип связанной сущности: TEST_CASE, PIPELINE, APPROVAL.');
SELECT pg_temp.comment_column_if_exists('traceability_links', 'source_entity_type', 'Тип исходной сущности: TEST_CASE, KNOWLEDGE_PAGE, DOCUMENT, REQUIREMENT, JIRA_TASK.');
SELECT pg_temp.comment_column_if_exists('traceability_links', 'target_entity_type', 'Тип целевой сущности: TEST_CASE, KNOWLEDGE_PAGE, DOCUMENT, REQUIREMENT, JIRA_TASK.');
SELECT pg_temp.comment_column_if_exists('traceability_links', 'link_type', 'Тип связи: DERIVED_FROM, VALIDATES, REFERENCES, IMPLEMENTS, TESTED_BY, COVERED_BY, RELATED_TO, DEPENDS_ON.');
SELECT pg_temp.comment_column_if_exists('traceability_links', 'confidence', 'Уверенность в связи, созданной ИИ.');
SELECT pg_temp.comment_column_if_exists('traceability_links', 'is_manual', 'Признак ручного создания связи: true означает ручную связь, false означает автоматическую.');
SELECT pg_temp.comment_column_if_exists('knowledge_test_relations', 'relation_type', 'Тип связи: covers, validates, references, depends_on.');
SELECT pg_temp.comment_table_if_exists('knowledge_page_versions', 'История версий документов базы знаний.');
SELECT pg_temp.comment_table_if_exists('collaboration_score_history', 'История изменения оценки совместной работы.');
SELECT pg_temp.comment_table_if_exists('agent_activity_log', 'Лог активности агентов для мониторинга в реальном времени.');
SELECT pg_temp.comment_table_if_exists('test_case_jira_links', 'Связи тест-кейсов с задачами Jira.');
SELECT pg_temp.comment_table_if_exists('test_case_confluence_docs', 'Документация тест-кейсов в Confluence.');
SELECT pg_temp.comment_table_if_exists('agent_edit_locks', 'Блокировки редактирования для совместного редактирования несколькими агентами.');
SELECT pg_temp.comment_table_if_exists('test_plans', 'План тестирования, группирующий тест-кейсы для планирования тестирования, аналог Test Cycle в Zephyr Scale.');
SELECT pg_temp.comment_column_if_exists('test_runs', 'plan_id', 'Ссылка на план тестирования вместо устаревшего suite_id.');
SELECT pg_temp.comment_column_if_exists('synthetic_data', 'data_type', 'Тип данных: users, products, orders и другие доменные наборы.');
SELECT pg_temp.comment_column_if_exists('synthetic_data', 'data_json', 'Сгенерированные данные в формате JSON.');
SELECT pg_temp.comment_column_if_exists('collaboration_timeline', 'test_case_id', 'Идентификатор тест-кейса; может быть null для событий уровня проекта.');
SELECT pg_temp.comment_column_if_exists('duplicate_scan_sessions', 'status', 'Статус сессии поиска дубликатов: PENDING, IN_PROGRESS, COMPLETED, FAILED, CANCELLED.');
SELECT pg_temp.comment_column_if_exists('test_case_pairs', 'category', 'Категория схожести: EXACT_DUPLICATE, SEMANTIC_DUPLICATE, HIGHLY_SIMILAR, SIMILAR, RELATED.');
SELECT pg_temp.comment_column_if_exists('test_case_pairs', 'recommended_action', 'Рекомендуемое действие: MERGE, DEPRECATE, KEEP_BOTH, LINK_AS_RELATED, NEEDS_REVIEW.');
SELECT pg_temp.comment_column_if_exists('test_case_merge_records', 'source_test_case_ids', 'JSON-массив идентификаторов исходных тест-кейсов.');
SELECT pg_temp.comment_column_if_exists('test_case_merge_records', 'source_test_case_titles', 'JSON-массив заголовков исходных тест-кейсов.');
