package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingClaim;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingComparisonScope;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingValueType;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionService;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeValidatedEvidenceBoundaryTest {

    @Test
    void collectorAttachmentLookupAndRecordingRejectIncompleteRuntimeCoordinates() {
        AgentRuntimeCorrelationIds withoutTool = correlation();
        AgentRuntimeCorrelationIds call = withoutTool.withNewToolCallId();
        AgentRuntimeState state = state(call);

        assertThatNullPointerException().isThrownBy(() ->
                AgentRuntimeValidatedEvidenceCollector.attach(null, call));
        assertThatNullPointerException().isThrownBy(() -> AgentRuntimeValidatedEvidenceCollector.attach(
                new AgentRuntimeState(null, null, null, List.of(), 0),
                call
        ));
        assertThatNullPointerException().isThrownBy(() ->
                AgentRuntimeValidatedEvidenceCollector.attach(state, null));
        assertThatIllegalArgumentException().isThrownBy(() ->
                AgentRuntimeValidatedEvidenceCollector.attach(state, withoutTool));

        assertThat(AgentRuntimeValidatedEvidenceCollector.from(null)).isNull();
        assertThat(AgentRuntimeValidatedEvidenceCollector.from(
                new AgentRuntimeState(null, null, null, List.of(), 0)
        )).isNull();
        assertThat(AgentRuntimeValidatedEvidenceCollector.from(state)).isNull();
        assertThat(AgentRuntimeValidatedEvidenceCollector.recordAuthorized(
                state,
                readySource(),
                "chunk",
                "excerpt",
                EvidenceRetrievalMethod.FTS,
                null,
                Map.of()
        )).isFalse();
        assertThat(AgentRuntimeValidatedEvidenceCollector.recordAuthorizedWithClaims(
                null,
                readySource(),
                "chunk",
                "excerpt",
                EvidenceRetrievalMethod.FTS,
                null,
                Map.of(),
                List.of()
        )).isFalse();

        AgentRuntimeState attached = AgentRuntimeValidatedEvidenceCollector.attach(state, call);
        AgentRuntimeValidatedEvidenceCollector collector =
                AgentRuntimeValidatedEvidenceCollector.from(attached);
        assertThatNullPointerException().isThrownBy(() -> collector.snapshotFor(null));
        assertThatIllegalArgumentException().isThrownBy(() -> collector.snapshotFor(withoutTool));

        GroundingClaim claim = GroundingClaim.normalize(
                GroundingComparisonScope.RUN,
                GroundingValueType.TEXT,
                "status",
                "ready"
        );
        assertThat(AgentRuntimeValidatedEvidenceCollector.recordAuthorizedWithClaims(
                attached,
                readySource(),
                "chunk",
                "excerpt",
                EvidenceRetrievalMethod.FTS,
                null,
                Map.of(),
                List.of(claim)
        )).isTrue();
        assertThat(collector.snapshotFor(call)).singleElement()
                .satisfies(value -> assertThat(value.structuredClaims()).containsExactly(claim));
    }

    @Test
    void validatedRetrievalSanitizesMetadataAndEnforcesEveryValueBoundary() {
        SourceHandle ready = readySource();
        assertThatNullPointerException().isThrownBy(() -> retrieval(
                null,
                "chunk",
                "excerpt",
                EvidenceRetrievalMethod.FTS,
                null,
                Map.of(),
                null
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> retrieval(
                source(SourceLifecycleStatus.INDEXING),
                "chunk",
                "excerpt",
                EvidenceRetrievalMethod.FTS,
                null,
                Map.of(),
                null
        ));
        assertThatNullPointerException().isThrownBy(() ->
                retrieval(ready, null, "excerpt", EvidenceRetrievalMethod.FTS, null, Map.of(), null));
        assertThatIllegalArgumentException().isThrownBy(() ->
                retrieval(ready, " ", "excerpt", EvidenceRetrievalMethod.FTS, null, Map.of(), null));
        assertThatNullPointerException().isThrownBy(() ->
                retrieval(ready, "chunk", null, EvidenceRetrievalMethod.FTS, null, Map.of(), null));
        assertThatIllegalArgumentException().isThrownBy(() ->
                retrieval(ready, "chunk", " ", EvidenceRetrievalMethod.FTS, null, Map.of(), null));
        assertThatNullPointerException().isThrownBy(() ->
                retrieval(ready, "chunk", "excerpt", null, null, Map.of(), null));
        for (Double invalid : List.of(-0.1d, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThatIllegalArgumentException().isThrownBy(() -> retrieval(
                    ready,
                    "chunk",
                    "excerpt",
                    EvidenceRetrievalMethod.FTS,
                    invalid,
                    Map.of(),
                    null
            ));
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put(null, "ignored");
        metadata.put("runId", UUID.randomUUID().toString());
        metadata.put("content_hash", "forged");
        metadata.put("safe", "value");
        AgentRuntimeValidatedRetrieval sanitized = retrieval(
                ready,
                " chunk ",
                " excerpt ",
                EvidenceRetrievalMethod.VECTOR,
                0.0d,
                metadata,
                null
        );
        assertThat(sanitized.chunkId()).isEqualTo("chunk");
        assertThat(sanitized.excerpt()).isEqualTo("excerpt");
        assertThat(sanitized.metadata()).isEqualTo(Map.of("safe", "value"));
        assertThat(sanitized.structuredClaims()).isEmpty();
        assertThat(sanitized.factKey()).contains(ready.sourceId().toString(), "|chunk|");

        String longExcerpt = "x".repeat(AgentRuntimeEvidenceDraft.MAX_EXCERPT_CHARS + 10);
        AgentRuntimeValidatedRetrieval bounded = retrieval(
                ready,
                "chunk",
                longExcerpt,
                EvidenceRetrievalMethod.FTS,
                null,
                null,
                List.of()
        );
        assertThat(bounded.excerpt()).hasSize(AgentRuntimeEvidenceDraft.MAX_EXCERPT_CHARS);
        assertThatNullPointerException().isThrownBy(() -> retrieval(
                ready,
                "chunk",
                "excerpt",
                EvidenceRetrievalMethod.FTS,
                null,
                Map.of(),
                java.util.Collections.singletonList(null)
        ));
    }

    @Test
    void ragRegistrarHandlesAbsentCollectorCorrelationAndCitationLists() {
        SourceResolutionService resolver = mock(SourceResolutionService.class);
        assertThatNullPointerException().isThrownBy(() -> new AgentRuntimeRagEvidenceRegistrar(null));
        AgentRuntimeRagEvidenceRegistrar registrar = new AgentRuntimeRagEvidenceRegistrar(resolver);
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();

        StepVerifier.create(registrar.register(null, null)).verifyComplete();
        StepVerifier.create(registrar.register(
                state(call),
                answer((List<SourceCitation>) null)
        )).verifyComplete();

        AgentRuntimeState attached = AgentRuntimeValidatedEvidenceCollector.attach(state(call), call);
        StepVerifier.create(registrar.register(attached, null)).verifyComplete();
        StepVerifier.create(registrar.register(attached, answer(List.of()))).verifyComplete();

        AgentRuntimeValidatedEvidenceCollector collector =
                AgentRuntimeValidatedEvidenceCollector.from(attached);
        AgentRuntimeState missingCorrelation = stateWithPayload(
                call.sessionId(),
                Map.of(AgentRuntimeValidatedEvidenceCollector.CONTEXT_KEY, collector)
        );
        StepVerifier.create(registrar.register(missingCorrelation, answer(List.of(validCitation(readySource(), null)))))
                .expectError(IllegalArgumentException.class)
                .verify();

        Map<String, Object> noToolPayload = new LinkedHashMap<>();
        noToolPayload.put(AgentRuntimeValidatedEvidenceCollector.CONTEXT_KEY, collector);
        noToolPayload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation());
        AgentRuntimeState noTool = stateWithPayload(call.sessionId(), noToolPayload);
        StepVerifier.create(registrar.register(noTool, answer(List.of(validCitation(readySource(), null)))))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    @Test
    void ragRegistrarRejectsEveryMalformedCitationFieldAndAcceptsFtsFallback() {
        SourceResolutionService resolver = mock(SourceResolutionService.class);
        AgentRuntimeRagEvidenceRegistrar registrar = new AgentRuntimeRagEvidenceRegistrar(resolver);
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeState attached = AgentRuntimeValidatedEvidenceCollector.attach(state(call), call);
        SourceHandle handle = readySource();

        List<SourceCitation> malformed = List.of(
                new SourceCitation("source", "excerpt", null, "chunk", null),
                citation(handle, null, handle.versionId(), handle.contentHash(), "chunk", "excerpt"),
                citation(handle, "invalid", handle.versionId(), handle.contentHash(), "chunk", "excerpt"),
                citation(handle, handle.sourceId(), "invalid", handle.contentHash(), "chunk", "excerpt"),
                citation(handle, handle.sourceId(), handle.versionId(), null, "chunk", "excerpt"),
                citation(handle, handle.sourceId(), handle.versionId(), "invalid", "chunk", "excerpt"),
                citation(handle, handle.sourceId(), handle.versionId(), handle.contentHash(), " ", "excerpt"),
                citation(handle, handle.sourceId(), handle.versionId(), handle.contentHash(), "chunk", " ")
        );
        for (SourceCitation citation : malformed) {
            StepVerifier.create(registrar.register(attached, answer(List.of(citation))))
                    .expectErrorMatches(error -> error instanceof IllegalArgumentException
                            || error instanceof NullPointerException)
                    .verify();
        }

        when(resolver.resolveForEvidence(any())).thenReturn(Mono.just(handle));
        StepVerifier.create(registrar.register(attached, answer(List.of(validCitation(handle, null)))))
                .verifyComplete();
        assertThat(AgentRuntimeValidatedEvidenceCollector.from(attached).snapshotFor(call))
                .singleElement()
                .satisfies(value -> {
                    assertThat(value.retrievalMethod()).isEqualTo(EvidenceRetrievalMethod.FTS);
                    assertThat(value.score()).isNull();
                });

        SourceHandle wrongVersion = new SourceHandle(
                handle.sourceId(),
                UUID.randomUUID(),
                handle.displayName(),
                handle.aliases(),
                handle.contentHash(),
                handle.mimeType(),
                handle.size(),
                handle.status(),
                handle.failureCode(),
                handle.failureMessage(),
                handle.createdAt(),
                handle.readyAt()
        );
        when(resolver.resolveForEvidence(any())).thenReturn(Mono.just(wrongVersion));
        StepVerifier.create(registrar.register(attached, answer(List.of(validCitation(handle, 0.5f)))))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    private AgentRuntimeValidatedRetrieval retrieval(
            SourceHandle source,
            String chunk,
            String excerpt,
            EvidenceRetrievalMethod method,
            Double score,
            Map<String, Object> metadata,
            List<GroundingClaim> claims
    ) {
        return new AgentRuntimeValidatedRetrieval(
                source,
                chunk,
                excerpt,
                method,
                score,
                metadata,
                claims
        );
    }

    private SourceCitation validCitation(SourceHandle handle, Float score) {
        return citation(
                handle,
                handle.sourceId(),
                handle.versionId(),
                handle.contentHash().toUpperCase(),
                "chunk",
                "excerpt",
                score
        );
    }

    private SourceCitation citation(
            SourceHandle handle,
            Object sourceId,
            Object versionId,
            Object contentHash,
            String chunk,
            String excerpt
    ) {
        return citation(handle, sourceId, versionId, contentHash, chunk, excerpt, null);
    }

    private SourceCitation citation(
            SourceHandle handle,
            Object sourceId,
            Object versionId,
            Object contentHash,
            String chunk,
            String excerpt,
            Float score
    ) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source_id", sourceId);
        metadata.put("version_id", versionId);
        metadata.put("content_hash", contentHash);
        return new SourceCitation(handle.displayName(), excerpt, metadata, chunk, score);
    }

    private RagAnswer answer(SourceCitation citation) {
        return answer(citation == null ? null : List.of(citation));
    }

    private RagAnswer answer(List<SourceCitation> citations) {
        return new RagAnswer("answer", citations, null, null, null, null, null, null, "model");
    }

    private AgentRuntimeState state(AgentRuntimeCorrelationIds correlation) {
        return stateWithPayload(
                correlation.sessionId(),
                Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation)
        );
    }

    private AgentRuntimeState stateWithPayload(UUID sessionId, Map<String, Object> payload) {
        return new AgentRuntimeState(
                null,
                new AgentContext(sessionId, "trace", payload),
                null,
                List.of(),
                0
        );
    }

    private AgentRuntimeCorrelationIds correlation() {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(UUID.randomUUID()),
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
        return source(SourceLifecycleStatus.READY);
    }

    private SourceHandle source(SourceLifecycleStatus status) {
        Instant created = Instant.now().minusSeconds(1);
        return new SourceHandle(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "guide.txt",
                List.of("guide"),
                "a".repeat(64),
                "text/plain",
                42,
                status,
                null,
                null,
                created,
                status == SourceLifecycleStatus.READY ? created.plusMillis(1) : null
        );
    }
}
