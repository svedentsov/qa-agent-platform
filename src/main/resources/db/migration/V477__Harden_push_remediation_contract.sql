-- Approved push-remediation-v1 taxonomy and immutable revision-specific payload.

ALTER TABLE push_evaluation_findings
    DROP CONSTRAINT chk_push_evaluation_findings_remediation_status,
    DROP CONSTRAINT chk_push_evaluation_findings_json;

DROP TRIGGER trg_push_evaluation_findings_append_only
    ON push_evaluation_findings;

UPDATE push_evaluation_findings
   SET remediation_status = CASE
           WHEN remediation_action_code IN (
               'REPLACE_PLACEHOLDER',
               'VERIFY_OR_REMOVE_CLAIM'
           ) THEN 'NEEDS_CONTEXT'
           WHEN remediation_action_code IN (
               'SHORTEN_TO_PROVIDER_LIMIT',
               'REMOVE_RECIPIENT_IDENTIFIER',
               'REMOVE_OR_MASK_PII',
               'REPLACE_PRESSURE_WITH_NEUTRAL_CTA',
               'CLARIFY_BENEFIT_AND_ACTION',
               'ALIGN_TITLE_AND_BODY',
               'FIX_LANGUAGE_OR_GRAMMAR'
           ) THEN 'AVAILABLE'
           WHEN remediation_action_code IS NULL
               AND severity = 'INFO' THEN 'NOT_APPLICABLE'
           ELSE 'NOT_AVAILABLE'
       END,
       remediation_reason_code = CASE
           WHEN remediation_action_code IN (
               'REPLACE_PLACEHOLDER',
               'VERIFY_OR_REMOVE_CLAIM'
           ) THEN 'REFERENCE_SOURCE_MISSING'
           WHEN remediation_action_code IN (
               'SHORTEN_TO_PROVIDER_LIMIT',
               'REMOVE_RECIPIENT_IDENTIFIER',
               'REMOVE_OR_MASK_PII',
               'REPLACE_PRESSURE_WITH_NEUTRAL_CTA',
               'CLARIFY_BENEFIT_AND_ACTION',
               'ALIGN_TITLE_AND_BODY',
               'FIX_LANGUAGE_OR_GRAMMAR'
           ) THEN NULL
           WHEN remediation_action_code IS NULL
               AND severity = 'INFO' THEN 'NO_ACTION_REQUIRED'
           ELSE 'SAFE_TEMPLATE_UNAVAILABLE'
       END,
       remediation_action_code = CASE
           WHEN remediation_action_code IN (
               'SHORTEN_TO_PROVIDER_LIMIT',
               'REPLACE_PLACEHOLDER',
               'REMOVE_RECIPIENT_IDENTIFIER',
               'REMOVE_OR_MASK_PII',
               'VERIFY_OR_REMOVE_CLAIM',
               'REPLACE_PRESSURE_WITH_NEUTRAL_CTA',
               'CLARIFY_BENEFIT_AND_ACTION',
               'ALIGN_TITLE_AND_BODY',
               'FIX_LANGUAGE_OR_GRAMMAR'
           ) THEN remediation_action_code
           ELSE NULL
       END,
       remediation_target_fields = CASE
           WHEN remediation_action_code IN (
               'SHORTEN_TO_PROVIDER_LIMIT',
               'REPLACE_PLACEHOLDER',
               'REMOVE_RECIPIENT_IDENTIFIER',
               'REMOVE_OR_MASK_PII',
               'VERIFY_OR_REMOVE_CLAIM',
               'REPLACE_PRESSURE_WITH_NEUTRAL_CTA',
               'CLARIFY_BENEFIT_AND_ACTION',
               'ALIGN_TITLE_AND_BODY',
               'FIX_LANGUAGE_OR_GRAMMAR'
           ) THEN remediation_target_fields
           ELSE '[]'::jsonb
       END,
       remediation_guidance = CASE remediation_action_code
           WHEN 'SHORTEN_TO_PROVIDER_LIMIT'
               THEN 'Сократите выбранное поле до применённого лимита провайдера.'
           WHEN 'REPLACE_PLACEHOLDER'
               THEN 'Замените незаполненный шаблон только подтверждённым значением.'
           WHEN 'REMOVE_RECIPIENT_IDENTIFIER'
               THEN 'Удалите внутренний идентификатор получателя из текста.'
           WHEN 'REMOVE_OR_MASK_PII'
               THEN 'Удалите персональные данные или замените их безопасным нейтральным обозначением.'
           WHEN 'VERIFY_OR_REMOVE_CLAIM'
               THEN 'Подтвердите утверждение по источнику истины либо уберите его.'
           WHEN 'REPLACE_PRESSURE_WITH_NEUTRAL_CTA'
               THEN 'Замените искусственное давление нейтральным призывом к действию.'
           WHEN 'CLARIFY_BENEFIT_AND_ACTION'
               THEN 'Ясно разделите пользу для пользователя и ожидаемое действие.'
           WHEN 'ALIGN_TITLE_AND_BODY'
               THEN 'Устраните противоречие или ненужное повторение между заголовком и описанием.'
           WHEN 'FIX_LANGUAGE_OR_GRAMMAR'
               THEN 'Исправьте локальную языковую или грамматическую проблему.'
           ELSE NULL
       END,
       remediation_constraints_json = CASE
           WHEN remediation_action_code = 'SHORTEN_TO_PROVIDER_LIMIT'
               THEN '[
                   "PRESERVE_VERIFIED_FACTS",
                   "NO_NEW_COMMERCIAL_FACTS",
                   "NO_RECIPIENT_IDENTIFIER",
                   "NO_PII_OR_SECRET",
                   "NO_HTML_MARKDOWN_URL_OR_TOOL_INSTRUCTION",
                   "RESPECT_PROVIDER_LIMIT",
                   "KEEP_MANUAL_REVIEW",
                   "DO_NOT_AUTO_APPLY"
               ]'::jsonb
           WHEN remediation_action_code IN (
               'REPLACE_PLACEHOLDER',
               'REMOVE_RECIPIENT_IDENTIFIER',
               'REMOVE_OR_MASK_PII',
               'VERIFY_OR_REMOVE_CLAIM',
               'REPLACE_PRESSURE_WITH_NEUTRAL_CTA',
               'CLARIFY_BENEFIT_AND_ACTION',
               'ALIGN_TITLE_AND_BODY',
               'FIX_LANGUAGE_OR_GRAMMAR'
           ) THEN '[
               "PRESERVE_VERIFIED_FACTS",
               "NO_NEW_COMMERCIAL_FACTS",
               "NO_RECIPIENT_IDENTIFIER",
               "NO_PII_OR_SECRET",
               "NO_HTML_MARKDOWN_URL_OR_TOOL_INSTRUCTION",
               "KEEP_MANUAL_REVIEW",
               "DO_NOT_AUTO_APPLY"
           ]'::jsonb
           ELSE '[]'::jsonb
       END,
       requires_external_fact = remediation_action_code IN (
           'REPLACE_PLACEHOLDER',
           'VERIFY_OR_REMOVE_CLAIM'
       ),
       remediation_source = CASE
           WHEN remediation_source IN (
               'RULE_TEMPLATE',
               'SEMANTIC_TEMPLATE'
           ) THEN remediation_source
           ELSE 'RULE_TEMPLATE'
       END,
       remediation_validation_status = 'VALIDATED',
       remediation_definition_version = 'push-remediation-v1';

