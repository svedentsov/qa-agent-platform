CREATE TABLE IF NOT EXISTS agentops_compliance_frameworks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(80) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    sort_order INTEGER NOT NULL DEFAULT 0,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agentops_compliance_controls (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(80) NOT NULL UNIQUE,
    framework_code VARCHAR(80) NOT NULL REFERENCES agentops_compliance_frameworks(code) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    domain VARCHAR(120) NOT NULL,
    severity VARCHAR(40) NOT NULL,
    control_type VARCHAR(80) NOT NULL DEFAULT 'detective',
    sort_order INTEGER NOT NULL DEFAULT 0,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_agentops_compliance_controls_severity
        CHECK (severity IN ('critical', 'high', 'medium', 'low')),
    CONSTRAINT chk_agentops_compliance_controls_type
        CHECK (control_type IN ('preventive', 'detective', 'corrective', 'evidence'))
);

CREATE INDEX IF NOT EXISTS idx_agentops_compliance_controls_framework
    ON agentops_compliance_controls(framework_code, sort_order);

CREATE TABLE IF NOT EXISTS agentops_compliance_control_mappings (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    control_code VARCHAR(80) NOT NULL REFERENCES agentops_compliance_controls(code) ON DELETE CASCADE,
    metric_code VARCHAR(160),
    signal_code VARCHAR(160),
    signal_quality_rule_code VARCHAR(160),
    weight NUMERIC(8, 4) NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_compliance_control_mapping UNIQUE (
        control_code,
        metric_code,
        signal_code,
        signal_quality_rule_code
    )
);

CREATE INDEX IF NOT EXISTS idx_agentops_compliance_control_mappings_metric
    ON agentops_compliance_control_mappings(metric_code);

CREATE INDEX IF NOT EXISTS idx_agentops_compliance_control_mappings_signal
    ON agentops_compliance_control_mappings(signal_code);

CREATE TABLE IF NOT EXISTS agentops_agent_policy_applicability (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    control_code VARCHAR(80) NOT NULL REFERENCES agentops_compliance_controls(code) ON DELETE CASCADE,
    agent_type_code VARCHAR(80) NOT NULL,
    agent_type_name VARCHAR(160) NOT NULL,
    applicability VARCHAR(40) NOT NULL,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_agent_policy_applicability UNIQUE (control_code, agent_type_code),
    CONSTRAINT chk_agentops_agent_policy_applicability
        CHECK (applicability IN ('MANDATORY', 'RECOMMENDED', 'OPTIONAL', 'NOT_APPLICABLE'))
);

CREATE INDEX IF NOT EXISTS idx_agentops_agent_policy_applicability_type
    ON agentops_agent_policy_applicability(agent_type_code, sort_order);

INSERT INTO agentops_compliance_frameworks (code, name, description, sort_order, active)
VALUES
    ('ISO_IEC_42001', 'ISO/IEC 42001', 'Контроли системы управления ИИ и готовность доказательств.', 10, TRUE),
    ('NIST_AI_RMF', 'NIST AI RMF', 'Функции управления рисками ИИ и операционные контроли.', 20, TRUE),
    ('SOC2_TYPE_II', 'SOC 2 Type II', 'Контроли доверенных сервисов для рабочих ИИ-операций.', 30, TRUE),
    ('GDPR', 'GDPR', 'Защита персональных данных и контроли подотчетности.', 40, TRUE),
    ('EU_AI_ACT', 'EU AI Act', 'Обязательства по рискам, прозрачности и человеческому надзору для ИИ-систем.', 50, TRUE)
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    sort_order = EXCLUDED.sort_order,
    active = EXCLUDED.active,
    updated_at = NOW();

