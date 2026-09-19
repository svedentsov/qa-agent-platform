-- Preserve direct human grants after the project and dataset permission splits.
-- The legacy grants remain in place; this migration adds only their direct
-- equivalents and keeps the original assignment metadata where possible.

INSERT INTO iam_user_permissions (
    user_id, permission_id, assigned_at, assigned_by, reason
)
SELECT DISTINCT ON (direct_grant.user_id, target_permission.id)
       direct_grant.user_id,
       target_permission.id,
       direct_grant.assigned_at,
       direct_grant.assigned_by,
       'V889 direct permission backfill from ' || source_permission.code
  FROM iam_user_permissions AS direct_grant
  JOIN iam_permissions AS source_permission
    ON source_permission.id = direct_grant.permission_id
  JOIN (
      VALUES
          ('PLATFORM_USE', 'PROJECT_VIEW'),
          ('PLATFORM_USE', 'PROJECT_CREATE'),
          ('PLATFORM_USE', 'PROJECT_EDIT'),
          ('PLATFORM_USE', 'PROJECT_ARCHIVE'),
          ('PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_DATASET_READ'),
          ('PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_DATASET_READ'),
          ('PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_DATASET_CREATE'),
          ('PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_DATASET_EDIT'),
          ('PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_DATASET_RUN')
  ) AS permission_mapping(source_code, target_code)
    ON permission_mapping.source_code = source_permission.code
  JOIN iam_permissions AS target_permission
    ON target_permission.code = permission_mapping.target_code
 ORDER BY direct_grant.user_id,
          target_permission.id,
          direct_grant.assigned_at,
          source_permission.code
ON CONFLICT (user_id, permission_id) DO NOTHING;
