-- PQ-DATASET: give dataset access its own least-privilege capabilities.
-- Existing profile permissions remain available for profile work; they no longer
-- authorize dataset operations in the application services.

INSERT INTO iam_permissions (
    id, code, category, name, description, risk_level, audience,
    grant_policy, direct_grant_allowed, display_order, enabled
) VALUES
    ('10000000-0000-0000-0000-000000000888', 'PUSH_QUALITY_DATASET_READ',
     'PUSH_QUALITY', 'Просмотр наборов push-проверки',
     'Просмотр доступных наборов, строк, версий и результатов запусков.',
     'LOW', 'HUMAN', 'ASSIGNABLE', TRUE, 716, TRUE),
    ('10000000-0000-0000-0000-000000000889', 'PUSH_QUALITY_DATASET_CREATE',
     'PUSH_QUALITY', 'Создание наборов push-проверки',
     'Создание наборов и новых строк в наборах.',
     'MEDIUM', 'HUMAN', 'ASSIGNABLE', TRUE, 717, TRUE),
    ('10000000-0000-0000-0000-000000000890', 'PUSH_QUALITY_DATASET_EDIT',
     'PUSH_QUALITY', 'Изменение наборов push-проверки',
     'Изменение, архивирование и версионирование наборов и их строк.',
     'HIGH', 'HUMAN', 'ASSIGNABLE', TRUE, 718, TRUE),
    ('10000000-0000-0000-0000-000000000891', 'PUSH_QUALITY_DATASET_RUN',
     'PUSH_QUALITY', 'Запуск наборов push-проверки',
     'Запуск проверок и повторный запуск результатов для наборов.',
     'HIGH', 'HUMAN', 'ASSIGNABLE', TRUE, 719, TRUE)
ON CONFLICT (code) DO NOTHING;

INSERT INTO iam_permission_dependencies (permission_id, required_permission_id)
SELECT permission.id, required.id
FROM (VALUES
    ('PUSH_QUALITY_DATASET_READ', 'PLATFORM_USE'),
    ('PUSH_QUALITY_DATASET_CREATE', 'PUSH_QUALITY_DATASET_READ'),
    ('PUSH_QUALITY_DATASET_EDIT', 'PUSH_QUALITY_DATASET_READ'),
    ('PUSH_QUALITY_DATASET_RUN', 'PUSH_QUALITY_DATASET_READ')
) AS edge(permission_code, required_code)
JOIN iam_permissions permission ON permission.code = edge.permission_code
JOIN iam_permissions required ON required.code = edge.required_code
ON CONFLICT DO NOTHING;

-- A role that could previously use the dataset boundary through profile rights
-- receives the equivalent dataset rights. No new rights are inferred for roles
-- that did not have the old profile capability.
INSERT INTO iam_role_permissions (role_id, permission_id, reason)
SELECT role.id,
       permission.id,
       'PQ-DATASET backfill preserving prior profile-based dataset access'
  FROM iam_roles role
  JOIN iam_role_permissions legacy_grant
    ON legacy_grant.role_id = role.id
  JOIN iam_permissions legacy_permission
    ON legacy_permission.id = legacy_grant.permission_id
   AND legacy_permission.code = 'PUSH_QUALITY_PROFILE_READ'
  JOIN iam_permissions permission
    ON permission.code = 'PUSH_QUALITY_DATASET_READ'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO iam_role_permissions (role_id, permission_id, reason)
SELECT role.id,
       permission.id,
       'PQ-DATASET backfill preserving prior profile-based dataset access'
  FROM iam_roles role
  JOIN iam_role_permissions legacy_grant
    ON legacy_grant.role_id = role.id
  JOIN iam_permissions legacy_permission
    ON legacy_permission.id = legacy_grant.permission_id
   AND legacy_permission.code = 'PUSH_QUALITY_PROFILE_EDIT'
  JOIN iam_permissions permission
    ON permission.code IN (
        'PUSH_QUALITY_DATASET_READ',
        'PUSH_QUALITY_DATASET_CREATE',
        'PUSH_QUALITY_DATASET_EDIT',
        'PUSH_QUALITY_DATASET_RUN'
    )
ON CONFLICT (role_id, permission_id) DO NOTHING;

UPDATE iam_authorization_state
   SET catalog_version = GREATEST(catalog_version, 10),
       updated_at = now()
 WHERE singleton_id = 1;
