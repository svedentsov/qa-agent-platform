-- Persist user-editable audit identity independently of the uploaded filename.
ALTER TABLE push_evaluation_runs
    ADD COLUMN audit_name VARCHAR(160) NOT NULL DEFAULT 'Аудит',
    ADD COLUMN audit_description VARCHAR(1000);

UPDATE push_evaluation_runs
   SET audit_name = COALESCE(
       NULLIF(
           btrim(
               left(
                   regexp_replace(
                       COALESCE(
                           preflight_summary_json ->> 'sourceFilename',
                           ''
                       ),
                       '[[:cntrl:]]',
                       '',
                       'g'
                   ),
                   160
               )
           ),
           ''
       ),
       'Аудит'
   );

ALTER TABLE push_evaluation_runs
    ADD CONSTRAINT chk_push_evaluation_runs_audit_name
        CHECK (
            audit_name = btrim(audit_name)
            AND char_length(audit_name) BETWEEN 1 AND 160
            AND audit_name !~ '[[:cntrl:]]'
        ),
    ADD CONSTRAINT chk_push_evaluation_runs_audit_description
        CHECK (
            audit_description IS NULL
            OR (
                audit_description = btrim(audit_description)
                AND char_length(audit_description) BETWEEN 1 AND 1000
                AND audit_description !~ '[[:cntrl:]]'
            )
        );

COMMENT ON COLUMN push_evaluation_runs.audit_name IS
    'Persistent, user-editable display name of the audit; initially derived from the source filename.';
COMMENT ON COLUMN push_evaluation_runs.audit_description IS
    'Optional, user-editable description of the audit.';
