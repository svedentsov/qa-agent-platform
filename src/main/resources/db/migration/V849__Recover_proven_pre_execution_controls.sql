SET LOCAL lock_timeout='5s';
SET LOCAL statement_timeout='60s';

-- Metadata-only proof of the V848 pre-execution defect. No test payload is copied.
-- In particular, FAILED plus zero progress alone never authorizes another call.
CREATE VIEW push_quality_native_control_execution_recovery_candidates AS
SELECT q.*,encode(digest(to_jsonb(q)::text,'sha256'),'hex')::char(64) AS proof_hash
FROM (
 SELECT c.id AS previous_control_id,a.project_id,c.run_id AS previous_pipeline_run_id,
  t.id AS previous_test_run_id,o.id AS previous_audit_run_id,c.revision_id AS dataset_revision_id,
  v.content_sha256::char(64) AS revision_content_hash,
  encode(digest(t.run_plan::text,'sha256'),'hex')::char(64) AS run_plan_hash,
  rows.source_rows_hash,s.batch_id,s.payload_hash::char(64) AS batch_payload_hash,s.row_count
 FROM push_quality_golden_native_controls c
 JOIN push_quality_golden_native_admissions a ON a.run_id=c.run_id
 JOIN push_quality_golden_pipeline_runs p ON p.id=c.run_id AND p.project_id=a.project_id AND p.program_id=a.program_id
 JOIN push_quality_golden_pipeline_run_datasets pd ON pd.run_id=c.run_id AND pd.golden_dataset_id=c.golden_dataset_id
 JOIN push_quality_golden_datasets g ON g.id=c.golden_dataset_id AND g.project_id=a.project_id AND g.status='READY_TO_PUBLISH'
 JOIN push_quality_dataset_test_runs t ON t.id=c.test_run_id AND t.project_id=a.project_id AND t.dataset_id=c.dataset_id
 JOIN push_evaluation_runs o ON o.id=t.operational_run_id AND o.project_id=t.project_id AND o.dataset_test_run_id=t.id
 JOIN push_evaluation_jobs j ON j.run_id=o.id AND j.project_id=o.project_id
 JOIN push_evaluator_quality_dataset_revision_evidence v ON v.id=c.revision_id AND v.id=t.dataset_revision_id AND v.dataset_id=c.dataset_id
 JOIN push_evaluation_batch_staging s ON s.run_id=o.id AND s.project_id=o.project_id
 CROSS JOIN LATERAL (
  SELECT count(*) AS n,count(*) FILTER(WHERE r.user_id_hmac IS NULL AND r.origin_row_id IS NOT NULL
   AND r.initial_row_evaluation_id IS NULL AND r.latest_row_evaluation_id IS NULL) AS untouched,
   encode(digest(jsonb_agg(jsonb_build_array(r.id,r.origin_row_id,r.content_hash,r.user_id_hmac)
    ORDER BY r.row_number)::text,'sha256'),'hex')::char(64) AS source_rows_hash
  FROM push_evaluation_rows r WHERE r.run_id=o.id AND r.project_id=o.project_id
 ) rows
 WHERE c.state='FAILED' AND c.failure_code='GOLDEN_NATIVE_CONTROL_EXECUTION_FAILED'
  AND c.attempt_number<a.maximum_attempts AND p.status IN ('FAILED','COMPLETED_WITH_REJECTIONS','CANCELLED') AND p.completed_at IS NOT NULL
  AND pd.status='FAILED' AND pd.failure_code=c.failure_code
  AND t.status='FAILED' AND t.item_count=120 AND t.completed_item_count=0 AND t.completed_at IS NOT NULL
  AND t.run_plan->>'launchPurpose'='INDEPENDENT_CONTROL'
  AND t.run_plan->'admissionDependencies'->>'mechanism'='LLM'
  AND t.run_plan->'admissionDependencies'->'inference'->>'manifestVersion'='push-semantic-resolved-inference-v1'
  AND coalesce(t.run_plan->'admissionDependencies'->'inference'->'runtimeObservation','null'::jsonb)='null'::jsonb
  AND o.status='FAILED' AND o.failure_code='DETERMINISTIC_EVALUATION_FAILED' AND o.processed_rows=0
  AND o.input_snapshot_json->'semanticVersions'->>'promptVersion' IS NULL
  AND j.status='FAILED' AND j.checkpoint_row_number=0 AND coalesce(j.lease_expires_at,clock_timestamp())<=clock_timestamp()
  AND v.item_count=120 AND v.contamination_status='CLEAN' AND rows.n=120 AND rows.untouched=120
  AND s.previous_checkpoint=0 AND s.next_checkpoint=120 AND s.row_count=120 AND s.expires_at>clock_timestamp()
  AND jsonb_array_length(s.payload_json->'rows')=120
  AND 120=(SELECT count(*) FROM jsonb_array_elements(s.payload_json->'rows') x
    JOIN push_evaluation_rows r ON r.id=(x->>'rowId')::uuid AND r.run_id=o.id AND r.project_id=o.project_id
     AND r.origin_row_id=(x->>'originRowId')::uuid AND r.content_hash=x->>'contentHash'
     AND r.user_id_hmac IS NULL AND x->>'userIdHmac' IS NULL)
  AND 120=(SELECT count(DISTINCT x->>'rowId') FROM jsonb_array_elements(s.payload_json->'rows') x)
  AND 120=(SELECT count(*) FROM push_quality_golden_native_control_members m WHERE m.control_id=c.id AND m.item_id IS NOT NULL)
  AND NOT EXISTS(SELECT 1 FROM push_quality_golden_native_control_packets b WHERE b.control_id=c.id AND NOT b.applied)
  AND NOT EXISTS(SELECT 1 FROM push_row_evaluations e WHERE e.source_run_id=o.id)
  AND NOT EXISTS(SELECT 1 FROM push_semantic_batches b WHERE b.run_id=o.id)
  AND NOT EXISTS(SELECT 1 FROM push_semantic_stage_attempts x WHERE x.run_id=o.id)
  AND NOT EXISTS(SELECT 1 FROM push_semantic_budget_reservations b WHERE b.run_id=o.id)
  AND NOT EXISTS(SELECT 1 FROM push_evaluation_batch_promotions b WHERE b.run_id=o.id)
) q;

