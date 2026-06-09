INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
SELECT
    template.id,
    validator.id,
    CASE validator.key
        WHEN 'no-unsupported-facts-validator' THEN 25
        WHEN 'duplicate-section-validator' THEN 45
        WHEN 'conflict-with-source-validator' THEN 55
        WHEN 'manual-edit-conflict-validator' THEN 56
        ELSE 100
    END,
    TRUE
FROM agent_templates template
JOIN artifact_validators validator ON validator.key IN (
    'no-unsupported-facts-validator',
    'duplicate-section-validator',
    'conflict-with-source-validator',
    'manual-edit-conflict-validator'
)
WHERE template.key = 'table-description-page'
ON CONFLICT DO NOTHING;