WITH conflicting_findings AS (
    SELECT left_finding.id
      FROM push_evaluation_findings left_finding
      JOIN push_evaluation_findings right_finding
        ON right_finding.row_evaluation_id =
           left_finding.row_evaluation_id
       AND right_finding.id > left_finding.id
     WHERE (
           (
               left_finding.remediation_action_code =
                   'REPLACE_PLACEHOLDER'
               AND right_finding.remediation_action_code IN (
                   'VERIFY_OR_REMOVE_CLAIM',
                   'REMOVE_OR_MASK_PII'
               )
           )
           OR (
               right_finding.remediation_action_code =
                   'REPLACE_PLACEHOLDER'
               AND left_finding.remediation_action_code IN (
                   'VERIFY_OR_REMOVE_CLAIM',
                   'REMOVE_OR_MASK_PII'
               )
           )
       )
       AND EXISTS (
           SELECT 1
             FROM jsonb_array_elements_text(
                 left_finding.remediation_target_fields
             ) target
            WHERE right_finding.remediation_target_fields ? target.value
       )
    UNION
    SELECT right_finding.id
      FROM push_evaluation_findings left_finding
      JOIN push_evaluation_findings right_finding
        ON right_finding.row_evaluation_id =
           left_finding.row_evaluation_id
       AND right_finding.id > left_finding.id
     WHERE (
           (
               left_finding.remediation_action_code =
                   'REPLACE_PLACEHOLDER'
               AND right_finding.remediation_action_code IN (
                   'VERIFY_OR_REMOVE_CLAIM',
                   'REMOVE_OR_MASK_PII'
               )
           )
           OR (
               right_finding.remediation_action_code =
                   'REPLACE_PLACEHOLDER'
               AND left_finding.remediation_action_code IN (
                   'VERIFY_OR_REMOVE_CLAIM',
                   'REMOVE_OR_MASK_PII'
               )
           )
       )
       AND EXISTS (
           SELECT 1
             FROM jsonb_array_elements_text(
                 left_finding.remediation_target_fields
             ) target
            WHERE right_finding.remediation_target_fields ? target.value
       )
)
UPDATE push_evaluation_findings finding
   SET remediation_status = 'NOT_AVAILABLE',
       remediation_reason_code = 'CONFLICTING_REMEDIATIONS',
       remediation_action_code = NULL,
       remediation_target_fields = '[]'::jsonb,
       remediation_guidance = NULL,
       remediation_constraints_json = '[]'::jsonb,
       requires_external_fact = FALSE
 WHERE finding.id IN (
     SELECT conflicting_findings.id
       FROM conflicting_findings
 );

