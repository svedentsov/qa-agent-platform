package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticStageDetail;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushRowDetailContractsTest {

    @Test
    void acceptsCompositeEvaluatorVersionWithinThePersistedDatabaseLimit() {
        String evaluatorSetVersion = "evaluator-set:" + "a".repeat(64);

        var detail = stage(
                evaluatorSetVersion,
                "r".repeat(160),
                "o".repeat(160)
        );

        assertThat(detail.promptVersion()).isEqualTo(evaluatorSetVersion);
        assertThat(detail.evaluatorCode()).isEqualTo("TOV_TITLE_LENGTH");
        assertThat(detail.evaluatorVersion()).isEqualTo(2);
        assertThat(detail.evaluatorPromptVersion()).isEqualTo(
                "evaluator-version:8637d5fa-6bcd-4be5-9084-1295c515ff84:2"
        );
        assertThat(detail.rubricVersion()).hasSize(160);
        assertThat(detail.outputSchemaVersion()).hasSize(160);
    }

    @Test
    void rejectsVersionFieldsBeyondThePersistedDatabaseLimit() {
        assertThatThrownBy(() -> stage(
                "p".repeat(161),
                "rubric-v1",
                "output-v1"
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsPartialEvaluatorIdentityMetadata() {
        Instant startedAt = Instant.parse("2026-08-09T00:00:00Z");

        assertThatThrownBy(() -> new SemanticStageDetail(
                UUID.randomUUID(),
                "CONFIGURABLE_EVALUATOR_EXECUTE",
                "evaluator:0123456789abcdef:tov_title_length",
                "TOV_TITLE_LENGTH",
                null,
                2,
                null,
                1,
                "COMPLETED",
                "a".repeat(64),
                "evaluator-set:" + "b".repeat(64),
                "rubric-v1",
                "output-v1",
                UUID.randomUUID(),
                null,
                1,
                1,
                1,
                startedAt,
                startedAt.plusMillis(1)
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private static SemanticStageDetail stage(
            String promptVersion,
            String rubricVersion,
            String outputSchemaVersion
    ) {
        Instant startedAt = Instant.parse("2026-08-09T00:00:00Z");
        return new SemanticStageDetail(
                UUID.randomUUID(),
                "CONFIGURABLE_EVALUATOR_EXECUTE",
                "evaluator:0123456789abcdef:tov_title_length",
                "TOV_TITLE_LENGTH",
                UUID.fromString(
                        "8637d5fa-6bcd-4be5-9084-1295c515ff84"
                ),
                2,
                "evaluator-version:8637d5fa-6bcd-4be5-9084-1295c515ff84:2",
                1,
                "COMPLETED",
                "a".repeat(64),
                promptVersion,
                rubricVersion,
                outputSchemaVersion,
                UUID.randomUUID(),
                null,
                1,
                1,
                1,
                startedAt,
                startedAt.plusMillis(1)
        );
    }
}
