package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .ReserveEvaluatorPromptArtifactCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptDefinition;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorPromptIdentityContractsTest {

    @Test
    void carriesFamilyAndTaskForFixedFiveEvaluatorPrompt() {
        UUID projectId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        Instant now = Instant.parse("2026-08-07T00:00:00Z");

        StoredEvaluatorPromptDefinition definition =
                new StoredEvaluatorPromptDefinition(
                        projectId, "CLAIM_EXTRACT", "CONTENT_CLAIMS",
                        SemanticTaskType.CLAIM_EXTRACT, 1, null, "tester",
                        now, "tester", now
                );
        ReserveEvaluatorPromptArtifactCommand command =
                new ReserveEvaluatorPromptArtifactCommand(
                        projectId, "CLAIM_EXTRACT", "CONTENT_CLAIMS",
                        SemanticTaskType.CLAIM_EXTRACT, 1, UUID.randomUUID(),
                        "a".repeat(64), 42, UUID.randomUUID(), UUID.randomUUID(),
                        "tester", now
                );

        assertThat(definition.familyCode()).isEqualTo("CONTENT_CLAIMS");
        assertThat(definition.taskType()).isEqualTo(
                SemanticTaskType.CLAIM_EXTRACT
        );
        assertThat(command.familyCode()).isEqualTo("CONTENT_CLAIMS");
        assertThat(command.taskType()).isEqualTo(
                SemanticTaskType.CLAIM_EXTRACT
        );
    }
}
