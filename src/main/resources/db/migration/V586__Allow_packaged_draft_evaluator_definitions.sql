-- Shipped evaluator catalog entries may deliberately remain non-selectable
-- until their source or reference contract is complete. They are still
-- packaged definitions, so PACKAGED + DRAFT is a valid persisted state.
--
-- V546 prohibited that combination before lifecycle was generalized. The
-- seed catalog now owns the lifecycle decision, while the remaining shape
-- and archive invariants stay enforced by this constraint.

ALTER TABLE push_evaluator_definitions
    DROP CONSTRAINT chk_push_evaluator_definition_lifecycle,
    ADD CONSTRAINT chk_push_evaluator_definition_lifecycle
        CHECK (
            lifecycle_state IN ('DRAFT', 'ACTIVE', 'ARCHIVED')
            AND (restore_state IS NULL
                OR restore_state = ANY (
                    ARRAY['DRAFT'::VARCHAR, 'ACTIVE'::VARCHAR]
                ))
            AND (
                (lifecycle_state = 'ARCHIVED'
                    AND restore_state IS NOT NULL
                    AND archived_by IS NOT NULL
                    AND archived_at IS NOT NULL
                    AND archive_reason IS NOT NULL
                    AND btrim(archive_reason) <> '')
                OR
                (lifecycle_state <> 'ARCHIVED'
                    AND restore_state IS NULL
                    AND archived_by IS NULL
                    AND archived_at IS NULL
                    AND archive_reason IS NULL)
            )
        );
