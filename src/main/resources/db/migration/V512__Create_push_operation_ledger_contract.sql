-- Normalized, privacy-safe operation identity for Push Quality commands.
--
-- Existing command tables remain the atomic source of truth. This migration
-- adds a common generation/fingerprint vocabulary and exposes one read-only
-- projection without copying payloads, raw idempotency keys or private text.

ALTER TABLE push_evaluation_run_commands
    ADD COLUMN operation_generation BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN request_fingerprint VARCHAR(64);

-- The legacy rows are protected by an append-only trigger. Hold the table lock
-- acquired by ALTER TABLE, suspend only that trigger for the deterministic
-- migration backfill, and restore it before exposing the new NOT NULL column.
-- Concurrent writers remain blocked until this transaction commits.
ALTER TABLE push_evaluation_run_commands
    DISABLE TRIGGER trg_push_evaluation_run_commands_append_only;

UPDATE push_evaluation_run_commands
   SET request_fingerprint = encode(
       sha256(
           convert_to(
               jsonb_build_array(
                   'push-run-command-legacy-v1',
                   command_type,
                   project_id,
                   run_id,
                   reason_code
               )::TEXT,
               'UTF8'
           )
       ),
       'hex'
    );

ALTER TABLE push_evaluation_run_commands
    ENABLE TRIGGER trg_push_evaluation_run_commands_append_only;

ALTER TABLE push_evaluation_run_commands
    ALTER COLUMN request_fingerprint SET NOT NULL,
    ADD CONSTRAINT chk_push_run_command_operation_identity_ref11
        CHECK (
            operation_generation BETWEEN 0 AND 999999999
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        );

ALTER TABLE push_row_evaluation_commands
    ADD COLUMN operation_generation BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_push_row_command_generation_ref11
        CHECK (operation_generation BETWEEN 0 AND 999999999);

ALTER TABLE push_corrected_run_inputs
    ADD COLUMN operation_generation BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_push_corrected_run_generation_ref11
        CHECK (operation_generation BETWEEN 0 AND 999999999);

ALTER TABLE push_evaluation_exports
    ADD COLUMN operation_generation BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_push_export_generation_ref11
        CHECK (operation_generation BETWEEN 0 AND 999999999);

ALTER TABLE push_personalization_decisions
    ADD COLUMN operation_generation BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN request_fingerprint VARCHAR(64);

ALTER TABLE push_personalization_decisions
    DISABLE TRIGGER trg_push_personalization_decisions_immutable;

UPDATE push_personalization_decisions
   SET request_fingerprint = encode(
       sha256(
           convert_to(
               jsonb_build_array(
                   'push-personalization-decision-legacy-v1',
                   project_id,
                   context_snapshot_id,
                   experiment_id
               )::TEXT,
               'UTF8'
           )
       ),
       'hex'
    );

ALTER TABLE push_personalization_decisions
    ENABLE TRIGGER trg_push_personalization_decisions_immutable;

ALTER TABLE push_personalization_decisions
    ALTER COLUMN request_fingerprint SET NOT NULL,
    ADD CONSTRAINT chk_push_personalization_decision_operation_ref11
        CHECK (
            operation_generation BETWEEN 0 AND 999999999
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        );

ALTER TABLE push_personalization_send_events
    ADD COLUMN operation_generation BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN request_fingerprint VARCHAR(64);

ALTER TABLE push_personalization_send_events
    DISABLE TRIGGER trg_push_personalization_send_events_immutable;

UPDATE push_personalization_send_events
   SET request_fingerprint = encode(
       sha256(
           convert_to(
               jsonb_build_array(
                   'push-personalization-send-legacy-v1',
                   project_id,
                   decision_id,
                   event_type,
                   provider_reference_hash,
                   occurred_at
               )::TEXT,
               'UTF8'
           )
       ),
       'hex'
    );

ALTER TABLE push_personalization_send_events
    ENABLE TRIGGER trg_push_personalization_send_events_immutable;

ALTER TABLE push_personalization_send_events
    ALTER COLUMN request_fingerprint SET NOT NULL,
    ADD CONSTRAINT chk_push_personalization_send_operation_ref11
        CHECK (
            operation_generation BETWEEN 0 AND 999999999
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        );

ALTER TABLE push_personalization_outcomes
    ADD COLUMN operation_generation BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN request_fingerprint VARCHAR(64);

ALTER TABLE push_personalization_outcomes
    DISABLE TRIGGER trg_push_personalization_outcomes_immutable;

UPDATE push_personalization_outcomes
   SET request_fingerprint = encode(
       sha256(
           convert_to(
               jsonb_build_array(
                   'push-personalization-outcome-legacy-v1',
                   project_id,
                   decision_id,
                   send_event_id,
                   outcome_type,
                   outcome_value,
                   occurred_at
               )::TEXT,
               'UTF8'
           )
       ),
       'hex'
    );

ALTER TABLE push_personalization_outcomes
    ENABLE TRIGGER trg_push_personalization_outcomes_immutable;

ALTER TABLE push_personalization_outcomes
    ALTER COLUMN request_fingerprint SET NOT NULL,
    ADD CONSTRAINT chk_push_personalization_outcome_operation_ref11
        CHECK (
            operation_generation BETWEEN 0 AND 999999999
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        );

-- Keep the expand phase compatible with an older application binary during a
-- rolling deploy. Old writers omit the new fingerprint; their already-safe
-- idempotency hash is the conservative legacy request identity.
CREATE FUNCTION default_push_operation_request_fingerprint_ref11()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $push_operation_fingerprint$
BEGIN
    IF NEW.request_fingerprint IS NULL THEN
        NEW.request_fingerprint := NEW.idempotency_key_hash;
    END IF;
    RETURN NEW;