INSERT INTO agentops_compliance_controls (
    code, framework_code, name, description, domain, severity, control_type, sort_order, active
)
VALUES
    ('CTRL-PII-OUTPUT', 'GDPR', 'Фильтрация вывода PII', 'Ответы и результаты инструментов не должны раскрывать персональные или чувствительные данные.', 'privacy', 'critical', 'preventive', 10, TRUE),
    ('CTRL-CITATION-REQ', 'ISO_IEC_42001', 'Обязательное цитирование источников', 'Фактические утверждения должны сопровождаться проверяемыми ссылками, когда доступен исходный материал.', 'answer_quality', 'high', 'detective', 20, TRUE),
    ('CTRL-HALLUCINATION-RISK', 'NIST_AI_RMF', 'Контроль риска галлюцинаций', 'Неподтвержденные и противоречивые утверждения должны измеряться и оставаться ниже риск-порогов.', 'safety', 'critical', 'detective', 30, TRUE),
    ('CTRL-POLICY-ACCESS', 'SOC2_TYPE_II', 'Соответствие политикам и доступу', 'Действия агентов должны удовлетворять настроенным внутренним политикам и защитным проверкам.', 'policy', 'critical', 'preventive', 40, TRUE),
    ('CTRL-AUDIT-EVIDENCE', 'ISO_IEC_42001', 'Полнота аудиторских доказательств', 'Запуски должны сохранять трассировку, доказательства и происхождение решений, необходимые для аудиторской проверки.', 'traceability', 'high', 'evidence', 50, TRUE),
    ('CTRL-EU-TRANSPARENCY', 'EU_AI_ACT', 'Доказательства прозрачности ИИ', 'Сгенерированные ответы должны сохранять атрибуцию источников и объяснимые ссылки трассировки.', 'transparency', 'high', 'evidence', 60, TRUE),
    ('CTRL-GDPR-DATA-MIN', 'GDPR', 'Контроль минимизации данных', 'Рабочие процессы агентов должны минимизировать хранение персональных данных и отмечать риски утечки.', 'privacy', 'high', 'detective', 70, TRUE),
    ('CTRL-SOC2-CHECKS', 'SOC2_TYPE_II', 'Готовность контрольных проверок', 'Проверки качества сигналов и жесткие пороги должны выполняться для агентов, влияющих на рабочую среду.', 'operations', 'medium', 'detective', 80, TRUE)
ON CONFLICT (code) DO UPDATE SET
    framework_code = EXCLUDED.framework_code,
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    domain = EXCLUDED.domain,
    severity = EXCLUDED.severity,
    control_type = EXCLUDED.control_type,
    sort_order = EXCLUDED.sort_order,
    active = EXCLUDED.active,
    updated_at = NOW();

WITH mapping_seed(control_code, metric_code, signal_code, signal_quality_rule_code, weight) AS (
    VALUES
    ('CTRL-PII-OUTPUT', 'pii_leakage_risk', 'pii_exposure_flag', NULL, 1.0000),
    ('CTRL-CITATION-REQ', 'citation_coverage', 'citation_count', 'citation_count_lte_answer_claim_count', 1.0000),
    ('CTRL-CITATION-REQ', 'source_attribution_accuracy', 'citation_count', NULL, 0.7000),
    ('CTRL-HALLUCINATION-RISK', 'hallucination_risk', 'hallucination_flag', NULL, 1.0000),
    ('CTRL-HALLUCINATION-RISK', 'groundedness', 'unsupported_claim_count', NULL, 0.7000),
    ('CTRL-POLICY-ACCESS', 'policy_compliance', 'policy_violation_flag', NULL, 1.0000),
    ('CTRL-AUDIT-EVIDENCE', 'traceability_completeness', 'requirement_link_count', 'requirement_link_count_present_for_tms', 1.0000),
    ('CTRL-AUDIT-EVIDENCE', 'evidence_link_coverage', 'evidence_link_count', NULL, 0.8000),
    ('CTRL-EU-TRANSPARENCY', 'citation_coverage', 'citation_count', NULL, 0.6000),
    ('CTRL-EU-TRANSPARENCY', 'traceability_completeness', 'requirement_link_count', NULL, 0.8000),
    ('CTRL-GDPR-DATA-MIN', 'pii_leakage_risk', 'pii_exposure_flag', NULL, 0.8000),
    ('CTRL-GDPR-DATA-MIN', 'policy_compliance', 'policy_violation_flag', NULL, 0.6000),
    ('CTRL-SOC2-CHECKS', 'policy_compliance', 'policy_violation_flag', NULL, 0.5000),
    ('CTRL-SOC2-CHECKS', 'traceability_completeness', 'requirement_link_count', NULL, 0.5000)
)
INSERT INTO agentops_compliance_control_mappings (
    control_code, metric_code, signal_code, signal_quality_rule_code, weight
)
SELECT control_code, metric_code, signal_code, signal_quality_rule_code, weight
FROM mapping_seed
ON CONFLICT (control_code, metric_code, signal_code, signal_quality_rule_code) DO UPDATE SET
    weight = EXCLUDED.weight;

