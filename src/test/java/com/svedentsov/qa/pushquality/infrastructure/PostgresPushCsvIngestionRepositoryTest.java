package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PostgresPushCsvIngestionRepositoryTest {

    @Test
    void keepsRunOwnedSnapshotsForRescoresAndCorrections() {
        String canonical = "pushquality://canonical";
        String runOwned = "pushquality://run-owned";

        assertThat(PostgresPushCsvIngestionRepository
            .shouldDeleteRedundantArtifact(
                RunType.FULL_RESCORE,
                canonical,
                runOwned
            )).isFalse();
        assertThat(PostgresPushCsvIngestionRepository
            .shouldDeleteRedundantArtifact(
                RunType.ROW_CORRECTION,
                canonical,
                runOwned
            )).isFalse();
        assertThat(PostgresPushCsvIngestionRepository
            .shouldDeleteRedundantArtifact(
                RunType.INITIAL,
                canonical,
                runOwned
            )).isTrue();
        assertThat(PostgresPushCsvIngestionRepository
            .shouldDeleteRedundantArtifact(
                RunType.INITIAL,
                canonical,
                canonical
            )).isFalse();
    }
}
