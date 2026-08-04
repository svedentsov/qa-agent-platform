-- Separate human capabilities for project-owned Tone of Voice references and
-- immutable Tone of Voice policy publication.
DO $tone_of_voice_permissions$
BEGIN
    IF to_regclass('public.iam_permissions') IS NULL THEN
        RETURN;
    END IF;

    INSERT INTO iam_permissions (
        id, code, category, name, description, risk_level, audience,
        grant_policy, direct_grant_allowed, display_order, enabled
    ) VALUES
        (
            '10000000-0000-0000-0000-000000000507',
            'TOV_REFERENCE_EDIT',
            'PUSH_QUALITY',
            'Редактирование справочников Tone of Voice',
            'Создание versioned project-справочников Tone of Voice без изменения централизованных политик.',
            'HIGH', 'HUMAN', 'ASSIGNABLE', TRUE, 760, TRUE
        ),
        (
            '10000000-0000-0000-0000-000000000508',
            'TOV_POLICY_PUBLISH',
            'PUSH_QUALITY',
            'Публикация политики Tone of Voice',
            'Публикация неизменяемой версии политики и её справочников для новых аудитов.',
            'CRITICAL', 'HUMAN', 'ASSIGNABLE', TRUE, 770, TRUE
        )
    ON CONFLICT (code) DO NOTHING;

    INSERT INTO iam_permission_dependencies (
        permission_id, required_permission_id
    )
    SELECT permission.id, required.id
      FROM (VALUES
          ('TOV_REFERENCE_EDIT', 'PUSH_QUALITY_PROFILE_EDIT'),
          ('TOV_POLICY_PUBLISH', 'PUSH_QUALITY_PROFILE_PUBLISH'),
          ('TOV_POLICY_PUBLISH', 'TOV_REFERENCE_EDIT')
      ) AS edge(permission_code, required_code)
      JOIN iam_permissions permission
        ON permission.code = edge.permission_code
      JOIN iam_permissions required
        ON required.code = edge.required_code
    ON CONFLICT DO NOTHING;

    IF to_regclass('public.iam_authorization_state') IS NOT NULL THEN
        UPDATE iam_authorization_state
           SET catalog_version = GREATEST(catalog_version, 6),
               updated_at = now()
         WHERE singleton_id = 1;
    END IF;
END
$tone_of_voice_permissions$;
