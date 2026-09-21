package com.svedentsov.qa.pushquality.dataset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushDatasetPermissionMigrationContractTest {

    private static final Pattern VERSION = Pattern.compile("V(\\d+)__.*\\.sql");

    @Test
    void datasetPermissionMigrationFollowsV885AndPreservesLegacyAccess() throws IOException {
        Path migrationDirectory = Path.of("src/main/resources/db/migration");
        Path migration = migrationDirectory.resolve(
            "V888__Seed_push_quality_dataset_permissions_and_backfill_roles.sql"
        );
        assertThat(Files.exists(migration)).isTrue();
        assertThat(version(migration.getFileName().toString())).isGreaterThan(885);

        String sql = Files.readString(migration);
        assertThat(sql)
            .contains(
                "PUSH_QUALITY_DATASET_READ",
                "PUSH_QUALITY_DATASET_CREATE",
                "PUSH_QUALITY_DATASET_EDIT",
                "PUSH_QUALITY_DATASET_RUN",
                "PUSH_QUALITY_PROFILE_READ",
                "PUSH_QUALITY_PROFILE_EDIT",
                "ON CONFLICT (role_id, permission_id) DO NOTHING",
                "catalog_version = GREATEST(catalog_version, 10)"
            );
    }

    private static int version(String fileName) {
        Matcher matcher = VERSION.matcher(fileName);
        assertThat(matcher.matches()).isTrue();
        return Integer.parseInt(matcher.group(1));
    }
}
