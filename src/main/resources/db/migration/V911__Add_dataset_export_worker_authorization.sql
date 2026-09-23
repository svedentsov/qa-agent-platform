-- P2-10: restart-safe, non-authoritative local IAM evidence for async exports.
-- The worker revalidates these snapshots before generation, artifact write and
-- completion. External identity claims are deliberately not persisted.

ALTER TABLE push_quality_dataset_export_jobs
    ADD COLUMN authorization_actor_user_id UUID,
    ADD COLUMN authorization_stamp VARCHAR(128),
    ADD COLUMN authorization_captured_at TIMESTAMPTZ,
    ADD COLUMN oracle_authorization_stamp VARCHAR(128),
    ADD COLUMN oracle_authorization_captured_at TIMESTAMPTZ;

-- A pre-P2-10 async job lacks replay-safe authorization evidence. It cannot
-- become executable through a compatibility fallback, so it fails closed.
WITH db_time AS MATERIALIZED (
    SELECT clock_timestamp() AS occurred_at
)
UPDATE push_quality_dataset_export_jobs job
   SET status = 'FAILED',
       worker_eligible = FALSE,
       failure_code = 'PUSH_DATASET_EXPORT_AUTHORIZATION_EVIDENCE_REQUIRED',
       completed_at = db_time.occurred_at,
       lease_owner = NULL,
       lease_token = NULL,
       lease_expires_at = NULL,
       updated_at = db_time.occurred_at
  FROM db_time
 WHERE job.worker_eligible
   AND job.status IN ('PENDING', 'RUNNING')
   AND job.authorization_actor_user_id IS NULL;

-- Terminal legacy jobs are retained as history but must not satisfy the new
-- worker-eligibility invariant without authorization evidence.
UPDATE push_quality_dataset_export_jobs
   SET worker_eligible = FALSE
 WHERE worker_eligible
   AND authorization_actor_user_id IS NULL;

ALTER TABLE push_quality_dataset_export_jobs
    ADD CONSTRAINT ck_push_quality_dataset_export_job_authorization_v911 CHECK (
        (
            authorization_actor_user_id IS NULL
            AND authorization_stamp IS NULL
            AND authorization_captured_at IS NULL
            AND oracle_authorization_stamp IS NULL
            AND oracle_authorization_captured_at IS NULL
        )
        OR (
            authorization_actor_user_id IS NOT NULL
            AND btrim(authorization_stamp) <> ''
            AND authorization_captured_at IS NOT NULL
            AND (
                oracle_profile = 'PRIVILEGED'
                AND btrim(oracle_authorization_stamp) <> ''
                AND oracle_authorization_captured_at IS NOT NULL
                OR oracle_profile = 'REDACTED'
                AND oracle_authorization_stamp IS NULL
                AND oracle_authorization_captured_at IS NULL
            )
        )
    ),
    ADD CONSTRAINT ck_push_quality_dataset_export_job_worker_authorization_v911
        CHECK (
            NOT worker_eligible
            OR (
                authorization_actor_user_id IS NOT NULL
                AND authorization_stamp IS NOT NULL
                AND authorization_captured_at IS NOT NULL
                AND (
                    oracle_profile = 'REDACTED'
                    AND oracle_authorization_stamp IS NULL
                    AND oracle_authorization_captured_at IS NULL
                    OR oracle_profile = 'PRIVILEGED'
                    AND oracle_authorization_stamp IS NOT NULL
                    AND oracle_authorization_captured_at IS NOT NULL
                )
            )
        );

COMMENT ON COLUMN push_quality_dataset_export_jobs.authorization_actor_user_id IS
    'P2-10 local IAM actor for worker revalidation; never an authorization decision by itself.';
COMMENT ON COLUMN push_quality_dataset_export_jobs.authorization_stamp IS
    'P2-10 local IAM authorization stamp required before worker side effects.';
