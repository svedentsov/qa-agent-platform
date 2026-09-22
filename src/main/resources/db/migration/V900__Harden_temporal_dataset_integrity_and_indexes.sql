-- P1 relational integrity for the temporal dataset foundation.

CREATE EXTENSION IF NOT EXISTS btree_gist;

ALTER TABLE push_quality_dataset_versions
    ADD CONSTRAINT uq_push_quality_dataset_version_revision_v900
        UNIQUE (dataset_id, revision),
    ADD CONSTRAINT uq_push_quality_dataset_version_scope_v900
        UNIQUE (id, project_id, dataset_id),
    ADD CONSTRAINT ex_push_quality_dataset_version_interval_v900
        EXCLUDE USING gist (
            project_id WITH =,
            dataset_id WITH =,
            int8range(valid_from_revision, valid_to_revision, '[)') WITH &&
        );

ALTER TABLE push_quality_dataset_item_versions
    ADD CONSTRAINT uq_push_quality_dataset_item_version_start_v900
        UNIQUE (item_id, valid_from_revision),
    ADD CONSTRAINT uq_push_quality_dataset_item_version_scope_v900
        UNIQUE (id, project_id, dataset_id, item_id),
    ADD CONSTRAINT ex_push_quality_dataset_item_version_interval_v900
        EXCLUDE USING gist (
            project_id WITH =,
            dataset_id WITH =,
            item_id WITH =,
            int8range(valid_from_revision, valid_to_revision, '[)') WITH &&
        );

ALTER TABLE push_quality_dataset_ready_manifests
    ADD CONSTRAINT uq_push_quality_dataset_ready_manifest_scope_v900
        UNIQUE (id, project_id, dataset_id);

ALTER TABLE push_quality_dataset_import_jobs
    ADD CONSTRAINT uq_push_quality_dataset_import_job_scope_v900
        UNIQUE (id, project_id, dataset_id);

ALTER TABLE push_quality_dataset_export_jobs
    ADD CONSTRAINT uq_push_quality_dataset_export_job_scope_v900
        UNIQUE (id, project_id, dataset_id);

ALTER TABLE push_quality_dataset_ready_manifest_items
    ADD COLUMN project_id UUID,
    ADD COLUMN dataset_id UUID;

UPDATE push_quality_dataset_ready_manifest_items item
   SET project_id = manifest.project_id,
       dataset_id = manifest.dataset_id
  FROM push_quality_dataset_ready_manifests manifest
 WHERE manifest.id = item.manifest_id
   AND (
       item.project_id IS NULL
       OR item.dataset_id IS NULL
   );

ALTER TABLE push_quality_dataset_ready_manifest_items
    ALTER COLUMN project_id SET NOT NULL,
    ALTER COLUMN dataset_id SET NOT NULL;

