package com.svedentsov.qa.iam.infrastructure;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class DirectPermissionBackfillV889MigrationContractTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");
    private static final Path MIGRATION = MIGRATIONS.resolve(
            "V889__Backfill_direct_project_and_dataset_permissions.sql"
    );
    private static final Pattern VERSIONED_MIGRATION = Pattern.compile("V(\\d+)__.+\\.sql");

    @Test
    void backfillsBothDirectPermissionSplitsAndIsDuplicateSafe() throws IOException {
        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            assertThat(files
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.startsWith("V889__"))
                    .toList())
                    .containsExactly(MIGRATION.getFileName().toString());
        }

        String migration = Files.readString(MIGRATION);

        assertThat(version(MIGRATION.getFileName().toString())).isEqualTo(889);
        assertThat(migration)
                .contains(
                        "INSERT INTO iam_user_permissions",
                        "iam_permissions AS source_permission",
                        "iam_permissions AS target_permission",
                        "('PLATFORM_USE', 'PROJECT_VIEW')",
                        "('PLATFORM_USE', 'PROJECT_CREATE')",
                        "('PLATFORM_USE', 'PROJECT_EDIT')",
                        "('PLATFORM_USE', 'PROJECT_ARCHIVE')",
                        "('PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_DATASET_READ')",
                        "('PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_DATASET_READ')",
                        "('PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_DATASET_CREATE')",
                        "('PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_DATASET_EDIT')",
                        "('PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_DATASET_RUN')",
                        "ON CONFLICT (user_id, permission_id) DO NOTHING"
                )
                .doesNotContain("iam_role_permissions", "'PROJECT_DELETE'");
    }

    private static int version(String fileName) {
        Matcher matcher = VERSIONED_MIGRATION.matcher(fileName);
        assertThat(matcher.matches()).isTrue();
        return Integer.parseInt(matcher.group(1));
    }
}
