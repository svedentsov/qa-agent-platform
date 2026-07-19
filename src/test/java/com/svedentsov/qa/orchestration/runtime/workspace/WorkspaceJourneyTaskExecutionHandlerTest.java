package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Executor;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.*;
import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceJourneyTaskExecutionHandlerTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void workspaceCapabilityNeverFallsBackWhenItsTypedAdapterIsMissing() {
        WorkspaceJourneyTaskExecutionHandler handler = new WorkspaceJourneyTaskExecutionHandler(
                new WorkspaceJourneyCapabilityExecutorRegistry(List.of()), mapper);
        AgentTask task = task();

        assertThat(handler.supports(task)).isTrue();
        StepVerifier.create(handler.execute(task, "worker-1"))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(WorkspaceJourneyCapabilityUnavailableException.class);
                    assertThat(((WorkspaceJourneyCapabilityUnavailableException) error).failureCode())
                            .isEqualTo("J1_WORKSPACE_REQUIREMENT_CONTEXT_ADAPTER_MISSING");
                })
                .verify();
    }

    @Test
    void malformedTypedEnvelopeReturnsStableCodeWithoutTextBasedDispatch() {
        WorkspaceJourneyTaskExecutionHandler handler = new WorkspaceJourneyTaskExecutionHandler(
                new WorkspaceJourneyCapabilityExecutorRegistry(List.of()), mapper);
        AgentTask task = task();
        task.setInputPayload(task.getInputPayload().replace(
                "\"capabilityVersion\":\"1\"", "\"capabilityVersion\":\"not-a-number\""));

        assertThat(handler.supports(task)).isTrue();
        StepVerifier.create(handler.execute(task, "worker-1"))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(WorkspaceJourneyCapabilityUnavailableException.class);
                    assertThat(((WorkspaceJourneyCapabilityUnavailableException) error).failureCode())
                            .isEqualTo("WORKSPACE_JOURNEY_TASK_ENVELOPE_INVALID");
                    assertThat(error.getMessage()).isEqualTo("WORKSPACE_JOURNEY_TASK_ENVELOPE_INVALID");
                })
                .verify();
    }

    @Test
    void explicitAdapterProducesOnlyTheStrictWorkspaceResultShape() {
        Executor executor = new Executor() {
            @Override
            public Binding binding() {
                var capability = WorkspaceRouteCapabilities.REQUIREMENT_ANALYSIS;
                return new Binding(
                        capability.id(), capability.version(), capability.type(), "j1.requirement.adapter");
            }

            @Override
            public Mono<Result> execute(Command command) {
                return Mono.just(new Result(
                        "Typed J1 preparation completed",
                        Map.of("j1.requirement-model", Map.of("snapshotId", "req-17")),
                        Map.of("schema", "PASSED")));
            }
        };
        WorkspaceJourneyTaskExecutionHandler handler = new WorkspaceJourneyTaskExecutionHandler(
                new WorkspaceJourneyCapabilityExecutorRegistry(List.of(executor)), mapper);

        StepVerifier.create(handler.execute(task(), "worker-1"))
                .assertNext(result -> {
                    assertThat(result.completed()).isTrue();
                    JsonNode payload;
                    try {
                        payload = mapper.readTree(result.finalAnswer());
                    } catch (Exception error) {
                        throw new AssertionError(error);
                    }
                    assertThat(payload.fieldNames()).toIterable()
                            .containsExactlyInAnyOrder("summary", "artifacts", "checks");
                    assertThat(payload.path("artifacts").has("j1.requirement-model")).isTrue();
                    assertThat(result.trace().getFirst())
                            .containsEntry("executorId", "j1.requirement.adapter")
                            .containsEntry("capabilityId", "qa.requirements.analyze");
                })
                .verifyComplete();
    }

    @Test
    void authorityIsParsedAsTypedDataAndRemovedFromArbitraryExecutorInput() {
        UUID artifactId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        Executor executor = new Executor() {
            @Override
            public Binding binding() {
                var capability = WorkspaceRouteCapabilities.REQUIREMENT_ANALYSIS;
                return new Binding(
                        capability.id(), capability.version(), capability.type(),
                        "j1.authority-test");
            }

            @Override
            public Mono<Result> execute(Command command) {
                assertThat(command.authority()).isPresent();
                assertThat(command.authority().orElseThrow().contextReferences())
                        .singleElement().satisfies(reference -> {
                            assertThat(reference.artifactId()).isEqualTo(artifactId);
                            assertThat(reference.evidenceId()).isEqualTo(evidenceId);
                            assertThat(reference.schemaVersion()).isEqualTo(1);
                        });
                assertThat(command.input()).doesNotContainKey("workspaceJourneyAuthority");
                assertThat(command.parentArtifacts().references()).isEmpty();
                return Mono.just(new Result(
                        "authority parsed", Map.of("j1.requirement-model", Map.of()),
                        Map.of("schema", "PASSED")));
            }
        };
        WorkspaceJourneyTaskExecutionHandler handler = new WorkspaceJourneyTaskExecutionHandler(
                new WorkspaceJourneyCapabilityExecutorRegistry(List.of(executor)), mapper);
        AgentTask task = task();
        String authority = """
                "workspaceJourneyAuthority":{
                  "schemaVersion":"workspace-journey-authority-v1",
                  "scopeHash":"%s","planHash":"%s","bindingHash":"%s",
                  "contextReferences":[{
                    "kind":"REQUIREMENT_SNAPSHOT","artifactRef":"%s",
                    "artifactId":"%s","artifactType":"qa.context.requirement-snapshot",
                    "schemaVersion":1,"contentHash":"%s","evidenceId":"%s",
                    "evidenceSource":"workspace-evidence-receipt",
                    "verifiedAt":"2026-07-12T10:00:00Z"
                  }]
                },
                """.formatted(
                        "b".repeat(64), "c".repeat(64), "d".repeat(64),
                        artifactId, artifactId, "e".repeat(64), evidenceId);
        task.setInputPayload(task.getInputPayload().replace(
                "\"requiredChecks\"", authority + "\"requiredChecks\""));

        StepVerifier.create(handler.execute(task, "worker-1"))
                .expectNextCount(1)
                .verifyComplete();
    }

    private AgentTask task() {
        AgentTask task = new AgentTask();
        task.setId(UUID.randomUUID());
        task.setInputPayload("""
                {
                  "schemaVersion":"workspace-step-task-v1",
                  "workspaceId":"%s",
                  "runId":"%s",
                  "stepId":"%s",
                  "stepKey":"requirements-and-clarification",
                  "capabilityId":"qa.requirements.analyze",
                  "capabilityVersion":"1",
                  "capabilityType":"SYSTEM_AGENT",
                  "inputHash":"%s",
                  "input":{
                    "query":"Analyze verified requirements",
                    "workspaceTenantId":"tenant-a",
                    "workspaceProjectId":"%s",
                    "sessionId":"%s",
                    "expectedArtifacts":["j1.requirement-model"],
                    "requiredChecks":["schema"]
                  }
                }
                """.formatted(
                        UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                        "a".repeat(64), UUID.randomUUID(), UUID.randomUUID()));
        return task;
    }
}
