package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushProfileBuilderMigrationContractTest {

    private static final Path FOUNDATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V514__Create_push_evaluation_profile_builder_foundation.sql"
    );
    private static final Path PERMISSIONS = Path.of(
            "src/main/resources/db/migration/"
                    + "V515__Seed_push_profile_builder_permissions.sql"
    );
    private static final Path PROMPTS = Path.of(
            "src/main/resources/db/migration/"
                    + "V516__Create_push_profile_prompt_versions.sql"
    );
    private static final Path PUBLICATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V517__Create_push_profile_publication_lifecycle.sql"
    );
    private static final Path CALIBRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V518__Create_push_profile_calibration_jobs.sql"
    );
    private static final Path PREVIEW = Path.of(
            "src/main/resources/db/migration/"
                    + "V519__Create_push_profile_preview_lifecycle.sql"
    );
    private static final Path RUNTIME_TABLE_PRIVILEGES = Path.of(
            "src/main/resources/db/migration/"
                    + "V521__Reconcile_push_profile_builder_runtime_table_privileges.sql"
    );
    private static final Path FRESH_ACCEPTANCE_CORPUS = Path.of(
            "src/main/resources/db/migration/"
                    + "V522__Seed_fresh_push_semantic_acceptance_corpus_v5.sql"
    );

    @Test
    void addsFamiliesDraftsDefaultsAndAppendOnlyEventsWithoutMutatingV467()
            throws IOException {
        String migration = Files.readString(FOUNDATION);

        assertThat(migration)
                .contains("CREATE TABLE push_evaluation_profile_families")
                .contains("CREATE TABLE push_evaluation_profile_version_bindings")
                .contains("CREATE TABLE push_evaluation_profile_drafts")
                .contains("CREATE TABLE push_evaluation_profile_defaults")
                .contains("CREATE TABLE push_evaluation_profile_events")
                .contains("revision BIGINT NOT NULL DEFAULT 1")
                .contains("idempotency_key_hash VARCHAR(64) NOT NULL")
                .contains("trg_push_profile_drafts_guarded")
                .contains("NEW.revision <> OLD.revision + 1")
                .contains("trg_push_profile_bindings_guarded")
                .contains("trg_push_profile_events_append_only")
                .contains("reject_pushquality_append_only_mutation()")
                .contains("FROM PUBLIC")
                .contains("qa_runtime");
    }

    @Test
    void storesTypedFormAndDigestsButNeverRawPrompts() throws IOException {
        String migration = Files.readString(FOUNDATION);

        assertThat(migration)
                .contains("form_schema_version")
                .contains("form_json JSONB NOT NULL")
                .contains("config_fingerprint")
                .contains("old_prompt_digest")
                .contains("new_prompt_digest");
        assertThat(Pattern.compile(
                "(?im)^\\s*(raw_prompt|prompt_text|system_prompt|reasoning)\\s+"
        ).matcher(migration).find()).isFalse();
    }

    @Test
    void registersFiveCapabilityBoundariesAndTheirDependencies()
            throws IOException {
        String migration = Files.readString(PERMISSIONS);

        assertThat(migration)
                .contains("PUSH_QUALITY_PROFILE_READ")
                .contains("PUSH_QUALITY_PROFILE_EDIT")
                .contains("PUSH_QUALITY_PROMPT_EDIT")
                .contains("PUSH_QUALITY_PROMPT_CALIBRATE")
                .contains("PUSH_QUALITY_PROFILE_PUBLISH")
                .contains("('PUSH_QUALITY_PROFILE_READ', 'PLATFORM_USE')")
                .contains("('PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_PROFILE_READ')")
                .contains("('PUSH_QUALITY_PROMPT_EDIT', 'PUSH_QUALITY_PROFILE_EDIT')")
                .contains("('PUSH_QUALITY_PROMPT_CALIBRATE', 'PUSH_QUALITY_PROMPT_EDIT')")
                .contains("('PUSH_QUALITY_PROFILE_PUBLISH', 'PUSH_QUALITY_PROFILE_EDIT')");
    }

    @Test
    void bindsFivePromptDigestsToImmutablePublishedVersionsAndCommands()
            throws IOException {
        String prompts = Files.readString(PROMPTS);
        String publication = Files.readString(PUBLICATION);

        assertThat(prompts)
                .contains("CREATE TABLE push_semantic_task_profile_versions")
                .contains("trg_push_task_profile_versions_append_only");
        assertThat(publication)
                .contains("CREATE TABLE push_evaluation_profile_version_task_bindings")
                .contains("prompt_digest VARCHAR(64) NOT NULL")
                .contains("built_in_prompt_version VARCHAR(80)")
                .contains("quality_state_at_publication")
                .contains("CREATE TABLE push_evaluation_profile_commands")
                .contains("uq_push_profile_commands_idempotency")
                .contains("uq_push_profile_drafts_active_family")
                .contains("trg_push_profile_version_tasks_append_only")
                .contains("trg_push_profile_commands_append_only");
        assertThat(Pattern.compile(
                "(?im)^\\s*(raw_prompt|prompt_text|system_prompt|reasoning)\\s+"
        ).matcher(publication).find()).isFalse();
    }

    @Test
    void addsDurableOneShotCalibrationWithoutRawCorpusRows()
            throws IOException {
        String migration = Files.readString(CALIBRATION);

        assertThat(migration)
                .contains("CREATE TABLE push_semantic_acceptance_corpora")
                .contains("CREATE TABLE push_semantic_calibration_jobs")
                .contains("pool_status IN ('AVAILABLE', 'RESERVED', 'EXPOSED')")
                .contains("lease_token UUID")
                .contains("completed_count INTEGER NOT NULL DEFAULT 0")
                .contains("uq_push_calibration_job_idempotency")
                .contains("FROM PUBLIC")
                .contains("qa_runtime");
        assertThat(Pattern.compile(
                "(?im)^\\s*(raw_prompt|prompt_text|corpus_rows|reasoning)\\s+"
        ).matcher(migration).find()).isFalse();
    }

    @Test
    void seedsFreshFamilyDisjointV5PoolForEveryTaskWithoutRawRows()
            throws IOException {
        String migration = Files.readString(FRESH_ACCEPTANCE_CORPUS);

        assertThat(migration)
                .contains("push-semantic-ru-oracle-corpus-v5")
                .contains("c0a533e70850537b614c68745efb37c3"
                        + "2afe0e0c5eb16297bb0ace893053f78e")
                .contains("'CLAIM_EXTRACT'")
                .contains("'LANGUAGE_RELATION_EVALUATE'")
                .contains("'TONE_SAFETY_CLASSIFY'")
                .contains("'FINDING_VERIFY'")
                .contains("'REMEDIATION_PLAN'")
                .contains("'AVAILABLE'");
        assertThat(Pattern.compile(
                "(?im)^\\s*(title|description|raw_prompt|prompt_text|"
                        + "corpus_rows|reasoning)\\s+"
        ).matcher(migration).find()).isFalse();
    }

    @Test
    void boundsPrivatePreviewRetentionAndKeepsRawTextOutOfPostgres()
            throws IOException {
        String migration = Files.readString(PREVIEW);

        assertThat(migration)
                .contains("CREATE TABLE push_profile_preview_requests")
                .contains("preview_mode IN ('SYNTHETIC', 'PRIVATE')")
                .contains("expires_at <= requested_at + INTERVAL '24 hours'")
                .contains("input_deleted_at TIMESTAMPTZ")
                .contains("input_bytes BETWEEN 1 AND 4096")
                .contains("uq_push_profile_preview_idempotency")
                .contains("idx_push_profile_preview_rate_limit")
                .contains("idx_push_profile_preview_cleanup")
                .contains("FROM PUBLIC")
                .contains("qa_runtime");
        assertThat(Pattern.compile(
                "(?im)^\\s*(title|description|raw_text|prompt_text|reasoning)\\s+"
        ).matcher(migration).find()).isFalse();
    }

    @Test
    void reconcilesLegacyBroadDefaultsToTheBuilderLeastPrivilegeContract()
            throws IOException {
        String migration = Files.readString(RUNTIME_TABLE_PRIVILEGES);

        assertThat(migration)
                .contains("REVOKE DELETE ON TABLE")
                .contains("REVOKE UPDATE ON TABLE")
                .contains("push_evaluation_profile_events")
                .contains("push_evaluation_profile_commands")
                .contains("push_semantic_task_profile_versions")
                .contains("push_profile_preview_requests")
                .contains("GRANT UPDATE (")
                .contains("availability_status")
                .contains("retirement_reason_code")
                .contains("TO qa_runtime");
    }
}
