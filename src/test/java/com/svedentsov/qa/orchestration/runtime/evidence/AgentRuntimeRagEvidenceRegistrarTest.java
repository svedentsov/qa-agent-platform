package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionService;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.Request;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeRagEvidenceRegistrarTest {

    @Mock
    private SourceResolutionService resolver;

    @Test
    void acceptsOnlyExactBoundRegistryVersionAndUsesCitationExcerpt() {
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeState state = AgentRuntimeValidatedEvidenceCollector.attach(state(call), call);
        SourceHandle handle = readySource();
        SourceCitation citation = new SourceCitation(
                "provider-name-is-not-authority",
                "server retrieved excerpt",
                Map.of(
                        "source_id", handle.sourceId().toString(),
                        "version_id", handle.versionId(),
                        "content_hash", handle.contentHash(),
                        "toolCallId", UUID.randomUUID().toString(),
                        "runId", UUID.randomUUID().toString()
                ),
                "chunk-7",
                0.91f
        );
        when(resolver.resolveForEvidence(any())).thenReturn(Mono.just(handle));

        StepVerifier.create(new AgentRuntimeRagEvidenceRegistrar(resolver).register(
                        state,
                        answer(citation)
                ))
                .verifyComplete();

        ArgumentCaptor<Request> request = ArgumentCaptor.forClass(Request.class);
        org.mockito.Mockito.verify(resolver).resolveForEvidence(request.capture());
        assertThat(request.getValue())
                .extracting(
                        Request::sessionId,
                        Request::activeBranchId,
                        Request::explicitSourceId,
                        Request::explicitVersionId,
                        Request::exactNameOrAlias
                )
                .containsExactly(
                        call.sessionId(),
                        call.branchId(),
                        handle.sourceId(),
                        handle.versionId(),
                        null
                );
        AgentRuntimeValidatedRetrieval retrieval =
                AgentRuntimeValidatedEvidenceCollector.from(state).snapshotFor(call).getFirst();
        assertThat(retrieval.authorizedSource()).isEqualTo(handle);
        assertThat(retrieval.chunkId()).isEqualTo("chunk-7");
        assertThat(retrieval.excerpt()).isEqualTo("server retrieved excerpt");
        assertThat(retrieval.retrievalMethod()).isEqualTo(EvidenceRetrievalMethod.VECTOR);
        assertThat(retrieval.metadata()).doesNotContainKeys(
                "toolCallId", "runId", "sourceId", "versionId", "contentHash"
        );
    }

    @Test
    void rejectsMissingLineageAndResolvedHashOrSourceMismatch() {
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeState state = AgentRuntimeValidatedEvidenceCollector.attach(state(call), call);
        SourceHandle handle = readySource();
        AgentRuntimeRagEvidenceRegistrar registrar = new AgentRuntimeRagEvidenceRegistrar(resolver);
        SourceCitation missing = new SourceCitation(
                "guide.txt",
                "excerpt",
                Map.of("source_id", handle.sourceId().toString()),
                "chunk",
                null
        );

        StepVerifier.create(registrar.register(state, answer(missing)))
                .expectError(IllegalArgumentException.class)
                .verify();

        SourceCitation forgedHash = citation(handle, "b".repeat(64));
        when(resolver.resolveForEvidence(any())).thenReturn(Mono.just(handle));
        StepVerifier.create(registrar.register(state, answer(forgedHash)))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("does not match"))
                .verify();

        SourceHandle wrongSource = readySource();
        when(resolver.resolveForEvidence(any())).thenReturn(Mono.just(wrongSource));
        StepVerifier.create(registrar.register(state, answer(citation(handle, handle.contentHash()))))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("does not match"))
                .verify();

        assertThat(AgentRuntimeValidatedEvidenceCollector.from(state).snapshotFor(call)).isEmpty();
    }

    private SourceCitation citation(SourceHandle handle, String hash) {
        return new SourceCitation(
                "guide.txt",
                "server excerpt",
                Map.of(
                        "source_id", handle.sourceId(),
                        "version_id", handle.versionId(),
                        "content_hash", hash
                ),
                "chunk",
                null
        );
    }

    private RagAnswer answer(SourceCitation citation) {
        return new RagAnswer(
                "model answer must not become evidence",
                List.of(citation),
                null,
                null,
                null,
                null,
                null,
                null,
                "test-model"
        );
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
