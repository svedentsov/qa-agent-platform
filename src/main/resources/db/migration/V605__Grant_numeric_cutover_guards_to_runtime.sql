-- PCQG-E11: V604 label guards execute inside qa_runtime write paths. The
-- production default privileges deliberately expose new functions only to
-- qa_migrator, so grant the four exact functions used by those triggers.

DO $pcqg_e11_numeric_guard_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        EXECUTE 'GRANT EXECUTE ON FUNCTION '
            || 'push_numeric_v2_runtime_eligible(JSONB) TO qa_runtime';
        EXECUTE 'GRANT EXECUTE ON FUNCTION '
            || 'push_numeric_v2_publication_eligible(JSONB) TO qa_runtime';
        EXECUTE 'GRANT EXECUTE ON FUNCTION '
            || 'guard_push_numeric_v2_template_labels() TO qa_runtime';
        EXECUTE 'GRANT EXECUTE ON FUNCTION '
            || 'guard_push_numeric_v2_prompt_labels() TO qa_runtime';

        IF NOT has_function_privilege(
            'qa_runtime',
            'push_numeric_v2_runtime_eligible(jsonb)',
            'EXECUTE'
        ) OR NOT has_function_privilege(
            'qa_runtime',
            'push_numeric_v2_publication_eligible(jsonb)',
            'EXECUTE'
        ) OR NOT has_function_privilege(
            'qa_runtime',
            'guard_push_numeric_v2_template_labels()',
            'EXECUTE'
        ) OR NOT has_function_privilege(
            'qa_runtime',
            'guard_push_numeric_v2_prompt_labels()',
            'EXECUTE'
        ) THEN
            RAISE EXCEPTION 'numeric cutover guard ACL is incomplete'
                USING ERRCODE = '42501';
        END IF;
    END IF;
END
$pcqg_e11_numeric_guard_acl$;