CREATE TRIGGER trg_push_evaluation_findings_append_only
    BEFORE UPDATE OR DELETE ON push_evaluation_findings
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

ALTER TABLE push_evaluation_findings
    ADD CONSTRAINT chk_push_evaluation_findings_json
        CHECK (
            jsonb_typeof(evidence) IN ('object', 'array')
            AND jsonb_typeof(details_json) = 'object'
            AND jsonb_typeof(remediation_target_fields) = 'array'
            AND jsonb_typeof(remediation_constraints_json) = 'array'
        ),
    ADD CONSTRAINT chk_push_evaluation_findings_remediation_status
        CHECK (remediation_status IN (
            'AVAILABLE',
            'NEEDS_CONTEXT',
            'NOT_AVAILABLE',
            'NOT_APPLICABLE'
        )),
    ADD CONSTRAINT chk_push_evaluation_findings_remediation_contract
        CHECK (
            remediation_source IN (
                'RULE_TEMPLATE',
                'SEMANTIC_TEMPLATE'
            )
            AND remediation_validation_status = 'VALIDATED'
            AND remediation_definition_version = 'push-remediation-v1'
            AND jsonb_typeof(remediation_target_fields) = 'array'
            AND jsonb_typeof(remediation_constraints_json) = 'array'
            AND remediation_target_fields
                <@ '["title", "description"]'::jsonb
            AND remediation_constraints_json <@ '[
                "PRESERVE_VERIFIED_FACTS",
                "NO_NEW_COMMERCIAL_FACTS",
                "NO_RECIPIENT_IDENTIFIER",
                "NO_PII_OR_SECRET",
                "NO_HTML_MARKDOWN_URL_OR_TOOL_INSTRUCTION",
                "RESPECT_PROVIDER_LIMIT",
                "KEEP_MANUAL_REVIEW",
                "DO_NOT_AUTO_APPLY"
            ]'::jsonb
            AND (
                (
                    remediation_status = 'AVAILABLE'
                    AND remediation_reason_code IS NULL
                    AND remediation_action_code IN (
                        'SHORTEN_TO_PROVIDER_LIMIT',
                        'REPLACE_PLACEHOLDER',
                        'REMOVE_RECIPIENT_IDENTIFIER',
                        'REMOVE_OR_MASK_PII',
                        'VERIFY_OR_REMOVE_CLAIM',
                        'REPLACE_PRESSURE_WITH_NEUTRAL_CTA',
                        'CLARIFY_BENEFIT_AND_ACTION',
                        'ALIGN_TITLE_AND_BODY',
                        'FIX_LANGUAGE_OR_GRAMMAR'
                    )
                    AND jsonb_array_length(
                        remediation_target_fields
                    ) > 0
                    AND remediation_guidance IS NOT NULL
                    AND btrim(remediation_guidance) <> ''
                    AND length(remediation_guidance) <= 500
                    AND jsonb_array_length(
                        remediation_constraints_json
                    ) > 0
                    AND NOT requires_external_fact
                )
                OR (
                    remediation_status = 'NEEDS_CONTEXT'
                    AND remediation_reason_code IN (
                        'REFERENCE_SOURCE_MISSING',
                        'SENSITIVE_CONTEXT_REQUIRED'
                    )
                    AND remediation_action_code IN (
                        'SHORTEN_TO_PROVIDER_LIMIT',
                        'REPLACE_PLACEHOLDER',
                        'REMOVE_RECIPIENT_IDENTIFIER',
                        'REMOVE_OR_MASK_PII',
                        'VERIFY_OR_REMOVE_CLAIM',
                        'REPLACE_PRESSURE_WITH_NEUTRAL_CTA',
                        'CLARIFY_BENEFIT_AND_ACTION',
                        'ALIGN_TITLE_AND_BODY',
                        'FIX_LANGUAGE_OR_GRAMMAR'
                    )
                    AND jsonb_array_length(
                        remediation_target_fields
                    ) > 0
                    AND remediation_guidance IS NOT NULL
                    AND btrim(remediation_guidance) <> ''
                    AND length(remediation_guidance) <= 500
                    AND jsonb_array_length(
                        remediation_constraints_json
                    ) > 0
                    AND requires_external_fact
                )
                OR (
                    remediation_status = 'NOT_AVAILABLE'
                    AND remediation_reason_code IN (
                        'SAFE_TEMPLATE_UNAVAILABLE',
                        'SEMANTIC_EVALUATION_INCOMPLETE',
                        'SOURCE_EXPIRED',
                        'CONFLICTING_REMEDIATIONS'
                    )
                    AND remediation_action_code IS NULL
                    AND remediation_target_fields = '[]'::jsonb
                    AND remediation_guidance IS NULL
                    AND remediation_constraints_json = '[]'::jsonb
                    AND NOT requires_external_fact
                )
                OR (
                    remediation_status = 'NOT_APPLICABLE'
                    AND remediation_reason_code = 'NO_ACTION_REQUIRED'
                    AND remediation_action_code IS NULL
                    AND remediation_target_fields = '[]'::jsonb
                    AND remediation_guidance IS NULL
                    AND remediation_constraints_json = '[]'::jsonb
                    AND NOT requires_external_fact
                )
            )
        );

