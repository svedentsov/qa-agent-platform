package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyQuery;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyService;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
class AgentLearningJourneyControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private AgentLearningJourneyService journeyService;

    @Mock
    private OrchestrationResourceScopeAuthorizer scopeAuthorizer;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(scopeAuthorizer.verify(
                org.mockito.ArgumentMatchers.nullable(String.class),
                org.mockito.ArgumentMatchers.nullable(UUID.class),
                org.mockito.ArgumentMatchers.nullable(UUID.class)
        )).thenReturn(Mono.empty());
        org.mockito.Mockito.lenient().when(scopeAuthorizer.verifyStringScopes(
                org.mockito.ArgumentMatchers.nullable(String.class),
                org.mockito.ArgumentMatchers.nullable(String.class),
                org.mockito.ArgumentMatchers.nullable(String.class)
        )).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new AgentLearningJourneyController(journeyService, scopeAuthorizer))
                .webFilter((exchange, chain) -> chain.filter(exchange).contextWrite(context -> context.put(
                        RequestIdentity.CONTEXT_KEY,
                        RequestIdentity.authenticated(
                                "qa-user", "qa-user", List.of(), List.of("ORCHESTRATION_MANAGE"), List.of(), List.of()
                        )
                )))
                .build();
    }

    @Test
    void eventsPassesFiltersAndReturnsJourneyItems() {
        UUID candidateId = UUID.randomUUID();
        when(journeyService.events(any())).thenReturn(Mono.just(new AgentLearningJourneyDtos.EventPage(List.of(
                new AgentLearningJourneyDtos.JourneyItem(
                        "journey:event-1",
                        "ARTIFACT_PROMOTED",
                        Instant.parse("2026-07-04T09:30:00Z"),
                        "AGENT_DEFAULT",
                        "fp-safe",
                        "tenant-1",
                        UUID.randomUUID(),
                        "workspace",
                        "agent-learning",
                        UUID.randomUUID(),
                        candidateId,
                        UUID.randomUUID(),
                        "SKILL_VERSION",
                        "skillVersion:" + UUID.randomUUID(),
                        "ACTIVE",
                        "skill-1",
                        "PASSED",
                        "ui-reviewer",
                        "Replay passed",
                        "Патч навыка продвинут",
                        List.of("trajectory:1"),
                        List.of(),
                        List.of("OPEN_EVIDENCE", "VIEW_DIFF")
                )
        ), null)));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/orchestrator/agent-runtime/learning/journey/events")
                        .queryParam("runtimeModeId", "AGENT_DEFAULT")
                        .queryParam("artifactType", "SKILL_VERSION")
                        .queryParam("gateVerdict", "PASSED")
                        .queryParam("projectId", "11111111-1111-1111-1111-111111111111")
                        .queryParam("workspaceId", "workspace")
                        .queryParam("hasRollback", "true")
                        .queryParam("hasWarnings", "false")
                        .queryParam("q", "trajectory:1")
                        .queryParam("limit", "25")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items[0].eventType").isEqualTo("ARTIFACT_PROMOTED")
                .jsonPath("$.items[0].candidateId").isEqualTo(candidateId.toString())
                .jsonPath("$.items[0].summary").isEqualTo("Патч навыка продвинут");

        ArgumentCaptor<AgentLearningJourneyQuery> queryCaptor = ArgumentCaptor.forClass(AgentLearningJourneyQuery.class);
        verify(journeyService).events(queryCaptor.capture());
        AgentLearningJourneyQuery query = queryCaptor.getValue();
        assertThat(query.runtimeModeId()).isEqualTo("AGENT_DEFAULT");
        assertThat(query.artifactType()).isEqualTo("SKILL_VERSION");
        assertThat(query.gateVerdict()).isEqualTo("PASSED");
        assertThat(query.projectId()).isEqualTo("11111111-1111-1111-1111-111111111111");
        assertThat(query.workspaceId()).isEqualTo("workspace");
        assertThat(query.hasRollback()).isTrue();
        assertThat(query.hasWarnings()).isFalse();
        assertThat(query.q()).isEqualTo("trajectory:1");
        assertThat(query.limit()).isEqualTo(25);
    }

    @Test
    void followUpDelegatesActionRequestToService() {
        String artifactRef = "skillVersion:" + UUID.randomUUID();
        AgentLearningJourneyDtos.ArtifactDetails details = mock(AgentLearningJourneyDtos.ArtifactDetails.class);
        when(details.scope()).thenReturn(Map.of());
        when(journeyService.details(artifactRef)).thenReturn(Mono.just(details));
        when(journeyService.followUp(eq(artifactRef), any())).thenReturn(Mono.just(new AgentLearningJourneyDtos.ActionResponse(
                artifactRef,
                "CREATE_FOLLOW_UP",
                "QUEUED",
                "Follow-up задача создана в доске задач агентского режима.",
                "task-board:1/task:2",
                UUID.randomUUID(),
                Instant.parse("2026-07-04T10:00:00Z")
        )));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/learning/journey/artifacts/{artifactRef}/follow-up", artifactRef)
                .bodyValue(Map.of(
                        "actor", "ui-reviewer",
                        "title", "Уточнить scope",
                        "reason", "Нужно проверить allowed runtime modes"
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("QUEUED")
                .jsonPath("$.followUpRef").isEqualTo("task-board:1/task:2");

        ArgumentCaptor<AgentLearningJourneyDtos.ActionRequest> requestCaptor =
                ArgumentCaptor.forClass(AgentLearningJourneyDtos.ActionRequest.class);
        verify(journeyService).followUp(eq(artifactRef), requestCaptor.capture());
        assertThat(requestCaptor.getValue().actor()).isEqualTo("qa-user");
        assertThat(requestCaptor.getValue().title()).isEqualTo("Уточнить scope");
        assertThat(requestCaptor.getValue().reason()).isEqualTo("Нужно проверить allowed runtime modes");
    }

    @Test
    void crossScopeArtifactCannotCreateFollowUp() {
        String artifactRef = "skillVersion:" + UUID.randomUUID();
        AgentLearningJourneyDtos.ArtifactDetails details = mock(AgentLearningJourneyDtos.ArtifactDetails.class);
        when(details.scope()).thenReturn(Map.of("projectId", UUID.randomUUID().toString()));
        when(journeyService.details(artifactRef)).thenReturn(Mono.just(details));
        when(scopeAuthorizer.verifyStringScopes(any(), any(), any()))
                .thenReturn(Mono.error(new com.svedentsov.qa.shared.exception.AccessDeniedException("cross scope")));

        webTestClient.post()
                .uri("/api/v1/orchestrator/agent-runtime/learning/journey/artifacts/{artifactRef}/follow-up", artifactRef)
                .bodyValue(Map.of("reason", "test"))
                .exchange()
                .expectStatus().isForbidden();

        verify(journeyService, never()).followUp(any(), any());
    }

    @Test
    void diagnosticsReturnsHealthCounters() {
        when(journeyService.diagnostics()).thenReturn(Mono.just(new AgentLearningJourneyDtos.Diagnostics(
                4,
                2,
                1,
                1,
                Instant.parse("2026-07-04T10:10:00Z"),
                Map.of("ARTIFACT_PROMOTED", 2L),
                Map.of("SKILL_VERSION", 2L),
                List.of("Есть события с предупреждениями: 1.")
        )));

        webTestClient.get()
                .uri("/api/v1/orchestrator/agent-runtime/learning/journey/diagnostics")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.totalEvents").isEqualTo(4)
                .jsonPath("$.activeArtifacts").isEqualTo(2)
                .jsonPath("$.runtimeUsageEvents").isEqualTo(1)
                .jsonPath("$.warningEvents").isEqualTo(1)
                .jsonPath("$.alerts[0]").isEqualTo("Есть события с предупреждениями: 1.");

        verify(journeyService).diagnostics();
    }
}
