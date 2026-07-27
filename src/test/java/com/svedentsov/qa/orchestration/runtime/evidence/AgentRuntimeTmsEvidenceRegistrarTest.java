package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.source.SourceBindingRequest;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionService;
import com.svedentsov.qa.tms.api.dto.TestCaseResponse;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentRuntimeTmsEvidenceRegistrarTest {

    @Test
    void capturesOnlyRegistryBackedTmsSnapshotForExactToolCall() {
        AgentRuntimeTmsSourceRegistry sourceRegistry = mock(AgentRuntimeTmsSourceRegistry.class);
        SourceResolutionService sourceResolutionService = mock(SourceResolutionService.class);
        AgentRuntimeTmsEvidenceRegistrar registrar =
                new AgentRuntimeTmsEvidenceRegistrar(sourceRegistry, sourceResolutionService);
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeState state = AgentRuntimeValidatedEvidenceCollector.attach(state(call), call);
        TestCaseResponse testCase = testCase();
        SourceHandle source = readySource();
        when(sourceRegistry.authorizeAndRegister(testCase)).thenReturn(Mono.just(source));

        StepVerifier.create(registrar.register(
                        state,
                        testCase,
                        "Priority: HIGH\n1. value 37 is accepted\n2. value 38 is rejected"
                ))
                .verifyComplete();

        AgentRuntimeValidatedEvidenceCollector collector =
                AgentRuntimeValidatedEvidenceCollector.from(state);
        assertThat(collector.snapshotFor(call)).singleElement().satisfies(retrieval -> {
            assertThat(retrieval.authorizedSource()).isEqualTo(source);
            assertThat(retrieval.retrievalMethod()).isEqualTo(EvidenceRetrievalMethod.RAW);
            assertThat(retrieval.excerpt()).contains("37 is accepted", "38 is rejected");
            assertThat(retrieval.chunkId())
                    .isEqualTo("tms:test-case:" + testCase.id() + ":" + source.versionId());
            assertThat(retrieval.metadata())
                    .containsEntry("validatedBy", "TMS_SOURCE_REGISTRY")
                    .containsEntry("evidenceType", "TMS_TEST_CASE")
                    .containsEntry("webPath", "/tms/" + testCase.id() + "/edit");
        });
        verify(sourceRegistry).authorizeAndRegister(testCase);
        verifyNoInteractions(sourceResolutionService);
    }

    @Test
    void recordsDeterministicCommandAsTheTrustedRetrievalPath() {
        AgentRuntimeTmsSourceRegistry sourceRegistry = mock(AgentRuntimeTmsSourceRegistry.class);
        SourceResolutionService sourceResolutionService = mock(SourceResolutionService.class);
        AgentRuntimeTmsEvidenceRegistrar registrar =
                new AgentRuntimeTmsEvidenceRegistrar(sourceRegistry, sourceResolutionService);
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeState state = AgentRuntimeValidatedEvidenceCollector.attach(state(call), call);
        TestCaseResponse testCase = testCase();
        SourceHandle source = readySource();
        when(sourceRegistry.authorizeAndRegister(testCase)).thenReturn(Mono.just(source));

        StepVerifier.create(registrar.registerTitleLookup(
                        state,
                        List.of(testCase),
                        "DETERMINISTIC_COMMAND"
                ))
                .verifyComplete();

        assertThat(AgentRuntimeValidatedEvidenceCollector.from(state).snapshotFor(call))
                .singleElement()
                .satisfies(retrieval -> assertThat(retrieval.metadata())
                        .containsEntry("retrievalPath", "DETERMINISTIC_COMMAND"));
    }

    @Test
    void doesNotRegisterOutsideGroundedToolCallCollector() {
        AgentRuntimeTmsSourceRegistry sourceRegistry = mock(AgentRuntimeTmsSourceRegistry.class);
        SourceResolutionService sourceResolutionService = mock(SourceResolutionService.class);
        AgentRuntimeTmsEvidenceRegistrar registrar =
                new AgentRuntimeTmsEvidenceRegistrar(sourceRegistry, sourceResolutionService);

        StepVerifier.create(registrar.register(
                        state(correlation()),
                        testCase(),
                        "read result"
                ))
                .verifyComplete();

        verifyNoInteractions(sourceRegistry);
        verifyNoInteractions(sourceResolutionService);
    }

    @Test
    void bindsExactUrlFromOriginalUserRequestBeforeCapturingEvidence() {
        AgentRuntimeTmsSourceRegistry sourceRegistry = mock(AgentRuntimeTmsSourceRegistry.class);
        SourceResolutionService sourceResolutionService = mock(SourceResolutionService.class);
        AgentRuntimeTmsEvidenceRegistrar registrar =
                new AgentRuntimeTmsEvidenceRegistrar(sourceRegistry, sourceResolutionService);
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        TestCaseResponse testCase = testCase();
        AgentRuntimeState state = AgentRuntimeValidatedEvidenceCollector.attach(
                state(
                        call,
                        "Изучи тест-кейс http://localhost:8080/tms/"
                                + testCase.id()
                                + "/edit и назови приоритет."
                ),
                call
        );
        SourceHandle source = readySource();
        when(sourceRegistry.authorizeAndRegister(testCase)).thenReturn(Mono.just(source));
        when(sourceResolutionService.bind(any(SourceBindingRequest.class)))
                .thenReturn(Mono.just(source));

        StepVerifier.create(registrar.register(state, testCase, "Priority: HIGH"))
                .verifyComplete();

        var binding = org.mockito.ArgumentCaptor.forClass(SourceBindingRequest.class);
        verify(sourceResolutionService).bind(binding.capture());
        assertThat(binding.getValue()).satisfies(request -> {
            assertThat(request.sessionId()).isEqualTo(call.sessionId());
            assertThat(request.branchId()).isEqualTo(call.branchId());
            assertThat(request.turnId()).isEqualTo(call.turnId());
            assertThat(request.sourceId()).isEqualTo(source.sourceId());
            assertThat(request.versionId()).isEqualTo(source.versionId());
        });
        assertThat(AgentRuntimeValidatedEvidenceCollector.from(state).snapshotFor(call))
                .singleElement()
                .satisfies(retrieval -> assertThat(retrieval.authorizedSource()).isEqualTo(source));
    }

    @Test
    void doesNotClaimUserBindingForPlannerOnlyTestCaseId() {
        AgentRuntimeTmsSourceRegistry sourceRegistry = mock(AgentRuntimeTmsSourceRegistry.class);
        SourceResolutionService sourceResolutionService = mock(SourceResolutionService.class);
        AgentRuntimeTmsEvidenceRegistrar registrar =
                new AgentRuntimeTmsEvidenceRegistrar(sourceRegistry, sourceResolutionService);
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        TestCaseResponse testCase = testCase();
        AgentRuntimeState state = AgentRuntimeValidatedEvidenceCollector.attach(
                state(call, "Проверь релевантный тест-кейс и назови его приоритет."),
                call
        );
        SourceHandle source = readySource();
        when(sourceRegistry.authorizeAndRegister(testCase)).thenReturn(Mono.just(source));

        StepVerifier.create(registrar.register(state, testCase, "Priority: HIGH"))
                .verifyComplete();

        verifyNoInteractions(sourceResolutionService);
    }

    private AgentRuntimeState state(AgentRuntimeCorrelationIds correlation) {
        return state(correlation, null);
    }

    private AgentRuntimeState state(AgentRuntimeCorrelationIds correlation, String query) {
        return new AgentRuntimeState(
                query == null
                        ? null
                        : new UniversalRequest(
                                query,
                                correlation.sessionId(),
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                InteractionMode.AGENT,
                                UUID.randomUUID()
                        ),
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

    private TestCaseResponse testCase() {
        UUID id = UUID.randomUUID();
        OffsetDateTime created = OffsetDateTime.now().minusMinutes(1);
        return new TestCaseResponse(
                id,
                UUID.randomUUID(),
                null,
                "Boundary quantity",
                "Verify upper boundary",
                TestType.EDGE_CASE,
                Priority.HIGH,
                TestCaseStatus.DRAFT,
                "Cart is open",
                List.of(
                        new TestCaseStep(1, "Enter quantity", "37", "Accepted"),
                        new TestCaseStep(2, "Enter quantity", "38", "Rejected")
                ),
                "Boundary is enforced",
                Map.of("limit", 37),
                false,
                null,
                0L,
                0L,
                0L,
                100,
                UUID.randomUUID().toString(),
                created,
                null,
                created,
                null,
                null
        );
    }

    private SourceHandle readySource() {
        Instant created = Instant.now().minusSeconds(1);
        return new SourceHandle(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Boundary quantity",
                List.of("tms:test-case"),
                "a".repeat(64),
                "application/vnd.qa-platform.tms-test-case+json",
                128,
                SourceLifecycleStatus.READY,
                null,
                null,
                created,
                created.plusMillis(1)
        );
    }
}