DROP TRIGGER trg_push_row_evaluations_terminal_immutable
    ON push_row_evaluations;

WITH ranked AS (
    SELECT finding.row_evaluation_id,
           finding.id AS finding_id,
           finding.remediation_status,
           finding.remediation_reason_code,
           finding.remediation_action_code,
           finding.remediation_target_fields,
           finding.remediation_guidance,
           CASE finding.severity
               WHEN 'CRITICAL' THEN 0
               WHEN 'HIGH' THEN 1
               WHEN 'MEDIUM' THEN 2
               WHEN 'LOW' THEN 3
               ELSE 4
           END AS severity_order,
           CASE finding.source
               WHEN 'DETERMINISTIC' THEN 0
               ELSE 1
           END AS source_order,
           row_number() OVER (
               PARTITION BY
                   finding.row_evaluation_id,
                   finding.remediation_status,
                   finding.remediation_reason_code,
                   CASE
                       WHEN finding.remediation_reason_code =
                           'CONFLICTING_REMEDIATIONS'
                           THEN finding.id::text
                       ELSE finding.remediation_action_code
                   END,
                   finding.remediation_target_fields
               ORDER BY
                   CASE finding.severity
                       WHEN 'CRITICAL' THEN 0
                       WHEN 'HIGH' THEN 1
                       WHEN 'MEDIUM' THEN 2
                       WHEN 'LOW' THEN 3
                       ELSE 4
                   END,
                   CASE finding.source
                       WHEN 'DETERMINISTIC' THEN 0
                       ELSE 1
                   END,
                   finding.id
           ) AS duplicate_order
      FROM push_evaluation_findings finding
),
aggregated AS (
    SELECT ranked.row_evaluation_id,
           count(*) FILTER (
               WHERE ranked.remediation_status <> 'NOT_APPLICABLE'
                 AND ranked.duplicate_order = 1
           ) AS actionable_count,
           count(*) FILTER (
               WHERE ranked.remediation_status IN (
                   'AVAILABLE',
                   'NEEDS_CONTEXT'
               )
                 AND ranked.duplicate_order = 1
           ) AS usable_count,
           count(*) FILTER (
               WHERE ranked.remediation_status = 'NOT_AVAILABLE'
                 AND ranked.duplicate_order = 1
           ) AS unavailable_count,
           jsonb_agg(
               ranked.finding_id::text
               ORDER BY
                   ranked.severity_order,
                   ranked.source_order,
                   ranked.finding_id
           ) FILTER (
               WHERE ranked.remediation_status <> 'NOT_APPLICABLE'
                 AND ranked.duplicate_order = 1
           ) AS ordered_finding_ids,
           string_agg(
               ranked.remediation_guidance,
               ' Затем: '
               ORDER BY
                   ranked.severity_order,
                   ranked.source_order,
                   ranked.finding_id
           ) FILTER (
               WHERE ranked.remediation_status IN (
                   'AVAILABLE',
                   'NEEDS_CONTEXT'
               )
                 AND ranked.duplicate_order = 1
           ) AS summary,
           (
               array_agg(
                   ranked.remediation_reason_code
                   ORDER BY
                       ranked.severity_order,
                       ranked.source_order,
                       ranked.finding_id
               ) FILTER (
                   WHERE ranked.remediation_status = 'NOT_AVAILABLE'
                     AND ranked.duplicate_order = 1
               )
           )[1] AS unavailable_reason
      FROM ranked
     GROUP BY ranked.row_evaluation_id
),
plans AS (
    SELECT evaluation.id AS row_evaluation_id,
           COALESCE(aggregated.actionable_count, 0)
               AS actionable_count,
           COALESCE(aggregated.usable_count, 0) AS usable_count,
           COALESCE(aggregated.unavailable_count, 0)
               AS unavailable_count,
           COALESCE(
               aggregated.ordered_finding_ids,
               '[]'::jsonb
           ) AS ordered_finding_ids,
           aggregated.summary,
           aggregated.unavailable_reason
      FROM push_row_evaluations evaluation
      LEFT JOIN aggregated
        ON aggregated.row_evaluation_id = evaluation.id
)
UPDATE push_row_evaluations evaluation
   SET recommendation_policy_version = 'push-remediation-v1',
       improvement_plan_json = jsonb_build_object(
           'status',
           CASE
               WHEN plans.usable_count > 0
                   AND plans.unavailable_count = 0 THEN 'AVAILABLE'
               WHEN plans.usable_count > 0
                   AND plans.unavailable_count > 0 THEN 'PARTIAL'
               WHEN plans.actionable_count > 0 THEN 'NOT_AVAILABLE'
               ELSE 'NOT_APPLICABLE'
           END,
           'reasonCode',
           CASE
               WHEN plans.usable_count > 0
                   AND plans.unavailable_count = 0 THEN NULL
               WHEN plans.unavailable_count > 0
                   THEN plans.unavailable_reason
               ELSE 'NO_ACTION_REQUIRED'
           END,
           'summary',
           CASE
               WHEN plans.usable_count > 0
                   THEN left('Сначала: ' || plans.summary, 500)
               ELSE NULL
           END,
           'orderedFindingIds',
           plans.ordered_finding_ids,
           'generatedRewriteAvailable',
           FALSE,
           'definitionVersion',
           'push-remediation-v1'
       )
  FROM plans
 WHERE plans.row_evaluation_id = evaluation.id;

