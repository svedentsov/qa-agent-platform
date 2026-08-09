-- V413 installs broad default runtime privileges for fresh databases.  The
-- supported V466 upgrade path skips that historical default, so later
-- least-privilege grants must first clear any inherited table ACLs to keep
-- both migration paths equivalent.

DO $push_tov_runtime_acl_normalization$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    REVOKE ALL PRIVILEGES ON TABLE
        push_profile_v3_publication_snapshots,
        push_tone_of_voice_run_contexts,
        push_tone_of_voice_row_contexts,
        push_tov_calibration_corpora,
        push_tov_calibration_reports,
        push_tov_calibration_jobs
    FROM qa_runtime;

    GRANT SELECT, INSERT ON TABLE
        push_profile_v3_publication_snapshots,
        push_tone_of_voice_run_contexts,
        push_tone_of_voice_row_contexts
    TO qa_runtime;

    GRANT SELECT ON TABLE
        push_tov_calibration_corpora
    TO qa_runtime;

    GRANT SELECT, INSERT ON TABLE
        push_tov_calibration_reports
    TO qa_runtime;

    GRANT SELECT, INSERT, UPDATE ON TABLE
        push_tov_calibration_jobs
    TO qa_runtime;
END
$push_tov_runtime_acl_normalization$;
