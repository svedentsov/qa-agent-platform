-- The former family-specific policy publication operation has no endpoint or
-- executable service after the configurable-evaluator cutover. Profile
-- publication and project-dictionary editing are authorized independently by
-- their generic permissions, so the retired permission must not remain
-- grantable in a clean or upgraded installation.
DO $remove_retired_push_quality_policy_permission$
DECLARE
    retired_permission_id UUID;
BEGIN
    IF to_regclass('public.iam_permissions') IS NULL THEN
        RETURN;
    END IF;

    SELECT id
      INTO retired_permission_id
      FROM iam_permissions
     WHERE code = 'TOV_POLICY_PUBLISH';

    IF retired_permission_id IS NULL THEN
        RETURN;
    END IF;

    IF to_regclass('public.async_tasks') IS NOT NULL THEN
        UPDATE async_tasks
           SET required_permission = 'PUSH_QUALITY_PROFILE_PUBLISH'
         WHERE required_permission = 'TOV_POLICY_PUBLISH';
    END IF;

    IF to_regclass('public.iam_role_permissions') IS NOT NULL THEN
        DELETE FROM iam_role_permissions
         WHERE permission_id = retired_permission_id;
    END IF;

    IF to_regclass('public.iam_user_permissions') IS NOT NULL THEN
        DELETE FROM iam_user_permissions
         WHERE permission_id = retired_permission_id;
    END IF;

    IF to_regclass('public.iam_permission_dependencies') IS NOT NULL THEN
        DELETE FROM iam_permission_dependencies
         WHERE permission_id = retired_permission_id
            OR required_permission_id = retired_permission_id;
    END IF;

    DELETE FROM iam_permissions
     WHERE id = retired_permission_id;
END
$remove_retired_push_quality_policy_permission$;

DO $assert_retired_push_quality_policy_permission_removed$
BEGIN
    IF to_regclass('public.iam_permissions') IS NOT NULL
       AND EXISTS (
           SELECT 1
             FROM iam_permissions
            WHERE code = 'TOV_POLICY_PUBLISH'
       ) THEN
        RAISE EXCEPTION
            'Retired family-specific policy publication permission still exists';
    END IF;
END
$assert_retired_push_quality_policy_permission_removed$;