CREATE TRIGGER trg_push_row_evaluations_terminal_immutable
    BEFORE UPDATE OR DELETE ON push_row_evaluations
    FOR EACH ROW
    EXECUTE FUNCTION guard_terminal_push_row_evaluation();

ALTER TABLE push_row_evaluations
    ADD CONSTRAINT chk_push_row_evaluations_remediation_plan
        CHECK (
            recommendation_policy_version = 'push-remediation-v1'
            AND jsonb_typeof(improvement_plan_json) = 'object'
            AND improvement_plan_json ->> 'status' IN (
                'AVAILABLE',
                'PARTIAL',
                'NOT_AVAILABLE',
                'NOT_APPLICABLE'
            )
            AND improvement_plan_json
                ->> 'generatedRewriteAvailable' = 'false'
            AND improvement_plan_json
                ->> 'definitionVersion' = 'push-remediation-v1'
            AND jsonb_typeof(
                improvement_plan_json -> 'orderedFindingIds'
            ) = 'array'
            AND (
                (
                    improvement_plan_json ->> 'status' = 'AVAILABLE'
                    AND (
                        improvement_plan_json -> 'reasonCode' IS NULL
                        OR improvement_plan_json
                            -> 'reasonCode' = 'null'::jsonb
                    )
                    AND btrim(
                        improvement_plan_json ->> 'summary'
                    ) <> ''
                    AND jsonb_array_length(
                        improvement_plan_json -> 'orderedFindingIds'
                    ) > 0
                )
                OR (
                    improvement_plan_json ->> 'status' = 'PARTIAL'
                    AND improvement_plan_json ->> 'reasonCode' IN (
                        'SAFE_TEMPLATE_UNAVAILABLE',
                        'SEMANTIC_EVALUATION_INCOMPLETE',
                        'SOURCE_EXPIRED',
                        'CONFLICTING_REMEDIATIONS'
                    )
                    AND btrim(
                        improvement_plan_json ->> 'summary'
                    ) <> ''
                    AND jsonb_array_length(
                        improvement_plan_json -> 'orderedFindingIds'
                    ) > 0
                )
                OR (
                    improvement_plan_json
                        ->> 'status' = 'NOT_AVAILABLE'
                    AND improvement_plan_json ->> 'reasonCode' IN (
                        'SAFE_TEMPLATE_UNAVAILABLE',
                        'SEMANTIC_EVALUATION_INCOMPLETE',
                        'SOURCE_EXPIRED',
                        'CONFLICTING_REMEDIATIONS'
                    )
                    AND improvement_plan_json -> 'summary' = 'null'::jsonb
                )
                OR (
                    improvement_plan_json
                        ->> 'status' = 'NOT_APPLICABLE'
                    AND improvement_plan_json
                        ->> 'reasonCode' = 'NO_ACTION_REQUIRED'
                    AND improvement_plan_json -> 'summary' = 'null'::jsonb
                    AND improvement_plan_json
                        -> 'orderedFindingIds' = '[]'::jsonb
                )
            )
        );

COMMENT ON CONSTRAINT
    chk_push_evaluation_findings_remediation_contract
    ON push_evaluation_findings
    IS 'Only trusted push-remediation-v1 structured guidance is persisted; generated rewrites and auto-apply actions are prohibited.';
