-- Sensitive read capability for exact Push Quality LLM request/result traces.
DO $push_quality_llm_trace_permission$
BEGIN
    IF to_regclass('public.iam_permissions') IS NULL THEN
        RETURN;
    END IF;

    INSERT INTO iam_permissions (
        id, code, category, name, description, risk_level, audience,
        grant_policy, direct_grant_allowed, display_order, enabled
    ) VALUES (
        '10000000-0000-0000-0000-000000000506',
        'PUSH_QUALITY_LLM_TRACE_READ',
        'PUSH_QUALITY',
        'Просмотр LLM-трассировки push-проверки',
        'Расшифровка точного запроса и принятого структурированного ответа LLM для аудита push-контента.',
        'CRITICAL', 'HUMAN', 'ADMIN_ONLY', FALSE, 750, TRUE
    )
    ON CONFLICT (code) DO NOTHING;

    INSERT INTO iam_permission_dependencies (
        permission_id, required_permission_id
    )
    SELECT permission.id, required.id
      FROM (VALUES
          ('PUSH_QUALITY_LLM_TRACE_READ', 'PLATFORM_USE')
      ) AS edge(permission_code, required_code)
      JOIN iam_permissions permission
        ON permission.code = edge.permission_code
      JOIN iam_permissions required
        ON required.code = edge.required_code
    ON CONFLICT DO NOTHING;

    IF to_regclass('public.iam_authorization_state') IS NOT NULL THEN
        UPDATE iam_authorization_state
           SET catalog_version = GREATEST(catalog_version, 5),
               updated_at = now()
         WHERE singleton_id = 1;
    END IF;
END
$push_quality_llm_trace_permission$;
