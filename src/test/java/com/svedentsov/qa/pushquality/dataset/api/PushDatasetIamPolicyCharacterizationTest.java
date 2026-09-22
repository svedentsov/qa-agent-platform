package com.svedentsov.qa.pushquality.dataset.api;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushDatasetIamPolicyCharacterizationTest {

    private static final Path POLICY = Path.of(
        "docs/plans/push-content-quality-gate/50-push-quality-datasets/"
            + "01-domain-api-versioning-and-security.md"
    );
    private static final Path CATALOG = Path.of(
        "src/main/java/com/svedentsov/qa/iam/domain/IamPermissionCatalog.java"
    );
    private static final Path DATASET_SERVICE = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset/application/"
            + "PushDatasetService.java"
    );
    private static final Path ROLE_BACKFILL = Path.of(
        "src/main/resources/db/migration/"
            + "V888__Seed_push_quality_dataset_permissions_and_backfill_roles.sql"
    );
    private static final Path DIRECT_BACKFILL = Path.of(
        "src/main/resources/db/migration/"
            + "V889__Backfill_direct_project_and_dataset_permissions.sql"
    );

    @Test
    void approvedMatrixUsesOnlyExistingDatasetAndQualityPermissions() throws IOException {
        String policy = Files.readString(POLICY);
        String catalog = Files.readString(CATALOG);

        assertThat(policy)
            .contains("### P0-07: IAM matrix")
            .contains("PUSH_QUALITY_DATASET_READ")
            .contains("PUSH_QUALITY_DATASET_CREATE")
            .contains("PUSH_QUALITY_DATASET_EDIT")
            .contains("PUSH_QUALITY_DATASET_RUN")
            .contains("PUSH_QUALITY_ORACLE_READ")
            .contains("PUSH_QUALITY_GOLDEN_CURATE")
            .contains("не существуют и")
            .contains("не добавляются «на будущее»");
        assertThat(catalog)
            .contains("PUSH_QUALITY_DATASET_READ")
            .contains("PUSH_QUALITY_DATASET_CREATE")
            .contains("PUSH_QUALITY_DATASET_EDIT")
            .contains("PUSH_QUALITY_DATASET_RUN")
            .contains("PUSH_QUALITY_ORACLE_READ")
            .doesNotContain("PUSH_QUALITY_DATASET_ORACLE_READ");
    }

    @Test
    void roleAndDirectGrantBackfillsAreExactAndConflictSafe() throws IOException {
        String roleBackfill = Files.readString(ROLE_BACKFILL);
        String directBackfill = Files.readString(DIRECT_BACKFILL);

        assertThat(roleBackfill)
            .contains("PUSH_QUALITY_PROFILE_READ")
            .contains("PUSH_QUALITY_PROFILE_EDIT")
            .contains("PUSH_QUALITY_DATASET_READ")
            .contains("PUSH_QUALITY_DATASET_CREATE")
            .contains("PUSH_QUALITY_DATASET_EDIT")
            .contains("PUSH_QUALITY_DATASET_RUN")
            .contains("ON CONFLICT (role_id, permission_id) DO NOTHING");
        assertThat(directBackfill)
            .contains("('PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_DATASET_READ')")
            .contains("('PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_DATASET_CREATE')")
            .contains("('PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_DATASET_EDIT')")
            .contains("('PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_DATASET_RUN')")
            .contains("ON CONFLICT (user_id, permission_id) DO NOTHING");
    }

    @Test
    void datasetServiceUsesDedicatedCapabilityRatherThanProfileAlias() throws IOException {
        String service = Files.readString(DATASET_SERVICE);

        assertThat(service)
            .contains("PUSH_QUALITY_DATASET_READ")
            .contains("PUSH_QUALITY_DATASET_CREATE")
            .contains("PUSH_QUALITY_DATASET_EDIT")
            .contains("PUSH_QUALITY_DATASET_RUN")
            .doesNotContain("PUSH_QUALITY_PROFILE_READ", "PUSH_QUALITY_PROFILE_EDIT");
    }
}