CREATE TABLE push_quality_native_control_execution_recoveries (
 previous_control_id UUID PRIMARY KEY REFERENCES push_quality_golden_native_controls(id) ON DELETE RESTRICT,
 project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
 previous_pipeline_run_id UUID NOT NULL REFERENCES push_quality_golden_pipeline_runs(id) ON DELETE RESTRICT,
 previous_test_run_id UUID NOT NULL UNIQUE REFERENCES push_quality_dataset_test_runs(id) ON DELETE RESTRICT,
 previous_audit_run_id UUID NOT NULL UNIQUE REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
 dataset_revision_id UUID NOT NULL REFERENCES push_quality_dataset_revisions(id) ON DELETE RESTRICT,
 revision_content_hash CHAR(64) NOT NULL CHECK(revision_content_hash ~ '^[0-9a-f]{64}$'),
 run_plan_hash CHAR(64) NOT NULL CHECK(run_plan_hash ~ '^[0-9a-f]{64}$'),
 source_rows_hash CHAR(64) NOT NULL CHECK(source_rows_hash ~ '^[0-9a-f]{64}$'),
 batch_id UUID NOT NULL UNIQUE,
 batch_payload_hash CHAR(64) NOT NULL CHECK(batch_payload_hash ~ '^[0-9a-f]{64}$'),
 row_count INTEGER NOT NULL CHECK(row_count=120),
 proof_hash CHAR(64) NOT NULL CHECK(proof_hash ~ '^[0-9a-f]{64}$'),
 recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
CREATE FUNCTION guard_native_control_execution_recovery_v849() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP<>'INSERT' THEN RAISE EXCEPTION 'GOLDEN_CONTROL_EXECUTION_PROOF_IMMUTABLE' USING ERRCODE='23514'; END IF;
 IF NOT EXISTS(SELECT 1 FROM push_quality_native_control_execution_recovery_candidates p
  WHERE p.previous_control_id=NEW.previous_control_id AND to_jsonb(p)=to_jsonb(NEW)-'recorded_at') THEN
  RAISE EXCEPTION 'GOLDEN_CONTROL_EXECUTION_RECOVERY_NOT_PROVEN' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER trg_native_control_execution_recovery_v849 BEFORE INSERT OR UPDATE OR DELETE
 ON push_quality_native_control_execution_recoveries FOR EACH ROW EXECUTE FUNCTION guard_native_control_execution_recovery_v849();
CREATE TRIGGER trg_native_control_execution_recovery_no_truncate_v849 BEFORE TRUNCATE
 ON push_quality_native_control_execution_recoveries FOR EACH STATEMENT EXECUTE FUNCTION guard_native_control_execution_recovery_v849();

-- Persist eligible historical proofs before staging retention removes the temporary batches.
INSERT INTO push_quality_native_control_execution_recoveries
 SELECT p.*,clock_timestamp() FROM push_quality_native_control_execution_recovery_candidates p;

CREATE FUNCTION native_control_execution_recovery_valid_v849(previous_id UUID) RETURNS BOOLEAN LANGUAGE sql STABLE AS $$
 SELECT EXISTS(SELECT 1 FROM push_quality_native_control_execution_recoveries e
 JOIN push_quality_golden_native_controls c ON c.id=e.previous_control_id AND c.state='FAILED'
 JOIN push_quality_dataset_test_runs t ON t.id=e.previous_test_run_id AND t.id=c.test_run_id AND t.status='FAILED'
 JOIN push_evaluation_runs o ON o.id=e.previous_audit_run_id AND o.id=t.operational_run_id AND o.status='FAILED'
 JOIN push_evaluator_quality_dataset_revision_evidence v ON v.id=e.dataset_revision_id AND v.id=c.revision_id
 WHERE e.previous_control_id=previous_id AND v.content_sha256=e.revision_content_hash AND v.item_count=e.row_count
  AND v.contamination_status='CLEAN' AND encode(digest(t.run_plan::text,'sha256'),'hex')=e.run_plan_hash
  AND e.row_count=(SELECT count(*) FROM push_evaluation_rows r WHERE r.run_id=o.id)
  AND e.source_rows_hash=(SELECT encode(digest(jsonb_agg(jsonb_build_array(r.id,r.origin_row_id,r.content_hash,r.user_id_hmac)
    ORDER BY r.row_number)::text,'sha256'),'hex') FROM push_evaluation_rows r WHERE r.run_id=o.id)
  AND NOT EXISTS(SELECT 1 FROM push_row_evaluations x WHERE x.source_run_id=o.id)
  AND NOT EXISTS(SELECT 1 FROM push_semantic_batches x WHERE x.run_id=o.id)
  AND NOT EXISTS(SELECT 1 FROM push_semantic_stage_attempts x WHERE x.run_id=o.id)
  AND NOT EXISTS(SELECT 1 FROM push_semantic_budget_reservations x WHERE x.run_id=o.id));
$$;
CREATE FUNCTION native_control_recovery_available_v849(previous_id UUID) RETURNS BOOLEAN LANGUAGE sql STABLE AS $$
 SELECT native_control_recovery_proven_v846(previous_id) OR native_control_execution_recovery_valid_v849(previous_id);
$$;

ALTER TABLE push_quality_golden_native_controls
 DROP CONSTRAINT push_quality_golden_native_controls_revision_id_key,
 DROP CONSTRAINT native_control_recovery_shape_v846,
 ADD COLUMN execution_recovery_id UUID UNIQUE REFERENCES push_quality_native_control_execution_recoveries(previous_control_id) ON DELETE RESTRICT,
 ADD CONSTRAINT native_control_recovery_shape_v849 CHECK(
  (previous_control_id IS NULL AND recovery_operation_id IS NULL AND recovery_response_hash IS NULL
   AND recovery_reason IS NULL AND attempt_number=1 AND execution_recovery_id IS NULL)
  OR (previous_control_id IS NOT NULL AND attempt_number>1 AND (
   (recovery_reason='PROVIDER_SCHEMA_REJECTED' AND recovery_operation_id IS NOT NULL AND recovery_response_hash IS NOT NULL
    AND recovery_response_hash ~ '^[0-9a-f]{64}$' AND execution_recovery_id IS NULL)
   OR (recovery_reason='PRE_EXECUTION_ROW_PROJECTION_FAILED' AND execution_recovery_id=previous_control_id
    AND execution_recovery_id IS NOT NULL AND recovery_operation_id IS NULL AND recovery_response_hash IS NULL))));

-- Preserve all existing identity/settings/authority/budget guards; broaden only the proven failure kind.
DO $update_guards$
DECLARE definition TEXT; old_clause TEXT; new_clause TEXT;
BEGIN
 SELECT pg_get_functiondef('public.guard_native_control_recovery_v846()'::regprocedure) INTO definition;
 old_clause:='OR NOT native_control_recovery_proven_v846(previous.id)
        OR NOT EXISTS(SELECT 1 FROM push_quality_golden_native_control_packets p JOIN push_quality_golden_inference_responses s ON s.operation_id=p.operation_id
            WHERE p.control_id=previous.id AND NOT p.applied AND p.operation_id=NEW.recovery_operation_id AND s.body_sha256=NEW.recovery_response_hash)';
 new_clause:='OR NOT ((NEW.recovery_reason=''PROVIDER_SCHEMA_REJECTED'' AND native_control_recovery_proven_v846(previous.id)
        AND EXISTS(SELECT 1 FROM push_quality_golden_native_control_packets p JOIN push_quality_golden_inference_responses s ON s.operation_id=p.operation_id
            WHERE p.control_id=previous.id AND NOT p.applied AND p.operation_id=NEW.recovery_operation_id AND s.body_sha256=NEW.recovery_response_hash))
        OR (NEW.recovery_reason=''PRE_EXECUTION_ROW_PROJECTION_FAILED'' AND NEW.execution_recovery_id=previous.id
            AND native_control_execution_recovery_valid_v849(previous.id)))';
 IF position(old_clause IN definition)=0 THEN RAISE EXCEPTION 'GOLDEN_CONTROL_RECOVERY_GUARD_SOURCE_MISMATCH'; END IF;
 definition:=replace(definition,old_clause,new_clause);
 definition:=replace(definition,'NEW.recovery_reason,NEW.attempt_number)','NEW.recovery_reason,NEW.attempt_number,NEW.execution_recovery_id)');
 definition:=replace(definition,'OLD.recovery_reason,OLD.attempt_number)','OLD.recovery_reason,OLD.attempt_number,OLD.execution_recovery_id)');
 EXECUTE definition;

 SELECT pg_get_functiondef('public.guard_native_control_member_recovery_v846()'::regprocedure) INTO definition;
 old_clause:='ELSIF NOT EXISTS(SELECT 1 FROM push_quality_golden_native_control_members m';
 new_clause:='ELSIF parent.recovery_reason=''PRE_EXECUTION_ROW_PROJECTION_FAILED'' THEN
        IF NOT EXISTS(SELECT 1 FROM push_quality_golden_native_control_members m WHERE m.control_id=parent.previous_control_id AND m.ordinal=NEW.ordinal
            AND (m.expected_label,m.attempts,m.item_id,m.input_hash,m.rationale,m.failure_code,m.response_attempts)
                IS NOT DISTINCT FROM (NEW.expected_label,NEW.attempts,NEW.item_id,NEW.input_hash,NEW.rationale,NEW.failure_code,NEW.response_attempts)) THEN
            RAISE EXCEPTION ''GOLDEN_NATIVE_CONTROL_MEMBER_RECOVERY_DRIFT'' USING ERRCODE=''23514'';
        END IF;
    ELSIF NOT EXISTS(SELECT 1 FROM push_quality_golden_native_control_members m';
 IF position(old_clause IN definition)=0 THEN RAISE EXCEPTION 'GOLDEN_CONTROL_MEMBER_GUARD_SOURCE_MISMATCH'; END IF;
 EXECUTE replace(definition,old_clause,new_clause);

 SELECT pg_get_functiondef('public.guard_native_control_recovery_block_v846()'::regprocedure) INTO definition;
 old_clause:='NOT native_control_recovery_proven_v846(c.id)';
 IF position(old_clause IN definition)=0 THEN RAISE EXCEPTION 'GOLDEN_CONTROL_BLOCK_GUARD_SOURCE_MISMATCH'; END IF;
 EXECUTE replace(definition,old_clause,'NOT native_control_recovery_available_v849(c.id)');
END $update_guards$;

CREATE FUNCTION guard_native_control_execution_link_v849() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE proof push_quality_native_control_execution_recoveries%ROWTYPE;
BEGIN
 IF NEW.execution_recovery_id IS NULL THEN RETURN NEW; END IF;
 SELECT * INTO STRICT proof FROM push_quality_native_control_execution_recoveries WHERE previous_control_id=NEW.execution_recovery_id;
 IF (NEW.revision_id IS NOT NULL AND NEW.revision_id<>proof.dataset_revision_id)
  OR (NEW.test_run_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM push_quality_dataset_test_runs t WHERE t.id=NEW.test_run_id
    AND t.parent_run_id=proof.previous_test_run_id AND t.dataset_revision_id=proof.dataset_revision_id
    AND t.run_plan->'nativeControlRecovery'->>'controlId'=NEW.id::text
    AND t.run_plan->'nativeControlRecovery'->>'proofHash'=proof.proof_hash)) THEN
  RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_EXECUTION_LINK_DRIFT' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER trg_native_control_execution_link_v849 BEFORE INSERT OR UPDATE ON push_quality_golden_native_controls
 FOR EACH ROW EXECUTE FUNCTION guard_native_control_execution_link_v849();

