package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushToneOfVoiceTaskTypeMigrationContractTest {

    private static final Path MIGRATION_DIRECTORY = Path.of(
            "src/main/resources/db/migration"
    );
    private static final Path FORWARD_MIGRATION = MIGRATION_DIRECTORY.resolve(
            "V524__Add_tone_of_voice_semantic_task_type.sql"
    );
    private static final List<String> LEGACY_TASK_TYPES = List.of(
            "CLAIM_EXTRACT",
            "LANGUAGE_RELATION_EVALUATE",
            "TONE_SAFETY_CLASSIFY",
            "FINDING_VERIFY",
            "REMEDIATION_PLAN"
    );
    private static final String TONE_OF_VOICE_TASK = "TONE_OF_VOICE_EVALUATE";
    private static final List<ConstraintSpec> CONSTRAINTS = List.of(
            new ConstraintSpec(
                    "push_semantic_stage_attempts",
                    "chk_push_semantic_stage_attempts_task",
                    false
            ),
            new ConstraintSpec(
                    "push_semantic_batches",
                    "chk_push_semantic_batches_task",
                    false
            ),
            new ConstraintSpec(
                    "push_semantic_stage_results",
                    "chk_push_semantic_stage_results_task",
                    false
            ),
            new ConstraintSpec(
                    "push_semantic_calibration_reports",
                    "chk_push_semantic_calibration_task",
                    false
            ),
            new ConstraintSpec(
                    "push_semantic_artifact_manifests",
                    "chk_push_semantic_artifact_manifest_task",
                    true
            ),
            new ConstraintSpec(
                    "push_semantic_budget_reservations",
                    "chk_push_semantic_budget_task",
                    false
            ),
            new ConstraintSpec(
                    "push_semantic_task_profile_families",
                    "chk_push_task_profile_family_task",
                    false
            ),
            new ConstraintSpec(
                    "push_semantic_prompt_artifacts",
                    "chk_push_prompt_artifact_task",
                    false
            ),
            new ConstraintSpec(
                    "push_semantic_task_profile_versions",
                    "chk_push_task_profile_version_task",
                    false
            ),
            new ConstraintSpec(
                    "push_evaluation_profile_draft_task_bindings",
                    "chk_push_draft_task_binding_task",
                    false
            ),
            new ConstraintSpec(
                    "push_evaluation_profile_version_task_bindings",
                    "chk_push_profile_version_task_type",
                    false
            ),
            new ConstraintSpec(
                    "push_semantic_acceptance_corpora",
                    "chk_push_acceptance_corpus_task",
                    false
            ),
            new ConstraintSpec(
                    "push_semantic_calibration_jobs",
                    "chk_push_calibration_job_task",
                    false
            )
    );
    private static final List<Path> HISTORICAL_DEFINITIONS = List.of(
            migration("V467__Create_push_quality_gate_schema.sql"),
            migration("V478__Create_private_push_semantic_batches.sql"),
            migration("V488__Create_push_semantic_calibration_registry.sql"),
            migration("V505__Add_push_semantic_artifact_lifecycle.sql"),
            migration("V510__Create_push_semantic_budget_ledger.sql"),
            migration("V516__Create_push_profile_prompt_versions.sql"),
            migration("V517__Create_push_profile_publication_lifecycle.sql"),
            migration("V518__Create_push_profile_calibration_jobs.sql")
    );

    @Test
    void expandsExactlyThirteenExistingChecksWithoutLosingLegacyValues()
            throws IOException {
        String migration = Files.readString(FORWARD_MIGRATION);

        assertThat(CONSTRAINTS).hasSize(13);
        assertThat(matches(migration, "(?im)^ALTER TABLE\\s+")).isEqualTo(13);
        assertThat(matches(
                migration,
                "(?im)^\\s*DROP CONSTRAINT IF EXISTS\\s+"
        )).isEqualTo(13);
        assertThat(matches(
                migration,
                "(?im)^\\s*ADD CONSTRAINT\\s+"
        )).isEqualTo(13);

        for (ConstraintSpec spec : CONSTRAINTS) {
            String statement = requireStatement(migration, spec.constraintName());
            assertThat(statement)
                    .contains("ALTER TABLE " + spec.tableName())
                    .contains("DROP CONSTRAINT IF EXISTS " + spec.constraintName())
                    .contains("ADD CONSTRAINT " + spec.constraintName())
                    .contains("'" + TONE_OF_VOICE_TASK + "'");
            for (String legacyTaskType : LEGACY_TASK_TYPES) {
                assertThat(statement).contains("'" + legacyTaskType + "'");
            }
            if (spec.nullable()) {
                assertThat(statement)
                        .contains("semantic_task_type IS NULL")
                        .contains("OR semantic_task_type IN");
            } else {
                assertThat(statement).doesNotContain(" IS NULL");
            }
        }
    }

    @Test
    void isForwardOnlyV524AndDoesNotSeedDataOrChangePrivileges()
            throws IOException {
        String migration = Files.readString(FORWARD_MIGRATION);

        assertThat(FORWARD_MIGRATION.getFileName().toString())
                .startsWith("V524__");
        assertThat(Pattern.compile(
                "(?im)^\\s*(INSERT|UPDATE|DELETE|MERGE|GRANT|REVOKE|"
                        + "CREATE ROLE|ALTER DEFAULT PRIVILEGES)\\b"
        ).matcher(migration).find()).isFalse();
        assertThat(migration)
                .doesNotContain("ALTER COLUMN")
                .doesNotContain("DROP TABLE")
                .doesNotContain("CREATE TABLE");
    }

    @Test
    void keepsHistoricalMigrationsImmutableAndIntroducesTaskOnlyAtV524()
            throws IOException {
        for (Path historicalDefinition : HISTORICAL_DEFINITIONS) {
            String migration = Files.readString(historicalDefinition);
            assertThat(migration).doesNotContain(TONE_OF_VOICE_TASK);
            for (ConstraintSpec spec : CONSTRAINTS) {
                assertThat(migration)
                        .doesNotContain(
                                "DROP CONSTRAINT IF EXISTS " + spec.constraintName()
                        )
                        .doesNotContain("ADD CONSTRAINT " + spec.constraintName());
            }
        }

        try (var migrations = Files.list(MIGRATION_DIRECTORY)) {
            List<Path> introductionsThroughV524 = migrations
                    .filter(Files::isRegularFile)
                    .filter(path -> migrationVersion(path) <= 524)
                    .filter(path -> contains(path, TONE_OF_VOICE_TASK))
                    .toList();
            assertThat(introductionsThroughV524).containsExactly(FORWARD_MIGRATION);
        }
    }

    private static Path migration(String fileName) {
        return MIGRATION_DIRECTORY.resolve(fileName);
    }

    private static String requireStatement(String migration, String constraintName) {
        return Pattern.compile(";\\R?")
                .splitAsStream(migration)
                .filter(statement -> statement.contains(
                        "ADD CONSTRAINT " + constraintName
                ))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "missing statement for " + constraintName
                ));
    }

    private static int matches(String value, String regex) {
        int count = 0;
        var matcher = Pattern.compile(regex).matcher(value);
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static int migrationVersion(Path path) {
        var matcher = Pattern.compile("^V(\\d+)__").matcher(
                path.getFileName().toString()
        );
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : Integer.MAX_VALUE;
    }

    private static boolean contains(Path path, String value) {
        try {
            return Files.readString(path).contains(value);
        } catch (IOException exception) {
            throw new IllegalStateException("cannot read " + path, exception);
        }
    }

    private record ConstraintSpec(
            String tableName,
            String constraintName,
            boolean nullable
    ) {
    }
}
