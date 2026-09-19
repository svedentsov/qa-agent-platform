-- PRJ-P1-04: project actions are separated from the broad PLATFORM_USE right.
--
-- Existing roles that already held PLATFORM_USE receive the non-destructive
-- project rights they had before this split. Project deletion deliberately
-- remains an explicit separate grant.

INSERT INTO iam_permissions (
    id, code, category, name, description, risk_level, audience,
    grant_policy, direct_grant_allowed, display_order, enabled
) VALUES
    ('10000000-0000-0000-0000-000000000883', 'PROJECT_VIEW', 'PROJECTS',
     'Просмотр проектов',
     'Просмотр доступных проектов и их метаданных в разрешённой области.',
     'LOW', 'HUMAN', 'ASSIGNABLE', TRUE, 20, TRUE),
    ('10000000-0000-0000-0000-000000000884', 'PROJECT_CREATE', 'PROJECTS',
     'Создание проектов',
     'Создание новых проектов платформы.',
     'MEDIUM', 'HUMAN', 'ASSIGNABLE', TRUE, 30, TRUE),
    ('10000000-0000-0000-0000-000000000885', 'PROJECT_EDIT', 'PROJECTS',
     'Редактирование проектов',
     'Изменение метаданных проектов, которыми владеет пользователь.',
     'MEDIUM', 'HUMAN', 'ASSIGNABLE', TRUE, 40, TRUE),
    ('10000000-0000-0000-0000-000000000886', 'PROJECT_ARCHIVE', 'PROJECTS',
     'Архивация проектов',
     'Архивация и восстановление проектов, которыми владеет пользователь.',
     'HIGH', 'HUMAN', 'ASSIGNABLE', TRUE, 50, TRUE),
    ('10000000-0000-0000-0000-000000000887', 'PROJECT_DELETE', 'PROJECTS',
     'Удаление проектов',
     'Безвозвратное удаление проекта и связанных данных при выполнении защитных проверок.',
     'CRITICAL', 'HUMAN', 'ASSIGNABLE', TRUE, 60, TRUE)
ON CONFLICT (code) DO NOTHING;

INSERT INTO iam_permission_dependencies (permission_id, required_permission_id)
SELECT permission.id, required.id
FROM (VALUES
    ('PROJECT_VIEW', 'PLATFORM_USE'),
    ('PROJECT_CREATE', 'PROJECT_VIEW'),
    ('PROJECT_EDIT', 'PROJECT_VIEW'),
    ('PROJECT_ARCHIVE', 'PROJECT_VIEW'),
    ('PROJECT_DELETE', 'PROJECT_VIEW')
) AS edge(permission_code, required_code)
JOIN iam_permissions permission ON permission.code = edge.permission_code
JOIN iam_permissions required ON required.code = edge.required_code
ON CONFLICT DO NOTHING;

INSERT INTO iam_role_permissions (role_id, permission_id, reason)
SELECT role.id,
       permission.id,
       'PRJ-P1-04 backfill preserving prior PLATFORM_USE project access'
  FROM iam_roles role
  JOIN iam_role_permissions platform_use_grant
    ON platform_use_grant.role_id = role.id
  JOIN iam_permissions platform_use
    ON platform_use.id = platform_use_grant.permission_id
   AND platform_use.code = 'PLATFORM_USE'
  JOIN iam_permissions permission
    ON permission.code IN (
        'PROJECT_VIEW',
        'PROJECT_CREATE',
        'PROJECT_EDIT',
        'PROJECT_ARCHIVE'
    )
ON CONFLICT (role_id, permission_id) DO NOTHING;

UPDATE iam_authorization_state
   SET catalog_version = GREATEST(catalog_version, 9),
       updated_at = now()
 WHERE singleton_id = 1;
