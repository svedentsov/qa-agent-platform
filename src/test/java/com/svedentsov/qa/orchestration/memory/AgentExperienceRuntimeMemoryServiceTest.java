package com.svedentsov.qa.orchestration.memory;

import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeRegistry;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeResolution;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSelectionSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentExperienceRuntimeMemoryServiceTest {

    @Mock
    private AgentExperienceMemoryService memoryService;

    private AgentExperienceMemoryProperties properties;
    private AgentExperienceRuntimeMemoryService service;

    @BeforeEach
    void setUp() {
        properties = new AgentExperienceMemoryProperties();
        properties.setEnabled(true);
        properties.setRetrievalEnabled(true);
        properties.setMaxRetrievalRecords(3);
        properties.setActiveConfidenceThreshold(0.70d);
        service = new AgentExperienceRuntimeMemoryService(memoryService, properties);
    }

    @Test
    void retrieveForRuntimeScopesRequestByIsolationModeAndSingleAgent() {
        UUID recordId = UUID.randomUUID();
        AgentExperienceRetrieveResponse response = new AgentExperienceRetrieveResponse(
                List.of(new AgentExperienceRetrievedRecord(
                        recordId,
                        "Retry lesson",
                        "Use retry evidence",
                        "Retry only after PSP telemetry confirms recovery",
                        0.91d,
                        0.80d,
                        List.of("trajectory:checkout"),
                        List.of("same_runtime_mode")
                )),
                120,
                List.of(Map.of("reason", "low_confidence"))
        );
        when(memoryService.retrieve(any(AgentExperienceRetrieveRequest.class))).thenReturn(Mono.just(response));

        UniversalRequest request = request(List.of(new AgentInvocationDto(
                "qa-agent-1",
                "QA Agent",
                "Designs regression tests",
                null,
                null,
                null,
                true
        )));
        AgentRuntimeIsolationEnvelope envelope = new AgentRuntimeIsolationEnvelope(
                request.sessionId(),
                "qa.lead@example.test",
                "user-42",
                List.of("ROLE_QA_LEAD"),
                List.of("AGENT_WORKFLOW_RUN"),
                "tenant-1",
                "project-a",
                List.of("tenant-1"),
                List.of("project-a"),
                InteractionMode.AGENT,
                CapabilityProfile.TMS,
                "universal"
        );
        AgentRuntimeModeResolution modeResolution = modeResolution(AgentRuntimeModeRegistry.TMS_WORKER);

        StepVerifier.create(service.retrieveForRuntime(request, envelope, modeResolution))
                .assertNext(block -> {
                    assertThat(block.retrievalEnabled()).isTrue();
                    assertThat(block.records()).extracting(AgentExperienceRetrievedRecord::recordId)
                            .containsExactly(recordId);
                    assertThat(block.tokenEstimate()).isEqualTo(120);
                    assertThat(block.omitted()).hasSize(1);
                    assertThat(block.instruction()).contains("cited context only");
                })
                .verifyComplete();

        ArgumentCaptor<AgentExperienceRetrieveRequest> captor = ArgumentCaptor.forClass(AgentExperienceRetrieveRequest.class);
        verify(memoryService).retrieve(captor.capture());
        AgentExperienceRetrieveRequest captured = captor.getValue();
        assertThat(captured.taskId()).isNull();
        assertThat(captured.tenantId()).isEqualTo("tenant-1");
        assertThat(captured.projectId()).isEqualTo("project-a");
        assertThat(captured.domain()).isNull();
        assertThat(captured.agentId()).isEqualTo("qa-agent-1");
        assertThat(captured.runtimeMode()).isEqualTo(AgentRuntimeModeRegistry.TMS_WORKER);
        assertThat(captured.query()).isEqualTo("Build checkout regression tests");
        assertThat(captured.limit()).isEqualTo(3);
        assertThat(captured.minConfidence()).isEqualTo(0.70d);
        assertThat(captured.includeDraft()).isFalse();
    }

    @Test
    void retrieveForRuntimeDoesNotScopeAmbiguousAgentMentions() {
        when(memoryService.retrieve(any(AgentExperienceRetrieveRequest.class)))
                .thenReturn(Mono.just(new AgentExperienceRetrieveResponse(List.of(), 0, List.of())));

        UniversalRequest request = request(List.of(
                new AgentInvocationDto("qa-agent-1", "QA Agent", null, null, null, null, true),
                new AgentInvocationDto("qa-agent-2", "Risk Agent", null, null, null, null, true)
        ));

        StepVerifier.create(service.retrieveForRuntime(request, null, modeResolution(AgentRuntimeModeRegistry.AGENT_DEFAULT)))
                .assertNext(block -> assertThat(block.retrievalEnabled()).isTrue())
                .verifyComplete();

        ArgumentCaptor<AgentExperienceRetrieveRequest> captor = ArgumentCaptor.forClass(AgentExperienceRetrieveRequest.class);
        verify(memoryService).retrieve(captor.capture());
        assertThat(captor.getValue().agentId()).isNull();
    }

    @Test
    void retrieveForRuntimeScopesRegistryAgentFromExplicitSlashCommand() {
        when(memoryService.retrieve(any(AgentExperienceRetrieveRequest.class)))
                .thenReturn(Mono.just(new AgentExperienceRetrieveResponse(List.of(), 0, List.of())));

        UniversalRequest request = new UniversalRequest(
                "/test-case-generator Build checkout regression tests",
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );

        StepVerifier.create(service.retrieveForRuntime(request, null, modeResolution(AgentRuntimeModeRegistry.AGENT_DEFAULT)))
                .assertNext(block -> assertThat(block.retrievalEnabled()).isTrue())
                .verifyComplete();

        ArgumentCaptor<AgentExperienceRetrieveRequest> captor = ArgumentCaptor.forClass(AgentExperienceRetrieveRequest.class);
        verify(memoryService).retrieve(captor.capture());
        assertThat(captor.getValue().agentId()).isEqualTo("test-case-generator");
    }

    @Test
    void retrieveForRuntimeReturnsDisabledBlockWhenRetrievalDisabled() {
        properties.setRetrievalEnabled(false);

        StepVerifier.create(service.retrieveForRuntime(request(List.of()), null, null))
                .assertNext(block -> {
                    assertThat(block.retrievalEnabled()).isFalse();
                    assertThat(block.records()).isEmpty();
                    assertThat(block.omitted().toString()).contains("retrieval_disabled");
                })
                .verifyComplete();

        verify(memoryService, never()).retrieve(any(AgentExperienceRetrieveRequest.class));
    }

    @Test
    void retrieveForRuntimeReturnsDisabledBlockWhenMemoryServiceFails() {
        when(memoryService.retrieve(any(AgentExperienceRetrieveRequest.class)))
                .thenReturn(Mono.error(new IllegalStateException("memory unavailable")));

        StepVerifier.create(service.retrieveForRuntime(request(List.of()), null, modeResolution(AgentRuntimeModeRegistry.AGENT_DEFAULT)))
                .assertNext(block -> {
                    assertThat(block.retrievalEnabled()).isFalse();
                    assertThat(block.omitted().toString()).contains("retrieval_error");
                })
                .verifyComplete();
    }

    private UniversalRequest request(List<AgentInvocationDto> agentMentions) {
        return new UniversalRequest(
                "Build checkout regression tests",
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                agentMentions,
                null,
                InteractionMode.AGENT
        );
    }

    private AgentRuntimeModeResolution modeResolution(String modeId) {
        AgentRuntimeModeRegistry registry = new AgentRuntimeModeRegistry();
        return new AgentRuntimeModeResolution(
                modeId,
                registry.required(modeId),
                AgentRuntimeModeSelectionSource.SYSTEM_DEFAULT,
                null,
                null,
                "mode-test",
                true
        );
    }
}