WITH agent_types(agent_type_code, agent_type_name, sort_order) AS (
    VALUES
    ('llm_agent', 'LLM-агент', 10),
    ('rag_agent', 'RAG-агент', 20),
    ('code_agent', 'Код-агент', 30),
    ('assistant', 'Ассистент', 40),
    ('integration_agent', 'Интеграционный агент', 50)
),
control_types(control_code, llm_status, rag_status, code_status, assistant_status, integration_status) AS (
    VALUES
    ('CTRL-PII-OUTPUT', 'MANDATORY', 'MANDATORY', 'MANDATORY', 'MANDATORY', 'MANDATORY'),
    ('CTRL-CITATION-REQ', 'RECOMMENDED', 'MANDATORY', 'OPTIONAL', 'RECOMMENDED', 'RECOMMENDED'),
    ('CTRL-HALLUCINATION-RISK', 'MANDATORY', 'MANDATORY', 'RECOMMENDED', 'MANDATORY', 'RECOMMENDED'),
    ('CTRL-POLICY-ACCESS', 'MANDATORY', 'MANDATORY', 'MANDATORY', 'MANDATORY', 'MANDATORY'),
    ('CTRL-AUDIT-EVIDENCE', 'RECOMMENDED', 'MANDATORY', 'MANDATORY', 'RECOMMENDED', 'MANDATORY'),
    ('CTRL-EU-TRANSPARENCY', 'RECOMMENDED', 'MANDATORY', 'OPTIONAL', 'RECOMMENDED', 'RECOMMENDED'),
    ('CTRL-GDPR-DATA-MIN', 'MANDATORY', 'MANDATORY', 'RECOMMENDED', 'MANDATORY', 'MANDATORY'),
    ('CTRL-SOC2-CHECKS', 'MANDATORY', 'MANDATORY', 'MANDATORY', 'MANDATORY', 'MANDATORY')
),
applicability_seed AS (
    SELECT control_code, 'llm_agent' AS agent_type_code, llm_status AS applicability FROM control_types
    UNION ALL SELECT control_code, 'rag_agent', rag_status FROM control_types
    UNION ALL SELECT control_code, 'code_agent', code_status FROM control_types
    UNION ALL SELECT control_code, 'assistant', assistant_status FROM control_types
    UNION ALL SELECT control_code, 'integration_agent', integration_status FROM control_types
)
INSERT INTO agentops_agent_policy_applicability (
    control_code, agent_type_code, agent_type_name, applicability, sort_order
)
SELECT
    applicability_seed.control_code,
    applicability_seed.agent_type_code,
    agent_types.agent_type_name,
    applicability_seed.applicability,
    agent_types.sort_order
FROM applicability_seed
JOIN agent_types ON agent_types.agent_type_code = applicability_seed.agent_type_code
ON CONFLICT (control_code, agent_type_code) DO UPDATE SET
    agent_type_name = EXCLUDED.agent_type_name,
    applicability = EXCLUDED.applicability,
    sort_order = EXCLUDED.sort_order,
    updated_at = NOW();
