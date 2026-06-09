-- Tune artifact-agent output budgets by template complexity.
-- Existing templates already support maxOutputTokens through input_policy_json;
-- this migration makes the defaults less wasteful for simple extraction artifacts.

WITH budgets(template_key, max_output_tokens) AS (
    VALUES
        ('table-of-contents-page', 1024),
        ('section-boundaries-page', 1024),
        ('titles-page', 1024),
        ('language-domain-page', 1536),
        ('open-questions-page', 1536),
        ('citation-audit-page', 1536),
        ('version-diff-page', 1536),
        ('review-assistant-page', 1536),
        ('table-description-page', 2048),
        ('events-page', 2048),
        ('configurations-page', 2048),
        ('test-data-page', 2048),
        ('rule-classification-page', 2048),
        ('deduplication-page', 2048),
        ('overlaps-page', 2048),
        ('regression-impact-page', 2048),
        ('requirements-page', 3072),
        ('processes-page', 3072),
        ('integration-flows-page', 3072),
        ('api-page', 3072),
        ('data-contracts-page', 3072),
        ('domain-entities-page', 3072),
        ('dependencies-page', 3072),
        ('consistency-audit-page', 3072),
        ('testability-page', 3072),
        ('generation-context-page', 3072),
        ('risk-priority-page', 3072),
        ('coverage-page', 4096)
)
UPDATE agent_templates template
SET input_policy_json = jsonb_set(
        jsonb_set(
            COALESCE(template.input_policy_json, '{}'::jsonb),
            '{artifactGeneration,maxOutputTokens}',
            to_jsonb(budgets.max_output_tokens),
            true
        ),
        '{llm,maxOutputTokens}',
        to_jsonb(budgets.max_output_tokens),
        true
    ),
    updated_at = NOW()
FROM budgets
WHERE template.key = budgets.template_key;
