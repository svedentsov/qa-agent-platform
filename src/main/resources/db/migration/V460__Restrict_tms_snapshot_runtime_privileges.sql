-- Default privileges intentionally keep runtime tables broadly writable. TMS source snapshots
-- are a special append-only evidence store: the application only needs to insert and read them.

REVOKE ALL ON TABLE agent_tms_source_snapshots FROM PUBLIC;

DO $agent_tms_snapshot_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER
            ON TABLE agent_tms_source_snapshots
            FROM qa_runtime;
        GRANT SELECT, INSERT
            ON TABLE agent_tms_source_snapshots
            TO qa_runtime;
    END IF;
END;
$agent_tms_snapshot_runtime_acl$;
