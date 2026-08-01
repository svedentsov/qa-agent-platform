-- Project-scoped profile-builder capabilities. The guarded block keeps the
-- Push Quality modular migration suite executable without the IAM module.
DO $push_profile_builder_permissions$
BEGIN
    IF to_regclass('public.iam_permissions') IS NULL THEN
        RETURN;
    END IF;

    INSERT INTO iam_permissions (
        id, code, category, name, description, risk_level, audience,
        grant_policy, direct_grant_allowed, display_order, enabled
    ) VALUES
        ('10000000-0000-0000-0000-000000000501', 'PUSH_QUALITY_PROFILE_READ',
         'PUSH_QUALITY', 'Просмотр профилей push-проверки',
         'Просмотр каталога, версий и статусов профилей оценки push-уведомлений.',
         'LOW', 'HUMAN', 'ASSIGNABLE', TRUE, 700, TRUE),
        ('10000000-0000-0000-0000-000000000502', 'PUSH_QUALITY_PROFILE_EDIT',
         'PUSH_QUALITY', 'Редактирование профилей push-проверки',
         'Создание, изменение и проверка черновиков профилей оценки.',
         'MEDIUM', 'HUMAN', 'ASSIGNABLE', TRUE, 710, TRUE),
        ('10000000-0000-0000-0000-000000000503', 'PUSH_QUALITY_PROMPT_EDIT',
         'PUSH_QUALITY', 'Редактирование промптов push-проверки',
         'Просмотр и изменение сырых промптов только в черновиках профилей.',
         'HIGH', 'HUMAN', 'ASSIGNABLE', TRUE, 720, TRUE),
        ('10000000-0000-0000-0000-000000000504', 'PUSH_QUALITY_PROMPT_CALIBRATE',
         'PUSH_QUALITY', 'Контроль качества промптов',
         'Запуск development-проверок и полного контроля качества промптов.',
         'HIGH', 'HUMAN', 'ASSIGNABLE', TRUE, 730, TRUE),
        ('10000000-0000-0000-0000-000000000505', 'PUSH_QUALITY_PROFILE_PUBLISH',
         'PUSH_QUALITY', 'Публикация профилей push-проверки',
         'Публикация, назначение по умолчанию и вывод версий из использования.',
         'CRITICAL', 'HUMAN', 'ASSIGNABLE', TRUE, 740, TRUE)
    ON CONFLICT (code) DO NOTHING;

    INSERT INTO iam_permission_dependencies (
        permission_id, required_permission_id
    )
    SELECT permission.id, required.id
      FROM (VALUES
          ('PUSH_QUALITY_PROFILE_READ', 'PLATFORM_USE'),
          ('PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_PROFILE_READ'),
          ('PUSH_QUALITY_PROMPT_EDIT', 'PUSH_QUALITY_PROFILE_EDIT'),
          ('PUSH_QUALITY_PROMPT_CALIBRATE', 'PUSH_QUALITY_PROMPT_EDIT'),
          ('PUSH_QUALITY_PROFILE_PUBLISH', 'PUSH_QUALITY_PROFILE_EDIT')
      ) AS edge(permission_code, required_code)
      JOIN iam_permissions permission
        ON permission.code = edge.permission_code
      JOIN iam_permissions required
        ON required.code = edge.required_code
    ON CONFLICT DO NOTHING;

    IF to_regclass('public.iam_authorization_state') IS NOT NULL THEN
        UPDATE iam_authorization_state
           SET catalog_version = GREATEST(catalog_version, 4),
               updated_at = now()
         WHERE singleton_id = 1;
    END IF;
END
$push_profile_builder_permissions$;