CREATE UNIQUE INDEX uq_native_control_recovered_test_run_v849 ON push_quality_dataset_test_runs
 ((run_plan->'nativeControlRecovery'->>'controlId')) WHERE run_plan ? 'nativeControlRecovery';
CREATE FUNCTION guard_native_control_recovered_test_run_v849() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE previous push_quality_dataset_test_runs%ROWTYPE; recovery_control_id UUID; expected_proof_hash TEXT; observed JSONB; original JSONB;
BEGIN
 IF NOT NEW.run_plan ? 'nativeControlRecovery' THEN RETURN NEW; END IF;
 recovery_control_id:=(NEW.run_plan->'nativeControlRecovery'->>'controlId')::uuid;
 expected_proof_hash:=NEW.run_plan->'nativeControlRecovery'->>'proofHash';
 SELECT t.* INTO previous FROM push_quality_golden_native_controls c
 JOIN push_quality_native_control_execution_recoveries e ON e.previous_control_id=c.execution_recovery_id
 JOIN push_quality_dataset_test_runs t ON t.id=e.previous_test_run_id
 JOIN push_quality_golden_pipeline_runs p ON p.id=c.run_id AND p.project_id=NEW.project_id AND p.status='RUNNING' AND p.lease_until>clock_timestamp()
 JOIN push_quality_golden_native_admissions a ON a.run_id=p.id AND a.initiated_by_user_id::text=NEW.created_by
 WHERE c.id=recovery_control_id AND c.state IN ('ISOLATING','RUNNING') AND (c.test_run_id IS NULL OR c.test_run_id=NEW.id) AND e.proof_hash=expected_proof_hash
  AND c.revision_id=e.dataset_revision_id AND native_control_execution_recovery_valid_v849(e.previous_control_id);
 IF previous.id IS NULL OR NEW.parent_run_id IS DISTINCT FROM previous.id OR NEW.attempt<>previous.attempt+1
  OR (NEW.project_id,NEW.dataset_id,NEW.dataset_revision_id,NEW.profile_publication_id,NEW.profile_id,NEW.profile_version,
      NEW.execution_plan_digest,NEW.suite_id,NEW.item_count)
   IS DISTINCT FROM (previous.project_id,previous.dataset_id,previous.dataset_revision_id,previous.profile_publication_id,
      previous.profile_id,previous.profile_version,previous.execution_plan_digest,previous.suite_id,previous.item_count)
  OR NEW.run_plan-ARRAY['admissionDependencies','nativeControlRecovery'] IS DISTINCT FROM previous.run_plan-'admissionDependencies'
  OR NEW.run_plan->'nativeControlRecovery' IS DISTINCT FROM jsonb_build_object('controlId',recovery_control_id,'proofHash',expected_proof_hash) THEN
  RAISE EXCEPTION 'GOLDEN_CONTROL_RECOVERY_FROZEN_PLAN_DRIFT' USING ERRCODE='23514';
 END IF;
 observed:=NEW.run_plan->'admissionDependencies'; original:=previous.run_plan->'admissionDependencies';
 IF observed-ARRAY['capability','inference','fingerprint'] IS DISTINCT FROM original-ARRAY['capability','inference','fingerprint']
  OR (observed->'inference')-ARRAY['manifestVersion','manifestDigest','runtimeObservation']
      IS DISTINCT FROM (original->'inference')-ARRAY['manifestVersion','manifestDigest','runtimeObservation']
  OR observed->'inference'->>'manifestVersion' IS DISTINCT FROM 'push-semantic-resolved-inference-v2'
  OR jsonb_typeof(observed->'inference'->'runtimeObservation') IS DISTINCT FROM 'object'
  OR observed->'inference'->'runtimeObservation'->>'modelName' IS DISTINCT FROM original->'inference'->>'modelName'
  OR coalesce((observed->'inference'->'runtimeObservation'->>'nativeContextTokens')::integer,0)
      <(original->'inference'->'options'->>'numContextTokens')::integer
  OR NOT coalesce((observed->'inference'->'runtimeObservation'->'capabilities') @> '["completion"]'::jsonb,false)
  OR observed->'inference'->'runtimeObservation'->>'observationVersion' IS DISTINCT FROM 'ollama-runtime-observation-v1'
  OR coalesce(observed->'inference'->'runtimeObservation'->>'fingerprint','') !~ '^[0-9a-f]{64}$'
  OR observed->'capability'->>'runtimeFingerprint' IS DISTINCT FROM observed->'inference'->'runtimeObservation'->>'fingerprint'
  OR observed->'capability'->>'profileVersion' IS DISTINCT FROM observed->'inference'->'runtimeObservation'->>'observationVersion'
  OR coalesce(observed->>'fingerprint','') !~ '^[0-9a-f]{64}$'
  OR coalesce(observed->'inference'->>'manifestDigest','') !~ '^[0-9a-f]{64}$' THEN
  RAISE EXCEPTION 'GOLDEN_CONTROL_RECOVERY_FROZEN_MODEL_DRIFT' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER trg_native_control_recovered_test_run_v849 BEFORE INSERT ON push_quality_dataset_test_runs
 FOR EACH ROW EXECUTE FUNCTION guard_native_control_recovered_test_run_v849();

REVOKE ALL ON push_quality_native_control_execution_recovery_candidates,push_quality_native_control_execution_recoveries FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_native_control_execution_recovery_v849(),native_control_execution_recovery_valid_v849(UUID),
 native_control_recovery_available_v849(UUID),guard_native_control_execution_link_v849(),guard_native_control_recovered_test_run_v849() FROM PUBLIC;
DO $$ BEGIN IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
 GRANT SELECT ON push_quality_native_control_execution_recovery_candidates TO qa_runtime;
 GRANT SELECT,INSERT ON push_quality_native_control_execution_recoveries TO qa_runtime;
 GRANT EXECUTE ON FUNCTION native_control_execution_recovery_valid_v849(UUID),native_control_recovery_available_v849(UUID) TO qa_runtime;
END IF; END $$;
