package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushOperationalDashboardSnapshotMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V513__Create_push_operational_dashboard_snapshot.sql"
    );
    private static final Path REPOSITORY = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
                    + "PostgresPushOperationalDashboardRepository.java"
    );

    @Test
    void publishesOneStatementPrivacySafeSnapshotProjection()
            throws IOException {
        String migration = Files.readString(MIGRATION);
        String repository = Files.readString(REPOSITORY);

        assertThat(migration)
                .contains(
                        "push_operational_dashboard_snapshot_v2",
                        "push-project-operational-snapshot-v2",
                        "WITH bounds AS MATERIALIZED",
                        "statement_timestamp() AS as_of",
                        "LANGUAGE SQL",
                        "STABLE",
                        "SECURITY INVOKER",
                        "push_quality_product_runs_v1",
                        "DASHBOARD_HEALTH_SUMMARY",
                        "REVOKE ALL ON FUNCTION",
                        "GRANT EXECUTE ON FUNCTION"
                )
                .doesNotContain(
                        "SECURITY DEFINER",
                        "recipient",
                        "title",
                        "description",
                        "content_text",
                        "model_response",
                        "reasoning",
                        "chain_of_thought"
                );
        assertThat(occurrences(migration, "statement_timestamp()"))
                .isEqualTo(1);
        assertThat(repository)
                .contains(
                        "ROUND_TRIPS_PER_SNAPSHOT = 1",
                        "database.sql(SNAPSHOT_QUERY)"
                )
                .doesNotContain(
                        "Flux.merge(",
                        "databaseTime()",
                        "Mono.zip("
                );
    }

    private static int occurrences(String value, String needle) {
        return (value.length() - value.replace(needle, "").length())
                / needle.length();
    }
}