ALTER TABLE push_quality_datasets
    ADD CONSTRAINT fk_push_quality_dataset_held_out_target_version_v900
        FOREIGN KEY (anchor_evaluator_version_id, target_evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT;

ALTER TABLE push_quality_dataset_versions
    ADD CONSTRAINT fk_push_quality_dataset_version_project_dataset_v900
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE RESTRICT;

ALTER TABLE push_quality_dataset_item_versions
    ADD CONSTRAINT fk_push_quality_dataset_item_version_project_dataset_v900
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_dataset_item_version_item_scope_v900
        FOREIGN KEY (item_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_items(id, project_id, dataset_id)
        ON DELETE RESTRICT;

ALTER TABLE push_quality_dataset_ready_manifests
    ADD CONSTRAINT fk_push_quality_dataset_ready_manifest_project_dataset_v900
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_dataset_ready_manifest_version_scope_v900
        FOREIGN KEY (dataset_version_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_versions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_dataset_ready_manifest_target_version_v900
        FOREIGN KEY (anchor_evaluator_version_id, target_evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT;

ALTER TABLE push_quality_dataset_ready_manifest_items
    ADD CONSTRAINT fk_push_quality_dataset_ready_manifest_item_manifest_scope_v900
        FOREIGN KEY (manifest_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_ready_manifests(
            id, project_id, dataset_id
        )
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_dataset_ready_manifest_item_item_scope_v900
        FOREIGN KEY (item_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_items(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_dataset_ready_manifest_item_version_scope_v900
        FOREIGN KEY (item_version_id, project_id, dataset_id, item_id)
        REFERENCES push_quality_dataset_item_versions(
            id, project_id, dataset_id, item_id
        )
        ON DELETE RESTRICT;

ALTER TABLE push_quality_golden_input_fingerprints
    ADD CONSTRAINT fk_push_quality_golden_input_fingerprint_project_dataset_v900
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_golden_input_fingerprint_item_scope_v900
        FOREIGN KEY (item_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_items(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_golden_input_fingerprint_target_version_v900
        FOREIGN KEY (anchor_evaluator_version_id, target_evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT;

ALTER TABLE push_quality_dataset_import_jobs
    ADD CONSTRAINT fk_push_quality_dataset_import_job_project_dataset_v900
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE RESTRICT;

ALTER TABLE push_quality_dataset_import_staging_sources
    ADD CONSTRAINT fk_push_quality_dataset_import_source_job_scope_v900
        FOREIGN KEY (import_job_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_import_jobs(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_dataset_import_source_project_dataset_v900
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE RESTRICT;

ALTER TABLE push_quality_dataset_import_rows
    ADD CONSTRAINT fk_push_quality_dataset_import_row_job_scope_v900
        FOREIGN KEY (import_job_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_import_jobs(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_dataset_import_row_project_dataset_v900
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE RESTRICT;

ALTER TABLE push_quality_dataset_export_jobs
    ADD CONSTRAINT fk_push_quality_dataset_export_job_project_dataset_v900
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE RESTRICT;

ALTER TABLE push_quality_dataset_export_artifacts
    ADD CONSTRAINT fk_push_quality_dataset_export_artifact_job_scope_v900
        FOREIGN KEY (export_job_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_export_jobs(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_dataset_export_artifact_project_dataset_v900
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE RESTRICT;

CREATE UNIQUE INDEX uq_push_quality_dataset_key_normalized_v900
    ON push_quality_datasets(project_id, lower(dataset_key))
    WHERE dataset_key IS NOT NULL;
CREATE UNIQUE INDEX uq_push_quality_dataset_item_key_normalized_v900
    ON push_quality_dataset_items(dataset_id, lower(item_key))
    WHERE item_key IS NOT NULL;
CREATE UNIQUE INDEX uq_push_quality_dataset_held_out_target_v900
    ON push_quality_datasets(
        project_id, target_evaluator_code, anchor_evaluator_version_id
    )
    WHERE purpose = 'HELD_OUT';
CREATE UNIQUE INDEX uq_push_quality_golden_input_fingerprint_v900
    ON push_quality_golden_input_fingerprints(
        project_id, fingerprint_kind, fingerprint
    );

CREATE UNIQUE INDEX uq_push_quality_dataset_version_open_v900
    ON push_quality_dataset_versions(project_id, dataset_id)
    WHERE valid_to_revision IS NULL;
CREATE UNIQUE INDEX uq_push_quality_dataset_item_version_open_v900
    ON push_quality_dataset_item_versions(project_id, dataset_id, item_id)
    WHERE valid_to_revision IS NULL;
CREATE INDEX ix_push_quality_dataset_version_history_v900
    ON push_quality_dataset_versions(
        project_id, dataset_id, revision DESC
    );
CREATE INDEX ix_push_quality_dataset_item_version_history_v900
    ON push_quality_dataset_item_versions(
        project_id, dataset_id, item_id, valid_from_revision DESC
    );
CREATE INDEX ix_push_quality_dataset_ready_manifest_item_scope_v900
    ON push_quality_dataset_ready_manifest_items(
        project_id, dataset_id, item_id, manifest_id
    );
CREATE INDEX ix_push_quality_dataset_import_job_claim_v900
    ON push_quality_dataset_import_jobs(
        status, lease_expires_at, created_at, id
    )
    WHERE status IN (
        'PENDING', 'STAGING', 'VALIDATING', 'READY_TO_COMMIT', 'COMMITTING'
    );
CREATE INDEX ix_push_quality_dataset_import_row_claim_v900
    ON push_quality_dataset_import_rows(
        import_job_id, validation_status, source_row_number
    );
CREATE INDEX ix_push_quality_dataset_export_job_claim_v900
    ON push_quality_dataset_export_jobs(
        status, lease_expires_at, created_at, id
    )
    WHERE status IN ('PENDING', 'RUNNING');

COMMENT ON CONSTRAINT ex_push_quality_dataset_version_interval_v900
    ON push_quality_dataset_versions IS
    'Half-open revision intervals for one dataset never overlap.';
COMMENT ON CONSTRAINT ex_push_quality_dataset_item_version_interval_v900
    ON push_quality_dataset_item_versions IS
    'Half-open revision intervals for one item never overlap.';
