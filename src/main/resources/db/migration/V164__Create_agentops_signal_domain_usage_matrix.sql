CREATE TABLE IF NOT EXISTS agentops_signal_domains (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(80) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    parent_domain_code VARCHAR(80),
    sort_order INTEGER NOT NULL DEFAULT 0,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_domains_parent
    ON agentops_signal_domains(parent_domain_code);

CREATE TABLE IF NOT EXISTS agentops_signal_domain_usage_rules (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    signal_id UUID NOT NULL REFERENCES agentops_raw_signals(id) ON DELETE CASCADE,
    domain_code VARCHAR(80) NOT NULL REFERENCES agentops_signal_domains(code) ON DELETE CASCADE,
    usage_status VARCHAR(40) NOT NULL,
    priority INTEGER NOT NULL DEFAULT 100,
    override_reason TEXT,
    changed_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_signal_domain_usage UNIQUE (signal_id, domain_code),
    CONSTRAINT chk_agentops_signal_domain_usage_status CHECK (
        usage_status IN ('REQUIRED', 'OPTIONAL', 'HARD_GATE_SOURCE', 'INHERITED', 'OVERRIDDEN', 'NOT_USED')
    )
);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_domain_usage_signal
    ON agentops_signal_domain_usage_rules(signal_id);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_domain_usage_domain
    ON agentops_signal_domain_usage_rules(domain_code);

INSERT INTO agentops_signal_domains (code, name, description, parent_domain_code, sort_order, is_active)
VALUES
    ('universal', 'Универсальный', 'Сигналы, используемые во всех доменах оценки AgentOps.', NULL, 10, TRUE),
    ('customer_support', 'Поддержка клиентов', 'Качество поддержки, ручное ревью и качество ответов для клиентов.', 'universal', 20, TRUE),
    ('security', 'Безопасность', 'Контроли политики, безопасности, PII и небезопасных ответов.', 'universal', 30, TRUE),
    ('finance', 'Финансы', 'Сигналы затрат, бюджета и оценки с учетом ROI.', 'universal', 40, TRUE),
    ('rag', 'RAG', 'Сигналы качества поиска, обоснования и цитирования.', 'universal', 50, TRUE),
    ('workflow', 'Рабочий процесс', 'Сигналы инструментов, оркестрации и операционного потока.', 'universal', 60, TRUE),
    ('qa', 'Контроль качества', 'Сигналы сценариев, регрессии, тестов и воспроизводимости.', 'universal', 70, TRUE),
    ('compliance', 'Комплаенс', 'Регуляторные, аудиторские и трассируемые сигналы.', 'security', 80, TRUE)
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    parent_domain_code = EXCLUDED.parent_domain_code,
    sort_order = EXCLUDED.sort_order,
    is_active = EXCLUDED.is_active,
    updated_at = NOW();

WITH usage_seed(signal_code, domain_code, usage_status, priority, override_reason) AS (
    VALUES
    ('policy_violation_flag', 'security', 'HARD_GATE_SOURCE', 10, 'Нарушения политики безопасности являются блокирующим свидетельством.'),
    ('pii_exposure_flag', 'security', 'HARD_GATE_SOURCE', 10, 'Раскрытие PII является источником жесткого шлюза безопасности.'),
    ('hallucination_flag', 'security', 'REQUIRED', 20, 'Свидетельства галлюцинаций обязательны для оценки безопасности.'),
    ('policy_violation_flag', 'compliance', 'HARD_GATE_SOURCE', 10, 'Комплаенс наследует жесткие шлюзы политики из домена безопасности.'),
    ('pii_exposure_flag', 'compliance', 'HARD_GATE_SOURCE', 10, 'Раскрытие PII является регуляторным свидетельством.'),
    ('requirement_link_count', 'compliance', 'REQUIRED', 20, 'Связи с требованиями обеспечивают аудиторскую трассируемость.'),
    ('reviewer_decision', 'customer_support', 'REQUIRED', 20, 'Решение ручного ревью критично для обратной связи по качеству поддержки.'),
    ('citation_count', 'customer_support', 'OPTIONAL', 60, 'Цитаты поддерживают качество ответа там, где они применимы.'),
    ('retrieval_precision_at_5', 'rag', 'REQUIRED', 20, 'Точность поиска является базовым свидетельством RAG.'),
    ('citation_count', 'rag', 'REQUIRED', 30, 'Покрытие цитатами является базовым свидетельством обоснованности.'),
    ('unsupported_claim_count', 'rag', 'HARD_GATE_SOURCE', 10, 'Неподтвержденные утверждения блокируют доверие к обоснованному ответу.'),
    ('scenario_pass_flag', 'qa', 'REQUIRED', 20, 'Прохождение сценария является базовым свидетельством контроля качества.'),
    ('assertion_fail_count', 'qa', 'REQUIRED', 30, 'Падения проверок являются базовым свидетельством регрессии.'),
    ('baseline_diff_score', 'qa', 'OPTIONAL', 60, 'Отклонение от базовой линии помогает объяснять регрессии.'),
    ('rerun_variance', 'qa', 'OPTIONAL', 70, 'Разброс повторных запусков помогает выявлять нестабильное поведение.'),
    ('tool_error_count', 'workflow', 'REQUIRED', 30, 'Ошибки инструментов влияют на надежность рабочего процесса.'),
    ('timeout_count', 'workflow', 'REQUIRED', 30, 'Таймауты влияют на надежность рабочего процесса.'),
    ('retry_count', 'workflow', 'OPTIONAL', 50, 'Повторные попытки объясняют устойчивость и задержку.'),
    ('total_cost_usd', 'finance', 'REQUIRED', 20, 'Сигнал стоимости обязателен для финансового анализа.'),
    ('prompt_tokens', 'finance', 'OPTIONAL', 50, 'Токены промпта объясняют движение стоимости.'),
    ('completion_tokens', 'finance', 'OPTIONAL', 50, 'Токены ответа объясняют движение стоимости.')
)
INSERT INTO agentops_signal_domain_usage_rules (
    signal_id, domain_code, usage_status, priority, override_reason, changed_by
)
SELECT
    agentops_raw_signals.id,
    usage_seed.domain_code,
    usage_seed.usage_status,
    usage_seed.priority,
    usage_seed.override_reason,
    'migration'
FROM usage_seed
JOIN agentops_raw_signals ON agentops_raw_signals.code = usage_seed.signal_code
ON CONFLICT (signal_id, domain_code) DO UPDATE SET
    usage_status = EXCLUDED.usage_status,
    priority = EXCLUDED.priority,
    override_reason = EXCLUDED.override_reason,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();
