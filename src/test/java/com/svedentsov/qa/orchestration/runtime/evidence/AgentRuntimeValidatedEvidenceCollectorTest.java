package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeValidatedEvidenceCollectorTest {

    @Test
    void deduplicatesRetryAndRejectsCrossRunOrToolAccess() {
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeState state = AgentRuntimeValidatedEvidenceCollector.attach(state(call), call);
        SourceHandle source = readySource();

        assertThat(AgentRuntimeValidatedEvidenceCollector.recordAuthorized(
                state,
                source,
                "chunk-1",
                "verified excerpt",
                EvidenceRetrievalMethod.FTS,
                0.9d,
                Map.of(
                        "sourceId", UUID.randomUUID().toString(),
                        "runId", UUID.randomUUID().toString(),
                        "safe", "value"
                )
        )).isTrue();
        assertThat(AgentRuntimeValidatedEvidenceCollector.recordAuthorized(
                state,
                source,
                "chunk-1",
                "verified excerpt",
                EvidenceRetrievalMethod.FTS,
                0.9d,
                Map.of("safe", "retry")
        )).isTrue();

        AgentRuntimeValidatedEvidenceCollector collector =
                AgentRuntimeValidatedEvidenceCollector.from(state);
        assertThat(collector.snapshotFor(call)).singleElement().satisfies(retrieval -> {
            assertThat(retrieval.authorizedSource()).isEqualTo(source);
            assertThat(retrieval.metadata())
                    .containsEntry("safe", "value")
                    .doesNotContainKeys("sourceId", "runId", "toolCallId");
        });

        assertThatThrownBy(() -> collector.snapshotFor(call.withNewToolCallId()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("run/tool-call");
        assertThatThrownBy(() -> collector.snapshotFor(correlation().withNewToolCallId()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("run/tool-call");
    }

    private AgentRuntimeState state(AgentRuntimeCorrelationIds correlation) {
        return new AgentRuntimeState(
                null,
                new AgentContext(
                        correlation.sessionId(),
                        "trace",
                        Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation)
                ),
                null,
                List.of(),
                0
        );
    }

    private AgentRuntimeCorrelationIds correlation() {
        UUID sessionId = UUID.randomUUID();
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(sessionId),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
    }

    private SourceHandle readySource() {
        Instant created = Instant.now().minusSeconds(1);
        return new SourceHandle(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "guide.txt",
                List.of("guide"),
                "a".repeat(64),
                "text/plain",
                42,
                SourceLifecycleStatus.READY,
                null,
                null,
                created,
                created.plusMillis(1)
        );
    }
}