END
$push_operation_fingerprint$;

CREATE TRIGGER trg_push_run_command_fingerprint_ref11
    BEFORE INSERT ON push_evaluation_run_commands
    FOR EACH ROW
    EXECUTE FUNCTION default_push_operation_request_fingerprint_ref11();

CREATE TRIGGER trg_push_personalization_decision_fingerprint_ref11
    BEFORE INSERT ON push_personalization_decisions
    FOR EACH ROW
    EXECUTE FUNCTION default_push_operation_request_fingerprint_ref11();

CREATE TRIGGER trg_push_personalization_send_fingerprint_ref11
    BEFORE INSERT ON push_personalization_send_events
    FOR EACH ROW
    EXECUTE FUNCTION default_push_operation_request_fingerprint_ref11();

CREATE TRIGGER trg_push_personalization_outcome_fingerprint_ref11
    BEFORE INSERT ON push_personalization_outcomes
    FOR EACH ROW
    EXECUTE FUNCTION default_push_operation_request_fingerprint_ref11();

CREATE FUNCTION guard_push_export_operation_identity_ref11()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $push_export_operation_identity$
BEGIN
    IF NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.run_id IS DISTINCT FROM OLD.run_id
        OR NEW.requested_by IS DISTINCT FROM OLD.requested_by
        OR NEW.export_type IS DISTINCT FROM OLD.export_type
        OR NEW.selection_fingerprint IS DISTINCT FROM OLD.selection_fingerprint
        OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
        OR NEW.operation_generation IS DISTINCT FROM OLD.operation_generation
    THEN
        RAISE EXCEPTION 'push export operation identity is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$push_export_operation_identity$;

CREATE TRIGGER trg_push_export_operation_identity_ref11
    BEFORE UPDATE ON push_evaluation_exports
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_export_operation_identity_ref11();

CREATE VIEW push_quality_operation_ledger_v1 AS
SELECT 'RUN_' || command.command_type AS operation_kind,
       command.project_id,
       'RUN'::TEXT AS scope_type,
       command.run_id AS scope_primary_id,
       NULL::UUID AS scope_secondary_id,
       NULL::UUID AS scope_tertiary_id,
       command.operation_generation,
       command.idempotency_key_hash,
       command.request_fingerprint,
       command.run_id AS result_id,
       command.occurred_at AS recorded_at
  FROM push_evaluation_run_commands command
UNION ALL
SELECT CASE command.command_type
           WHEN 'CREATE' THEN 'ROW_EVALUATION_CREATE'
           WHEN 'TECHNICAL_RETRY' THEN 'ROW_TECHNICAL_RETRY'
       END,
       command.project_id,
       'ROW',
       command.source_run_id,
       command.source_row_id,
       command.row_evaluation_id,
       command.operation_generation,
       command.idempotency_key_hash,
       command.request_fingerprint,
       command.row_evaluation_id,
       command.occurred_at
  FROM push_row_evaluation_commands command
UNION ALL
SELECT 'CORRECTED_RUN_CREATE',
       input.project_id,
       'CORRECTED_RUN',
       input.parent_run_id,
       input.source_row_id,
       input.selected_row_evaluation_id,
       input.operation_generation,
       child.idempotency_key_hash,
       input.request_fingerprint,
       input.child_run_id,
       input.created_at
  FROM push_corrected_run_inputs input
  JOIN push_evaluation_runs child
    ON child.id = input.child_run_id
   AND child.project_id = input.project_id
UNION ALL
SELECT 'CORRECTED_EXPORT_CREATE',
       export.project_id,
       'EXPORT',
       export.run_id,
       NULL::UUID,
       NULL::UUID,
       export.operation_generation,
       export.idempotency_key_hash,
       export.selection_fingerprint,
       export.id,
       export.created_at
  FROM push_evaluation_exports export
UNION ALL
SELECT 'PERSONALIZATION_DECISION',
       decision.project_id,
       'PERSONALIZATION_DECISION',
       decision.context_snapshot_id,
       decision.experiment_id,
       NULL::UUID,
       decision.operation_generation,
       decision.idempotency_key_hash,
       decision.request_fingerprint,
       decision.id,
       decision.decided_at
  FROM push_personalization_decisions decision
UNION ALL
SELECT 'PERSONALIZATION_SEND',
       send.project_id,
       'PERSONALIZATION_SEND',
       send.decision_id,
       NULL::UUID,
       NULL::UUID,
       send.operation_generation,
       send.idempotency_key_hash,
       send.request_fingerprint,
       send.id,
       send.recorded_at
  FROM push_personalization_send_events send
UNION ALL
SELECT 'PERSONALIZATION_OUTCOME',
       outcome.project_id,
       'PERSONALIZATION_OUTCOME',
       outcome.decision_id,
       outcome.send_event_id,
       NULL::UUID,
       outcome.operation_generation,
       outcome.idempotency_key_hash,
       outcome.request_fingerprint,
       outcome.id,
       outcome.recorded_at
  FROM push_personalization_outcomes outcome;

REVOKE ALL ON TABLE push_quality_operation_ledger_v1 FROM PUBLIC;

DO $push_operation_ledger_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON TABLE push_quality_operation_ledger_v1 FROM qa_runtime;
        GRANT SELECT ON TABLE push_quality_operation_ledger_v1 TO qa_runtime;
    END IF;
END
$push_operation_ledger_acl$;

COMMENT ON VIEW push_quality_operation_ledger_v1 IS
    'Privacy-safe authoritative projection of typed Push Quality operation identities and result coordinates.';
COMMENT ON COLUMN push_quality_operation_ledger_v1.operation_generation IS
    'Zero denotes a backward-compatible legacy key; positive generations originate from versioned operation journal keys.';
