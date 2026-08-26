package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticArtifactLifecycleSqlContractTest {

    private static final Path REPOSITORY = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
            + "PostgresPushSemanticArtifactLifecycleRepository.java"
    );

    @Test
    void publicationTimestampsRemainValidWhenDatabaseClockStepsBack()
        throws IOException {
        String source = normalizedSource();

        assertThat(source).contains(
            "metadata_committed_at = GREATEST(",
            "statement_timestamp(),",
            "created_at,",
            "updated_at",
            "updated_at = GREATEST("
        ).doesNotContain(
            "metadata_committed_at = clock_timestamp(),"
        );
    }

    @Test
    void reservationUsesOneStableStatementTimestamp()
        throws IOException {
        String source = normalizedSource();

        assertThat(source).contains(
            "statement_timestamp()\n"
                + "                           + (:leaseSeconds * INTERVAL '1 second'),\n"
                + "                       statement_timestamp(), statement_timestamp()"
        );
    }

    private static String normalizedSource() throws IOException {
        return Files.readString(REPOSITORY).replace("\r\n", "\n");
    }
}
