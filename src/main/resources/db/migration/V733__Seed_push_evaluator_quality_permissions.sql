-- Least-privilege permissions for evaluator-quality evidence, annotation and
-- governance. No legacy profile editor role is granted these capabilities:
-- projects must opt users into the appropriate responsibilities explicitly.
DO $push_evaluator_quality_permissions$
BEGIN
    IF to_regclass('public.iam_permissions') IS NULL THEN
        RETURN;
    END IF;

    INSERT INTO iam_permissions (
        id, code, category, name, description, risk_level, audience,
        grant_policy, direct_grant_allowed, display_order, enabled
    ) VALUES
        ('10000000-0000-0000-0000-000000000733',
         'PUSH_QUALITY_EVALUATION_READ', 'PUSH_QUALITY',
         'Просмотр качества push-проверок',
         'Просмотр Matrix, динамики, метрик и рекомендаций без скрытого oracle.',
         'LOW', 'HUMAN', 'ASSIGNABLE', TRUE, 770, TRUE),
        ('10000000-0000-0000-0000-000000000734',
         'PUSH_QUALITY_ORACLE_READ', 'PUSH_QUALITY',
         'Просмотр oracle push-проверок',
         'Просмотр held-out и adjudicated oracle с разрешёнными строками evidence.',
         'CRITICAL', 'HUMAN', 'ASSIGNABLE', TRUE, 780, TRUE),
        ('10000000-0000-0000-0000-000000000735',
         'PUSH_QUALITY_ANNOTATE', 'PUSH_QUALITY',
         'Разметка production-выборок',
         'Получение blind assignment и отправка собственного независимого vote.',
         'MEDIUM', 'HUMAN', 'ASSIGNABLE', TRUE, 790, TRUE),
        ('10000000-0000-0000-0000-000000000736',
         'PUSH_QUALITY_ADJUDICATE', 'PUSH_QUALITY',
         'Adjudication production-разметки',
         'Просмотр расхождений после двух votes и отправка adjudication.',
         'HIGH', 'HUMAN', 'ASSIGNABLE', TRUE, 800, TRUE),
        ('10000000-0000-0000-0000-000000000737',
         'PUSH_QUALITY_EVALUATOR_APPROVE', 'PUSH_QUALITY',
         'Approval версий push-проверок',
         'Финальный human verdict без возможности обхода hard gates.',
         'CRITICAL', 'HUMAN', 'ASSIGNABLE', TRUE, 810, TRUE),
        ('10000000-0000-0000-0000-000000000738',
         'PUSH_QUALITY_EVALUATOR_APPROVE_OVERRIDE', 'PUSH_QUALITY',
         'Override soft-регрессии push-проверок',
         'Обоснованный soft override; hard gates нельзя обойти.',
         'CRITICAL', 'HUMAN', 'ASSIGNABLE', TRUE, 820, TRUE),
        ('10000000-0000-0000-0000-000000000739',
         'PUSH_QUALITY_EVALUATION_POLICY_MANAGE', 'PUSH_QUALITY',
         'Управление quality policy',
         'Создание и публикация policy, pin и unpin golden baseline.',
         'CRITICAL', 'HUMAN', 'ASSIGNABLE', TRUE, 830, TRUE)
    ON CONFLICT (code) DO NOTHING;

    INSERT INTO iam_permission_dependencies (
        permission_id, required_permission_id
    )
    SELECT permission.id, required.id
      FROM (VALUES
          ('PUSH_QUALITY_EVALUATION_READ', 'PLATFORM_USE'),
          ('PUSH_QUALITY_ORACLE_READ', 'PUSH_QUALITY_EVALUATION_READ'),
          ('PUSH_QUALITY_ANNOTATE', 'PUSH_QUALITY_EVALUATION_READ'),
          ('PUSH_QUALITY_ADJUDICATE', 'PUSH_QUALITY_EVALUATION_READ'),
          ('PUSH_QUALITY_EVALUATOR_APPROVE', 'PUSH_QUALITY_EVALUATION_READ'),
          ('PUSH_QUALITY_EVALUATOR_APPROVE_OVERRIDE',
           'PUSH_QUALITY_EVALUATOR_APPROVE'),
          ('PUSH_QUALITY_EVALUATION_POLICY_MANAGE',
           'PUSH_QUALITY_EVALUATION_READ')
      ) AS edge(permission_code, required_code)
      JOIN iam_permissions permission
        ON permission.code = edge.permission_code
      JOIN iam_permissions required
        ON required.code = edge.required_code
    ON CONFLICT DO NOTHING;

    IF to_regclass('public.iam_authorization_state') IS NOT NULL THEN
        UPDATE iam_authorization_state
           SET catalog_version = GREATEST(catalog_version, 7),
               updated_at = now()
         WHERE singleton_id = 1;
    END IF;
END
$push_evaluator_quality_permissions$;
