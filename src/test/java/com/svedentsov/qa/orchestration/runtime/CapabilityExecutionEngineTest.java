package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;
import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngineTestFactory;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.agent.builder.api.dto.CustomAgentTestRequest;
import com.svedentsov.qa.agent.builder.api.dto.CustomAgentTestResponse;
import com.svedentsov.qa.agent.builder.application.CustomAgentRuntimeService;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.assistant.contract.AssistantSkillInvocation;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationFileDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.approval.AgentRuntimeApprovalService;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeRegistry;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposal;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalRequest;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalService;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalStatus;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalType;
import com.svedentsov.qa.skills.application.SkillRuntimeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CapabilityExecutionEngineTest {

    @Mock
    private AgentPipelineExecutionService orchestratorService;

    @Mock
    private AgentRuntimeRagService ragService;

    @Mock
    private CustomAgentRuntimeService customAgentRuntimeService;

    @Mock
    private AgentSubtaskService subtaskService;

    @Mock
    private SkillRuntimeService skillRuntimeService;

    @Mock
    private AgentRuntimeUpdateProposalService updateProposalService;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private AgentRuntimeApprovalService approvalService;

    @Mock
    private AgentSessionMemoryVectorService sessionMemoryVectorService;

    @Test
    void callAgentInvokesSingleAgentAndMapsPrimaryDetailsText() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        AgentRuntimeCorrelationIds correlationIds = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                ),
                new AgentRuntimeCorrelationIds.TaskId(taskId),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        ).withNewToolCallId();
        AgentRuntimeState state = state(
                catalog(agent("root-cause-analyzer", false)),
                Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlationIds)
        );
        AgentResult result = new AgentResult(
                "root-cause-analyzer",
                AgentResult.Status.SUCCESS,
                "Generic summary",
                Map.of("answer", "RCA complete")
        );

        when(orchestratorService.runSingleAgent(eq("root-cause-analyzer"), any(AgentContext.class)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent("root-cause-analyzer", Map.of("query", "Find RCA"), "explicit"),
                        state,
                        taskId
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo("RCA complete");
                    assertThat(observation.details()).containsEntry("agentName", "root-cause-analyzer");
                })
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("root-cause-analyzer"), contextCaptor.capture());
        assertThat(contextCaptor.getValue().sessionId())
                .isEqualTo(correlationIds.sessionId())
                .isNotEqualTo(taskId);
        assertThat(AgentRuntimeCorrelationIds.from(contextCaptor.getValue())).isEqualTo(correlationIds);
        assertThat(contextCaptor.getValue().payload())
                .containsEntry("taskId", taskId)
                .containsKey("agentRuntimeDecision")
                .containsKey("runtimeArguments");
    }

    @Test
    void callAgentExtractsTestCaseIdForTmsTestCaseAgentFromNaturalQuery() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        UUID testCaseId = UUID.fromString("31e2c69c-dd66-4d4e-b550-ff0261f298ee");
        String query = "Проанализируй качество тест-кейса " + testCaseId
                + " через агента test-case-analyzer. Верни score, найденные проблемы и рекомендации.";
        AgentRuntimeState state = state(catalog(agent("test-case-analyzer", false)));
        AgentResult result = new AgentResult(
                "test-case-analyzer",
                AgentResult.Status.SUCCESS,
                "Analysis complete",
                Map.of("answer", "score=60")
        );

        when(orchestratorService.runSingleAgent(eq("test-case-analyzer"), any(AgentContext.class)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent(
                                "test-case-analyzer",
                                Map.of("query", query, "explicitAgentCall", true),
                                "explicit test-case agent call"
                        ),
                        state,
                        taskId
                ))
                .assertNext(observation -> assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS))
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("test-case-analyzer"), contextCaptor.capture());
        @SuppressWarnings("unchecked")
        Map<String, Object> runtimeArguments = (Map<String, Object>) contextCaptor.getValue().payload().get("runtimeArguments");
        assertThat(contextCaptor.getValue().payload())
                .containsEntry("testCaseId", testCaseId.toString());
        assertThat(runtimeArguments).containsEntry("query", query);
    }

    @Test
    void callAgentDoesNotTreatProjectIdAsTestCaseIdForDraftCreationAgent() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        UUID projectId = UUID.fromString("798dd840-b2a0-48dc-b2e7-aa141400e1ca");
        String query = "Через агента test-case-draft-generator "
                + "создай в проекте " + projectId
                + " черновой тест-кейс "
                + "с названием \"development-operator explicit draft\".";
        AgentRuntimeState state = state(catalog(agent("test-case-draft-generator", false)));
        AgentResult result = new AgentResult(
                "test-case-draft-generator",
                AgentResult.Status.SUCCESS,
                "Draft created",
                Map.of("answer", "created")
        );

        when(orchestratorService.runSingleAgent(eq("test-case-draft-generator"), any(AgentContext.class)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent(
                                "test-case-draft-generator",
                                Map.of("query", query, "explicitAgentCall", true),
                                "explicit draft creation"
                        ),
                        state,
                        taskId
                ))
                .assertNext(observation -> assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS))
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("test-case-draft-generator"), contextCaptor.capture());
        assertThat(contextCaptor.getValue().payload())
                .containsEntry("projectId", projectId.toString())
                .doesNotContainKey("testCaseId");
    }

    @Test
    void callAgentExtractsArchConsistencyPayloadFromRussianQuery() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        String principles = "Контроллеры не должны содержать бизнес-логику; runtime orchestration не должен зависеть от UI";
        String changedFile = "src/main/java/com/svedentsov/qa/orchestration/runtime/AgentRuntimeService.java";
        String query = "Через агента arch-consistency-mapper выполни проверку. "
                + "Параметры для агента: architecturePrinciples = \"" + principles
                + "\"; changedFiles = [\"" + changedFile + "\"]; newRef = \"HEAD\". Это не dry-run.";
        AgentRuntimeState state = state(catalog(agent("arch-consistency-mapper", false)));
        AgentResult result = new AgentResult(
                "arch-consistency-mapper",
                AgentResult.Status.SUCCESS,
                "Architecture consistency complete",
                Map.of("answer", "overallStatus=FALLBACK_REVIEW_REQUIRED")
        );

        when(orchestratorService.runSingleAgent(eq("arch-consistency-mapper"), any(AgentContext.class)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent(
                                "arch-consistency-mapper",
                                Map.of("query", query, "explicitAgentCall", true),
                                "explicit arch consistency mapper call"
                        ),
                        state,
                        taskId
                ))
                .assertNext(observation -> assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS))
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("arch-consistency-mapper"), contextCaptor.capture());
        assertThat(contextCaptor.getValue().payload())
                .containsEntry("architecturePrinciples", principles)
                .containsEntry("changedFiles", List.of(changedFile))
                .containsEntry("newRef", "HEAD");
    }

    @Test
    void callAgentExtractsPerformancePredictorPayloadFromRussianQuery() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        String changedFile = "src/main/java/com/svedentsov/qa/orchestration/runtime/AgentRuntimeService.java";
        String query = "Через агента performance-predictor выполни реальный прогноз. "
                + "Параметры для агента: changedFiles = [\"" + changedFile
                + "\"]; newRef = \"HEAD\". Верни filePath, riskLevel и predictedLatencyIncrease.";
        AgentRuntimeState state = state(catalog(agent("performance-predictor", false)));
        AgentResult result = new AgentResult(
                "performance-predictor",
                AgentResult.Status.SUCCESS,
                "Performance impact forecast complete",
                Map.of("answer", "riskLevel=LOW")
        );

        when(orchestratorService.runSingleAgent(eq("performance-predictor"), any(AgentContext.class)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent(
                                "performance-predictor",
                                Map.of("query", query, "explicitAgentCall", true),
                                "explicit performance predictor call"
                        ),
                        state,
                        taskId
                ))
                .assertNext(observation -> assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS))
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("performance-predictor"), contextCaptor.capture());
        assertThat(contextCaptor.getValue().payload())
                .containsEntry("changedFiles", List.of(changedFile))
                .containsEntry("newRef", "HEAD");
    }

    @Test
    void callAgentExtractsGeoLegalPayloadFromRussianQuery() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        String changedFile = "src/main/java/com/svedentsov/qa/orchestration/runtime/AgentRuntimeService.java";
        String query = "Через агента geo-legal-navigator выполни реальную проверку соответствия кода. "
                + "Параметры для агента: jurisdiction = \"EU GDPR\"; changedFiles = [\"" + changedFile
                + "\"]; newRef = \"HEAD\". Верни jurisdiction, overallStatus и findings.";
        AgentRuntimeState state = state(catalog(agent("geo-legal-navigator", false)));
        AgentResult result = new AgentResult(
                "geo-legal-navigator",
                AgentResult.Status.SUCCESS,
                "Geo-legal review completed",
                Map.of("answer", "overallStatus=FALLBACK_REVIEW_REQUIRED")
        );

        when(orchestratorService.runSingleAgent(eq("geo-legal-navigator"), any(AgentContext.class)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent(
                                "geo-legal-navigator",
                                Map.of("query", query, "explicitAgentCall", true),
                                "explicit geo legal navigator call"
                        ),
                        state,
                        taskId
                ))
                .assertNext(observation -> assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS))
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("geo-legal-navigator"), contextCaptor.capture());
        assertThat(contextCaptor.getValue().payload())
                .containsEntry("jurisdiction", "EU GDPR")
                .containsEntry("changedFiles", List.of(changedFile))
                .containsEntry("newRef", "HEAD");
    }

    @Test
    void callAgentBuildsSprintPlannerBugPatternReportFromExtractedFields() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        Map<String, Object> callbackCluster = Map.of(
                "name", "3ds-callback",
                "count", 5,
                "severity", "high",
                "recommendation", "починить идемпотентность callback"
        );
        AgentRuntimeState state = state(catalog(agentWithContract(
                "sprint-planner",
                false,
                List.of("bugPatternReport")
        )));
        AgentResult result = new AgentResult(
                "sprint-planner",
                AgentResult.Status.SUCCESS,
                "Sprint plan completed",
                Map.of("answer", "sprintGoal=Reduce payment regressions")
        );

        when(orchestratorService.runSingleAgent(eq("sprint-planner"), any(AgentContext.class)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent(
                                "sprint-planner",
                                Map.of(
                                        "query", "Через агента sprint-planner составь план спринта.",
                                        "summary", "Регрессии платежного callback доминируют в production дефектах",
                                        "clusters", List.of(callbackCluster),
                                        "recommendedFocus", List.of("callback idempotency"),
                                        "explicitAgentCall", true
                                ),
                                "explicit sprint planner call"
                        ),
                        state,
                        taskId
                ))
                .assertNext(observation -> assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS))
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("sprint-planner"), contextCaptor.capture());
        assertThat(contextCaptor.getValue().payload()).containsKey("bugPatternReport");
        assertThat(contextCaptor.getValue().payload().get("bugPatternReport"))
                .isInstanceOfSatisfying(Map.class, report -> assertThat(report)
                        .containsEntry("summary", "Регрессии платежного callback доминируют в production дефектах")
                        .containsEntry("clusters", List.of(callbackCluster))
                        .containsEntry("recommendedFocus", List.of("callback idempotency")));
    }

    @Test
    void executeApprovedCannotBypassRuntimeModeDenial() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        AgentRuntimeModeSpec mode = new AgentRuntimeModeRegistry().required(AgentRuntimeModeRegistry.ARCHITECT_PLAN);
        AgentRuntimeState state = state(catalogWithMode(mode, agent("architecture-review-synthesizer", false)));

        StepVerifier.create(engine.executeApproved(
                        AgentRuntimeDecision.callAgent("autonomous-developer", Map.of("query", "commit fix"), "approved bypass"),
                        state,
                        UUID.randomUUID(),
                        "approval-1"
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.details())
                            .containsEntry("status", "DENIED_BY_MODE")
                            .containsEntry("reason", "TARGET_NOT_AVAILABLE_IN_MODE_CATALOG")
                            .containsEntry("modeId", AgentRuntimeModeRegistry.ARCHITECT_PLAN)
                            .containsEntry("decisionType", AgentRuntimeDecisionType.CALL_AGENT.name())
                            .containsEntry("target", "autonomous-developer");
                    assertThat(observation.details().get("modeFingerprint").toString()).startsWith("mode_");
                })
                .verifyComplete();

        verify(orchestratorService, never()).runSingleAgent(any(String.class), any(AgentContext.class));
    }

    @Test
    void callAgentAddsLegacyContractDefaultsForDelegatedRuntimeChild() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        String query = "Run read-only child checklist for parallel comparison";
        String subtask = "Compare child results for COMPLEX_E2E_PARALLEL_FIX";
        AgentRuntimeState state = state(
                catalog(agent("read-only-checklist", false)),
                Map.of("subtask", subtask)
        );
        AgentResult result = new AgentResult(
                "read-only-checklist",
                AgentResult.Status.SUCCESS,
                "Read-only checklist complete",
                Map.of("answer", "checklist ok")
        );

        when(orchestratorService.runSingleAgent(eq("read-only-checklist"), any(AgentContext.class)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent("read-only-checklist", Map.of("query", query), "delegated child"),
                        state,
                        taskId
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo("checklist ok");
                })
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("read-only-checklist"), contextCaptor.capture());
        Map<String, Object> payload = contextCaptor.getValue().payload();
        assertThat(payload)
                .containsEntry("question", query)
                .containsKey("context")
                .containsKey("agentRuntimeDecision")
                .containsKey("runtimeArguments")
                .doesNotContainKeys("userQuestion", "technicalContext");
        assertThat(castMap(payload.get("context")))
                .containsEntry("route", "agent-runtime-call-agent")
                .containsEntry("target", "read-only-checklist")
                .containsEntry("subtask", subtask);
    }

    @Test
    void capabilityExecutionRunsThroughMiddlewareChainAndRecordsTraceSafeMetadata() {
        AgentRuntimeMiddleware middleware = new AgentRuntimeMiddleware() {
            @Override
            public String name() {
                return "test-middleware";
            }

            @Override
            public Mono<AgentRuntimeObservation> aroundCapabilityCall(
                    AgentRuntimeDecision decision,
                    AgentRuntimeState state,
                    UUID taskId,
                    RuntimeCapabilityExecution next
            ) {
                return next.execute().map(observation -> {
                    Map<String, Object> details = new java.util.LinkedHashMap<>(observation.details());
                    details.put("middlewareTouched", true);
                    return new AgentRuntimeObservation(
                            observation.capabilityName(),
                            observation.status(),
                            observation.summary(),
                            details,
                            observation.messageRole(),
                            observation.messageName(),
                            observation.messageContent(),
                            observation.plannerMessageContent()
                    );
                });
            }
        };
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(middleware)
        );

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.capabilitySearch(Map.of("query", "root"), "search"),
                        state(catalog(agent("root-cause-analyzer", false))),
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.details()).containsEntry("middlewareTouched", true);
                    Map<?, ?> middlewareTrace = (Map<?, ?>) observation.details().get("middlewareTrace");
                    assertThat(middlewareTrace.get("count")).isEqualTo(1);
                    assertThat(middlewareTrace.get("redacted")).isEqualTo(true);
                    assertThat(middlewareTrace.get("names").toString()).contains("test-middleware");
                })
                .verifyComplete();
    }

    @Test
    void middlewareCanReturnDeterministicBlockObservation() {
        AgentRuntimeMiddleware middleware = new AgentRuntimeMiddleware() {
            @Override
            public String name() {
                return "blocking-middleware";
            }

            @Override
            public Mono<AgentRuntimeObservation> aroundCapabilityCall(
                    AgentRuntimeDecision decision,
                    AgentRuntimeState state,
                    UUID taskId,
                    RuntimeCapabilityExecution next
            ) {
                return Mono.just(new AgentRuntimeObservation(
                        decision.type().name(),
                        AgentRuntimeObservation.Status.UNSUPPORTED,
                        "Вызов заблокирован middleware.",
                        Map.of("blockedByMiddleware", true),
                        "tool",
                        "runtime_middleware_block",
                        "Вызов заблокирован middleware.",
                        "Вызов заблокирован middleware."
                ));
            }
        };
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(middleware)
        );

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.capabilitySearch(Map.of("query", "root"), "search"),
                        state(catalog(agent("root-cause-analyzer", false))),
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.UNSUPPORTED);
                    assertThat(observation.details()).containsEntry("blockedByMiddleware", true);
                    assertThat(observation.details().get("middlewareTrace").toString()).contains("blocking-middleware");
                })
                .verifyComplete();
    }

    @Test
    void largeCapabilityOutputBecomesArtifactBackedObservation() {
        String largeAnswer = "A".repeat(5_000);
        AgentRuntimeArtifact storedArtifact = artifactFor(largeAnswer, "runtime-artifact-v2-engine-large");
        AgentRuntimeArtifactStore artifactStore = mock(AgentRuntimeArtifactStore.class);
        when(artifactStore.store(any(), any(), any(), any())).thenReturn(storedArtifact);
        when(artifactStore.find(storedArtifact.artifactId())).thenReturn(storedArtifact);
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                artifactStore
        );
        UUID taskId = UUID.randomUUID();
        AgentRuntimeState state = state(catalog(agent("root-cause-analyzer", false)));
        AgentResult result = new AgentResult(
                "root-cause-analyzer",
                AgentResult.Status.SUCCESS,
                largeAnswer,
                Map.of("answer", largeAnswer)
        );

        when(orchestratorService.runSingleAgent(eq("root-cause-analyzer"), any(AgentContext.class)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent("root-cause-analyzer", Map.of("query", "Find RCA"), "explicit"),
                        state,
                        taskId
                ))
                .assertNext(observation -> {
                    assertThat(observation.details()).containsEntry("artifactBacked", true);
                    assertThat(observation.details()).containsEntry("artifactRawContentInTrace", false);
                    String artifactId = observation.details().get("artifactId").toString();
                    assertThat(artifactId).startsWith("runtime-artifact-");
                    assertThat(observation.messageContent()).contains(artifactId);
                    assertThat(observation.messageContent().length()).isLessThan(1_400);
                    AgentRuntimeArtifact artifact = artifactStore.find(artifactId);
                    assertThat(artifact).isNotNull();
                    assertThat(artifact.originalLength()).isEqualTo(largeAnswer.length());
                    assertThat(artifact.contentHash()).isEqualTo(observation.details().get("artifactContentHash"));
                })
                .verifyComplete();
    }

    @Test
    void aggregateCapabilityOutputBudgetBacksLaterObservationWithArtifact() {
        String moderateAnswer = "B".repeat(1_200);
        AgentRuntimeArtifact storedArtifact = artifactFor(moderateAnswer, "runtime-artifact-v2-engine-aggregate");
        AgentRuntimeArtifactStore artifactStore = mock(AgentRuntimeArtifactStore.class);
        when(artifactStore.store(any(), any(), any(), any())).thenReturn(storedArtifact);
        when(artifactStore.find(storedArtifact.artifactId())).thenReturn(storedArtifact);
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                artifactStore
        );
        UUID taskId = UUID.randomUUID();
        AgentRuntimeState baseState = state(catalog(agent("root-cause-analyzer", false)));
        AgentRuntimeObservation previousObservation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "previous",
                Map.of(),
                "tool",
                "CALL_RAG",
                "P".repeat(11_200),
                "P".repeat(11_200)
        );
        AgentRuntimeState state = new AgentRuntimeState(
                baseState.request(),
                baseState.context(),
                baseState.catalog(),
                List.of(previousObservation),
                1
        );
        AgentResult result = new AgentResult(
                "root-cause-analyzer",
                AgentResult.Status.SUCCESS,
                moderateAnswer,
                Map.of("answer", moderateAnswer)
        );

        when(orchestratorService.runSingleAgent(eq("root-cause-analyzer"), any(AgentContext.class)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent("root-cause-analyzer", Map.of("query", "Find RCA"), "explicit"),
                        state,
                        taskId
                ))
                .assertNext(observation -> {
                    assertThat(observation.details())
                            .containsEntry("artifactBacked", true)
                            .containsEntry("artifactReason", "aggregate_turn_output_budget")
                            .containsEntry("aggregateOutputBudgetApplied", true)
                            .containsEntry("aggregateOutputBudgetChars", 12_000)
                            .containsEntry("aggregateOutputCharsBefore", 11_200)
                            .containsEntry("aggregateOutputCharsAfter", 12_400);
                    String artifactId = observation.details().get("artifactId").toString();
                    assertThat(artifactStore.find(artifactId).originalLength()).isEqualTo(moderateAnswer.length());
                    assertThat(observation.messageContent()).contains(artifactId);
                })
                .verifyComplete();
    }

    @Test
    @SuppressWarnings("unchecked")
    void callAgentCarriesProviderToolCallMetadataIntoRuntimeContext() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        AgentRuntimeState state = state(catalog(agent("root-cause-analyzer", false)));
        AgentResult result = new AgentResult(
                "root-cause-analyzer",
                AgentResult.Status.SUCCESS,
                "RCA complete",
                Map.of()
        );

        when(orchestratorService.runSingleAgent(eq("root-cause-analyzer"), any(AgentContext.class)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent(
                                "root-cause-analyzer",
                                Map.of(
                                        "query", "Find RCA",
                                        "providerNativeToolCall", true,
                                        "providerToolCallId", "call_planner_001",
                                        "providerToolName", "CALL_AGENT",
                                        "providerResponseId", "resp_planner_001",
                                        "providerResponseItemId", "fc_planner_001"
                                ),
                                "нативный вызов инструмента провайдера call_planner_001"
                        ),
                        state,
                        taskId
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details())
                            .containsEntry("providerToolCallId", "call_planner_001")
                            .containsEntry("providerToolName", "CALL_AGENT")
                            .containsEntry("providerResponseId", "resp_planner_001")
                            .containsEntry("providerResponseItemId", "fc_planner_001");
                    assertThat(observation.messageLike())
                            .containsEntry("role", "tool")
                            .containsEntry("tool_call_id", "call_planner_001")
                            .containsEntry("providerToolName", "CALL_AGENT")
                            .containsEntry("providerResponseId", "resp_planner_001")
                            .containsEntry("providerResponseItemId", "fc_planner_001");
                    assertThat(observation.plannerMessageLike())
                            .containsEntry("tool_call_id", "call_planner_001")
                            .containsEntry("providerToolName", "CALL_AGENT")
                            .containsEntry("providerResponseId", "resp_planner_001")
                            .containsEntry("providerResponseItemId", "fc_planner_001");
                })
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("root-cause-analyzer"), contextCaptor.capture());
        Map<String, Object> decisionDetails = (Map<String, Object>) contextCaptor.getValue()
                .payload()
                .get("agentRuntimeDecision");
        assertThat(decisionDetails)
                .containsEntry("type", "CALL_AGENT")
                .containsEntry("target", "root-cause-analyzer")
                .containsEntry("providerNativeToolCall", true)
                .containsEntry("providerToolCallId", "call_planner_001")
                .containsEntry("providerToolName", "CALL_AGENT")
                .containsEntry("providerResponseId", "resp_planner_001")
                .containsEntry("providerResponseItemId", "fc_planner_001");
    }

    @Test
    void callAgentCreatesPendingApprovalInsteadOfInvokingApprovalGatedAgent() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService,
                chatMessageRepository,
                approvalService
        );
        UUID taskId = UUID.randomUUID();
        AgentRuntimeState state = state(catalog(agent("curation-action", true)));
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "curation-action",
                Map.of("query", "Create a curation ticket"),
                "side effect"
        );
        PendingApproval approval = PendingApproval.builder()
                .id("approval-123")
                .status(ApprovalStatus.PENDING)
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();

        when(approvalService.createPendingApproval(any(AgentCapability.class), eq(decision), eq(state), eq(taskId)))
                .thenReturn(Mono.just(approval));

        StepVerifier.create(engine.execute(decision, state, taskId))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.PENDING_APPROVAL);
                    assertThat(observation.capabilityName()).isEqualTo("curation-action");
                    assertThat(observation.messageName()).isEqualTo("approval_required");
                    assertThat(observation.summary()).contains("Требуется подтверждение");
                    assertThat(observation.details())
                            .containsEntry("approvalRequired", true)
                            .containsEntry("sideEffectBlocked", true)
                            .containsEntry("approvalId", "approval-123")
                            .containsEntry("target", "curation-action");
                })
                .verifyComplete();

        verify(orchestratorService, never()).runSingleAgent(eq("curation-action"), any(AgentContext.class));
        verify(approvalService).createPendingApproval(any(AgentCapability.class), eq(decision), eq(state), eq(taskId));
    }

    @Test
    void callAgentDryRunBypassesApprovalGateAndRunsSafeValidation() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService,
                chatMessageRepository,
                approvalService
        );
        UUID taskId = UUID.randomUUID();
        AgentRuntimeState state = state(catalog(agent("curation-action", true)));
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "curation-action",
                Map.of("query", "Validate curation ticket", "dryRun", true),
                "dry run"
        );
        AgentResult agentResult = new AgentResult(
                "curation-action",
                AgentResult.Status.SUCCESS,
                "Dry run completed. Jira curation ticket was not created.",
                Map.of("dryRun", true)
        );

        when(orchestratorService.runSingleAgent(eq("curation-action"), any(AgentContext.class)))
                .thenReturn(Mono.just(agentResult));

        StepVerifier.create(engine.execute(decision, state, taskId))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.capabilityName()).isEqualTo("curation-action");
                    assertThat(observation.summary()).contains("Dry run completed");
                    assertThat(observation.details()).doesNotContainKey("approvalRequired");
                })
                .verifyComplete();

        verify(orchestratorService).runSingleAgent(eq("curation-action"), any(AgentContext.class));
        verify(approvalService, never()).createPendingApproval(any(AgentCapability.class), any(), any(), any());
    }

    @Test
    void callAgentMapsPendingAgentResultToPendingApprovalObservation() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService,
                chatMessageRepository,
                approvalService
        );
        UUID taskId = UUID.randomUUID();
        AgentRuntimeState state = state(catalog(agent("human-in-the-loop-gate", false)));
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "human-in-the-loop-gate",
                Map.of("actionToApprove", "Approve patch"),
                "approval gate"
        );
        AgentResult agentResult = new AgentResult(
                "human-in-the-loop-gate",
                AgentResult.Status.PENDING,
                "Approval request created. ID: approval-123.",
                Map.of("approvalId", "approval-123", "status", "PENDING")
        );

        when(orchestratorService.runSingleAgent(eq("human-in-the-loop-gate"), any(AgentContext.class)))
                .thenReturn(Mono.just(agentResult));

        StepVerifier.create(engine.execute(decision, state, taskId))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.PENDING_APPROVAL);
                    assertThat(observation.capabilityName()).isEqualTo("human-in-the-loop-gate");
                    assertThat(observation.summary()).contains("Approval request created");
                    assertThat(observation.details())
                            .containsEntry("agentName", "human-in-the-loop-gate")
                            .containsEntry("approvalId", "approval-123")
                            .containsKey("resultDetails");
                })
                .verifyComplete();

        verify(orchestratorService).runSingleAgent(eq("human-in-the-loop-gate"), any(AgentContext.class));
        verify(approvalService, never()).createPendingApproval(any(AgentCapability.class), any(), any(), any());
    }

    @Test
    void approvalPersistenceFailureStillBlocksSideEffectAsPendingApproval() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService,
                chatMessageRepository,
                approvalService
        );
        UUID taskId = UUID.randomUUID();
        Map<String, Object> sideEffectCheckpoint = Map.of(
                "checkpointId", "checkpoint-1",
                "checkpointType", "pre_side_effect",
                "storage", "pending_approvals.context",
                "persistedBeforeMutation", true,
                "payloadRedacted", true
        );
        AgentRuntimeState state = state(catalog(pipeline("knowledge-ci-cd-pipeline", true)), Map.of(
                "sideEffectCheckpoint", sideEffectCheckpoint,
                "sideEffectCheckpointId", "checkpoint-1",
                "sideEffectCheckpointPersisted", true,
                "sideEffectCheckpointSource", "pending_approvals.context"
        ));
        AgentRuntimeDecision decision = AgentRuntimeDecision.callPipeline(
                "knowledge-ci-cd-pipeline",
                Map.of("query", "run gated pipeline"),
                "side effect"
        );

        when(approvalService.createPendingApproval(any(AgentCapability.class), eq(decision), eq(state), eq(taskId)))
                .thenReturn(Mono.error(new IllegalStateException("db unavailable")));

        StepVerifier.create(engine.execute(decision, state, taskId))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.PENDING_APPROVAL);
                    assertThat(observation.messageName()).isEqualTo("approval_required");
                    assertThat(observation.details())
                            .containsEntry("approvalRequired", true)
                            .containsEntry("sideEffectBlocked", true)
                            .containsEntry("approvalPersisted", false)
                            .containsEntry("approvalPersistenceError", true)
                            .containsEntry("errorType", "IllegalStateException");
                    assertThat(observation.details().get("approvalId").toString()).startsWith("volatile-");
                })
                .verifyComplete();

        verify(orchestratorService, never()).runPipeline(eq("knowledge-ci-cd-pipeline"), any(AgentContext.class), eq(taskId));
    }

    @Test
    void executeApprovedBypassesApprovalGateAndRunsSideEffectOnce() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService,
                chatMessageRepository,
                approvalService
        );
        UUID taskId = UUID.randomUUID();
        Map<String, Object> sideEffectCheckpoint = Map.of(
                "checkpointId", "checkpoint-1",
                "checkpointType", "pre_side_effect",
                "storage", "pending_approvals.context",
                "persistedBeforeMutation", true,
                "payloadRedacted", true
        );
        AgentRuntimeModeSpec mode = new AgentRuntimeModeRegistry().required(AgentRuntimeModeRegistry.AGENT_DEFAULT);
        AgentRuntimeState state = state(catalogWithMode(mode, pipeline("knowledge-ci-cd-pipeline", true)), Map.of(
                "sideEffectCheckpoint", sideEffectCheckpoint,
                "sideEffectCheckpointId", "checkpoint-1",
                "sideEffectCheckpointPersisted", true,
                "sideEffectCheckpointSource", "pending_approvals.context"
        ));
        AgentRuntimeDecision decision = AgentRuntimeDecision.callPipeline(
                "knowledge-ci-cd-pipeline",
                Map.of("query", "run gated pipeline"),
                "approved"
        );
        AgentResult pipelineResult = new AgentResult(
                "knowledge-ci-cd-pipeline",
                AgentResult.Status.SUCCESS,
                "Pipeline side effect completed",
                Map.of()
        );

        when(orchestratorService.runPipelineApproved(
                eq("knowledge-ci-cd-pipeline"),
                any(AgentContext.class),
                eq(taskId),
                eq("approval-123")
        ))
                .thenReturn(Mono.just(List.of(pipelineResult)));

        StepVerifier.create(engine.executeApproved(decision, state, taskId, "approval-123"))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo("Pipeline side effect completed");
                    assertThat(observation.details())
                            .containsEntry("approvalSatisfied", true)
                            .containsEntry("approvalId", "approval-123")
                            .containsEntry("sideEffectCheckpointPersisted", true)
                            .containsEntry("sideEffectCheckpointBeforeMutation", true)
                            .containsEntry("sideEffectCheckpointPayloadRedacted", true)
                            .containsEntry("sideEffectCheckpointId", "checkpoint-1")
                            .containsEntry("sideEffectCheckpointSource", "pending_approvals.context");
                })
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(approvalService, never()).createPendingApproval(any(AgentCapability.class), any(), any(), any());
        verify(orchestratorService).runPipelineApproved(
                eq("knowledge-ci-cd-pipeline"),
                contextCaptor.capture(),
                eq(taskId),
                eq("approval-123")
        );
        verify(orchestratorService, never()).runPipeline(
                eq("knowledge-ci-cd-pipeline"),
                any(AgentContext.class),
                eq(taskId)
        );
        assertThat(contextCaptor.getValue().payload())
                .containsEntry("sideEffectCheckpointId", "checkpoint-1")
                .containsEntry("sideEffectCheckpointPersisted", true)
                .containsKey("sideEffectCheckpoint");
    }

    @Test
    void callRagDelegatesToSideEffectFreeRuntimeRagService() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(Map.of("query", "Find docs"), "need evidence");
        AgentRuntimeState state = state(catalog());
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "Evidence found",
                Map.of("sourceCount", 1)
        );

        when(ragService.retrieve(decision, state)).thenReturn(Mono.just(observation));

        StepVerifier.create(engine.execute(decision, state, UUID.randomUUID()))
                .expectNext(observation)
                .verifyComplete();
    }

    @Test
    void capabilitySearchFindsDeferrablePipelineByQueryAndTag() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        AgentRuntimeState state = state(catalog(
                List.of(agent("root-cause-analyzer", false)),
                List.of(pipeline("release-readiness-pipeline", false), toolAgent("bug-report-summarizer"))
        ));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.capabilitySearch(Map.of(
                                "query", "release readiness",
                                "tag", "pipeline"
                        ), "discover pipeline"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo("Найдено возможностей: 1.");
                    List<?> matches = (List<?>) observation.details().get("matches");
                    assertThat(matches).hasSize(1);
                    Map<String, Object> match = capabilityMatch(matches);
                    assertThat(match)
                            .containsEntry("name", "release-readiness-pipeline")
                            .containsEntry("type", AgentCapabilityType.PIPELINE.name())
                            .containsEntry("deferrable", true);
                })
                .verifyComplete();
    }

    @Test
    void capabilitySearchFindsDeferrableToolByType() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        AgentRuntimeState state = state(catalog(
                List.of(agent("root-cause-analyzer", false)),
                List.of(toolAgent("bug-report-summarizer"), pipeline("release-readiness-pipeline", false))
        ));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.capabilitySearch(Map.of("type", "TOOL_AGENT"), "discover tool"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    List<?> matches = (List<?>) observation.details().get("matches");
                    assertThat(matches).hasSize(1);
                    Map<String, Object> match = capabilityMatch(matches);
                    assertThat(match)
                            .containsEntry("name", "bug-report-summarizer")
                            .containsEntry("type", AgentCapabilityType.TOOL_AGENT.name());
                })
                .verifyComplete();
    }

    @Test
    void capabilityDescribeReturnsScopedSafeCapabilityDetails() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        AgentRuntimeState state = state(catalog(customAgent("custom-qa")));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.capabilityDescribe("custom-qa", "inspect before call"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).contains("Возможность custom-qa");
                    assertThat(observation.details())
                            .containsEntry("name", "custom-qa")
                            .containsEntry("type", AgentCapabilityType.CUSTOM_AGENT.name());
                    assertThat(castMap(observation.details().get("metadata")))
                            .containsEntry("id", "custom-qa");
                    assertThat(observation.details().toString()).doesNotContain("prompt");
                })
                .verifyComplete();
    }

    @Test
    void sessionSearchReturnsPlannerOnlyHistoryContentAndRedactsTrace() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        AgentRuntimeState state = state(
                catalog(),
                List.of(),
                List.of(
                        new MessageDto("USER", "Please remember the payment retry policy: SECRET_SESSION_CONTEXT"),
                        new MessageDto("ASSISTANT", "Stored the retry policy context."),
                        new MessageDto("USER", "Unrelated note about smoke tests")
                )
        );
        AgentContextReferences references = new AgentContextReferences(
                List.of(new AgentContextReference(
                        "ctxref-session",
                        AgentContextReferenceType.SESSION,
                        "tenant:test|project:test|session:" + state.request().sessionId(),
                        state.request().sessionId().toString(),
                        "session:" + state.request().sessionId(),
                        "hash-session",
                        "version-session",
                        "request-session",
                        "ALLOWED_REFERENCE_ONLY",
                        Map.of("sessionScoped", true)
                )),
                1,
                false,
                "session-reference-set-hash"
        );
        state = new AgentRuntimeState(
                state.request(),
                new AgentContext(state.context().sessionId(), state.context().traceId(), Map.of(
                        "query", state.request().query(),
                        AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY, references
                )),
                state.catalog(),
                state.observations(),
                state.iteration()
        );

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.sessionSearch(Map.of("query", "payment retry", "limit", 2), "need prior context"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details())
                            .containsEntry("count", 2)
                            .containsEntry("contentRedacted", true)
                            .containsEntry("contextReferenceSetHash", "session-reference-set-hash")
                            .containsEntry("contextReferenceCount", 1)
                            .containsEntry("contextReferencesRawContentIncluded", false);
                    assertThat(observation.messageLike().get("content").toString())
                            .doesNotContain("SECRET_SESSION_CONTEXT");
                    assertThat(observation.details().toString())
                            .doesNotContain("SECRET_SESSION_CONTEXT");
                    assertThat(observation.plannerMessageLike().get("content").toString())
                            .contains("payment retry", AgentRuntimeRedactor.REDACTED)
                            .doesNotContain("SECRET_SESSION_CONTEXT");
                })
                .verifyComplete();
    }

    @Test
    void sessionSearchUsesPersistedSessionHistoryAndRedactsTrace() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService,
                chatMessageRepository
        );
        AgentRuntimeState state = state(catalog());
        UUID sessionId = state.request().sessionId();
        when(chatMessageRepository.searchBySessionId(eq(sessionId), eq("release blocker"), anyInt()))
                .thenReturn(Flux.empty());
        when(chatMessageRepository.findLatestBySessionId(eq(sessionId), anyInt()))
                .thenReturn(Flux.just(
                        chatMessage(MessageRole.ASSISTANT, "Latest unrelated assistant message"),
                        chatMessage(MessageRole.USER, "Earlier release blocker: SECRET_DB_SESSION_CONTEXT")
                ));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.sessionSearch(Map.of("query", "release blocker", "limit", 2), "need persisted context"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details())
                            .containsEntry("source", "database")
                            .containsEntry("dbBacked", true)
                            .containsEntry("contentRedacted", true)
                            .containsEntry("totalMessages", 2)
                            .containsEntry("count", 1);
                    assertThat(observation.messageLike().get("content").toString())
                            .doesNotContain("SECRET_DB_SESSION_CONTEXT");
                    assertThat(observation.details().toString())
                            .doesNotContain("SECRET_DB_SESSION_CONTEXT");
                    assertThat(observation.plannerMessageLike().get("content").toString())
                            .doesNotContain("SECRET_DB_SESSION_CONTEXT")
                            .contains("release blocker");
                })
                .verifyComplete();
    }

    @Test
    void sessionSearchUsesPersistedSemanticSearchBeforeLatestFallback() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService,
                chatMessageRepository
        );
        AgentRuntimeState state = state(catalog());
        UUID sessionId = state.request().sessionId();
        when(chatMessageRepository.searchBySessionId(eq(sessionId), eq("refund timeout"), anyInt()))
                .thenReturn(Flux.just(
                        chatMessage(MessageRole.USER, "Refund timeout incident: SECRET_SEMANTIC_SESSION_CONTEXT")
                ));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.sessionSearch(Map.of("query", "refund timeout", "limit", 2), "need semantic context"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details())
                            .containsEntry("source", "databaseSemantic")
                            .containsEntry("dbBacked", true)
                            .containsEntry("contentRedacted", true)
                            .containsEntry("count", 1);
                    assertThat(observation.messageLike().get("content").toString())
                            .doesNotContain("SECRET_SEMANTIC_SESSION_CONTEXT");
                    assertThat(observation.details().toString())
                            .doesNotContain("SECRET_SEMANTIC_SESSION_CONTEXT");
                    assertThat(observation.plannerMessageLike().get("content").toString())
                            .doesNotContain("SECRET_SEMANTIC_SESSION_CONTEXT")
                            .contains("refund timeout");
                })
                .verifyComplete();

        verify(chatMessageRepository, never()).findLatestBySessionId(eq(sessionId), anyInt());
    }

    @Test
    void sessionSearchUsesVectorMemoryBeforePersistedSemanticSearch() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService,
                chatMessageRepository,
                sessionMemoryVectorService
        );
        AgentRuntimeState state = state(catalog());
        UUID sessionId = state.request().sessionId();
        when(sessionMemoryVectorService.search(eq(sessionId), eq("semantic hint"), eq(""), eq(2)))
                .thenReturn(Mono.just(List.of(new AgentSessionMemoryVectorMatch(
                        UUID.randomUUID().toString(),
                        "chat-message:vector-1",
                        "ASSISTANT",
                        "Vector memory contains SECRET_VECTOR_SESSION_CONTEXT",
                        0.8734d
                ))));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.sessionSearch(Map.of("query", "semantic hint", "limit", 2), "need vector context"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details())
                            .containsEntry("source", "databaseVector")
                            .containsEntry("dbBacked", true)
                            .containsEntry("vectorBacked", true)
                            .containsEntry("contentRedacted", true)
                            .containsEntry("count", 1);
                    assertThat(observation.details().toString())
                            .contains("semanticScore=0.873")
                            .doesNotContain("SECRET_VECTOR_SESSION_CONTEXT");
                    assertThat(observation.messageLike().get("content").toString())
                            .doesNotContain("SECRET_VECTOR_SESSION_CONTEXT");
                    assertThat(observation.plannerMessageLike().get("content").toString())
                            .doesNotContain("SECRET_VECTOR_SESSION_CONTEXT")
                            .contains("векторный ранг 0");
                })
                .verifyComplete();

        verify(chatMessageRepository, never()).searchBySessionId(eq(sessionId), any(), anyInt());
        verify(chatMessageRepository, never()).findLatestBySessionId(eq(sessionId), anyInt());
    }

    @Test
    void sessionSearchFallsBackToPersistedSemanticSearchWhenVectorMemoryFails() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService,
                chatMessageRepository,
                sessionMemoryVectorService
        );
        AgentRuntimeState state = state(catalog());
        UUID sessionId = state.request().sessionId();
        when(sessionMemoryVectorService.search(eq(sessionId), eq("refund timeout"), eq(""), eq(2)))
                .thenReturn(Mono.error(new IllegalStateException("vector unavailable")));
        when(chatMessageRepository.searchBySessionId(eq(sessionId), eq("refund timeout"), anyInt()))
                .thenReturn(Flux.just(
                        chatMessage(MessageRole.USER, "Refund timeout incident: SECRET_SEMANTIC_AFTER_VECTOR_FAILURE")
                ));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.sessionSearch(Map.of("query", "refund timeout", "limit", 2), "need semantic context"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details())
                            .containsEntry("source", "databaseSemantic")
                            .containsEntry("dbBacked", true)
                            .containsEntry("contentRedacted", true)
                            .containsEntry("fallbackReason", "vector:IllegalStateException")
                            .containsEntry("count", 1);
                    assertThat(observation.details().toString())
                            .doesNotContain("SECRET_SEMANTIC_AFTER_VECTOR_FAILURE");
                    assertThat(observation.plannerMessageLike().get("content").toString())
                            .doesNotContain("SECRET_SEMANTIC_AFTER_VECTOR_FAILURE");
                })
                .verifyComplete();

        verify(chatMessageRepository, never()).findLatestBySessionId(eq(sessionId), anyInt());
    }

    @Test
    void skillViewLoadsInlineSkillForPlannerButKeepsTraceMessageRedacted() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        SkillInvocationDto skill = new SkillInvocationDto(
                "skill-inline",
                "Inline QA Skill",
                "Use for boundary analysis",
                "SECRET_SKILL_MD_CONTENT",
                "https://secret.example/skill.md?token=hidden",
                "v1",
                "version-inline",
                "hash-inline",
                "VALID",
                "inline",
                List.of(new SkillInvocationFileDto(
                        "notes.md",
                        "text/markdown",
                        "SECRET_SUPPORTING_FILE_CONTENT",
                        30L,
                        "file-hash"
                ))
        );
        AgentInvocationDto mention = new AgentInvocationDto(
                "custom-qa",
                "QA Reviewer",
                "Review generated tests",
                "Hidden custom prompt",
                "qa-model",
                List.of(skill),
                List.of(),
                true
        );
        AgentRuntimeState state = state(catalog(
                List.of(customAgent("custom-qa")),
                List.of(skillCapability("skill-inline", "Inline QA Skill", "custom-qa"))
        ), List.of(mention));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.skillView("skill:skill-inline", Map.of(), "need full skill"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.messageLike().get("content").toString())
                            .doesNotContain("SECRET_SKILL_MD_CONTENT")
                            .doesNotContain("SECRET_SUPPORTING_FILE_CONTENT")
                            .doesNotContain("https://secret.example");
                    assertThat(observation.plannerMessageLike().get("content").toString())
                            .doesNotContain("SECRET_SKILL_MD_CONTENT")
                            .doesNotContain("SECRET_SUPPORTING_FILE_CONTENT")
                            .doesNotContain("https://secret.example");
                    assertThat(observation.details().toString())
                            .contains("contentRedacted=true")
                            .contains("skillUsage={eventType=SKILL_VIEW")
                            .contains("traceRecorded=true")
                            .contains("viewCountDelta=1")
                            .doesNotContain("SECRET_SKILL_MD_CONTENT")
                            .doesNotContain("SECRET_SUPPORTING_FILE_CONTENT")
                            .doesNotContain("https://secret.example");
                })
                .verifyComplete();
    }

    @Test
    void skillViewResolvesPersistedSkillThroughSkillRuntimeService() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService
        );
        UUID taskId = UUID.randomUUID();
        AssistantSkillInvocation resolvedSkill = new AssistantSkillInvocation(
                "persisted-skill",
                "Persisted QA Skill",
                "Use for persisted agent knowledge",
                "SECRET_PERSISTED_SKILL_MD",
                "https://secret.example/persisted.md",
                "v2",
                "version-persisted",
                "hash-persisted",
                "VALID",
                "manual",
                List.of()
        );
        AgentInvocationDto mention = new AgentInvocationDto(
                "custom-qa",
                "QA Reviewer",
                "Review generated tests",
                "Hidden custom prompt",
                "qa-model",
                List.of(),
                List.of("persisted-skill"),
                true
        );
        AgentRuntimeState state = state(catalog(
                List.of(customAgent("custom-qa")),
                List.of(skillCapability("persisted-skill", null, "custom-qa"))
        ), List.of(mention));

        when(skillRuntimeService.resolveForAgent(eq("custom-qa"), eq(List.of("persisted-skill")), eq(List.of()), eq(taskId)))
                .thenReturn(Mono.just(List.of(resolvedSkill)));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.skillView("persisted-skill", Map.of(), "need persisted skill"),
                        state,
                        taskId
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.plannerMessageLike().get("content").toString())
                            .doesNotContain("SECRET_PERSISTED_SKILL_MD")
                            .doesNotContain("https://secret.example");
                    assertThat(observation.messageLike().get("content").toString())
                            .doesNotContain("SECRET_PERSISTED_SKILL_MD");
                    assertThat(observation.details().toString())
                            .contains("hash-persisted")
                            .contains("skillUsage={eventType=SKILL_VIEW")
                            .contains("persistentCountersUpdated=false")
                            .contains("skillVersionId=version-persisted")
                            .doesNotContain("SECRET_PERSISTED_SKILL_MD")
                            .doesNotContain("https://secret.example");
                })
                .verifyComplete();
    }

    @Test
    void memoryProposeCreatesPendingProposalAndRedactsPayload() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService
        );
        AgentRuntimeState state = state(catalog());
        UUID proposalId = UUID.randomUUID();
        AgentRuntimeUpdateProposal proposal = proposal(
                proposalId,
                AgentRuntimeUpdateProposalType.MEMORY_UPDATE,
                "memory:user",
                state.request().sessionId()
        );

        when(updateProposalService.isTransientMemoryCandidate(any())).thenReturn(false);
        when(updateProposalService.create(any(AgentRuntimeUpdateProposalRequest.class))).thenReturn(Mono.just(proposal));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.memoryPropose(Map.of(
                                "summary", "Preference update",
                                "content", "SECRET_USER_PREF likes low-noise reports"
                        ), "durable preference"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details())
                            .containsEntry("proposalId", proposalId.toString())
                            .containsEntry("proposalType", AgentRuntimeUpdateProposalType.MEMORY_UPDATE.name())
                            .containsEntry("status", AgentRuntimeUpdateProposalStatus.PENDING.name())
                            .containsEntry("payloadRedacted", true);
                    assertThat(observation.messageLike().toString()).doesNotContain("SECRET_USER_PREF");
                    assertThat(observation.plannerMessageLike().toString()).doesNotContain("SECRET_USER_PREF");
                    assertThat(observation.details().toString()).doesNotContain("SECRET_USER_PREF");
                })
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeUpdateProposalRequest> requestCaptor = ArgumentCaptor.forClass(AgentRuntimeUpdateProposalRequest.class);
        verify(updateProposalService).create(requestCaptor.capture());
        assertThat(requestCaptor.getValue().proposalType()).isEqualTo(AgentRuntimeUpdateProposalType.MEMORY_UPDATE);
        assertThat(requestCaptor.getValue().payload().toString()).contains("SECRET_USER_PREF");
    }

    @Test
    void memoryProposeRefusesTransientTodoWithoutCreatingProposal() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService
        );
        AgentRuntimeState state = state(catalog());

        when(updateProposalService.isTransientMemoryCandidate(any())).thenReturn(true);

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.memoryPropose(Map.of(
                                "content", "TODO for this turn: SECRET_TEMP_TASK",
                                "transient", true
                        ), "temporary note"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.UNSUPPORTED);
                    assertThat(observation.details())
                            .containsEntry("memoryWriteRefused", true)
                            .containsEntry("reason", "transient_todo")
                            .containsEntry("payloadRedacted", true);
                    assertThat(observation.messageLike().toString()).doesNotContain("SECRET_TEMP_TASK");
                    assertThat(observation.plannerMessageLike().toString()).doesNotContain("SECRET_TEMP_TASK");
                    assertThat(observation.details().toString()).doesNotContain("SECRET_TEMP_TASK");
                })
                .verifyComplete();

        verify(updateProposalService, never()).create(any());
    }

    @Test
    void skillUpdateProposeCreatesPendingProposalWithoutApplyingSkill() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService
        );
        AgentRuntimeState state = state(catalog());
        UUID proposalId = UUID.randomUUID();
        AgentRuntimeUpdateProposal proposal = proposal(
                proposalId,
                AgentRuntimeUpdateProposalType.SKILL_UPDATE,
                "skill:api-e2e",
                state.request().sessionId()
        );

        when(updateProposalService.create(any(AgentRuntimeUpdateProposalRequest.class))).thenReturn(Mono.just(proposal));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.skillUpdatePropose("skill:api-e2e", Map.of(
                                "summary", "Add retry checklist",
                                "patch", "SECRET_SKILL_PATCH add PSP retry checks"
                        ), "reusable procedure"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details())
                            .containsEntry("proposalId", proposalId.toString())
                            .containsEntry("proposalType", AgentRuntimeUpdateProposalType.SKILL_UPDATE.name())
                            .containsEntry("status", AgentRuntimeUpdateProposalStatus.PENDING.name())
                            .containsEntry("payloadRedacted", true)
                            .containsEntry("skillLifecyclePolicy", "progressive_disclosure")
                            .containsEntry("proposalRequired", true)
                            .containsEntry("approvalRequired", true)
                            .containsEntry("directSkillWriteAllowed", false)
                            .containsEntry("backupRequired", true)
                            .containsEntry("rollbackMetadataRequired", true);
                    assertThat(observation.details().get("auditEvent").toString())
                            .contains("SKILL_UPDATE_POLICY", "PROPOSAL_REQUIRED")
                            .doesNotContain("SECRET_SKILL_PATCH");
                    assertThat(observation.messageLike().toString()).doesNotContain("SECRET_SKILL_PATCH");
                    assertThat(observation.plannerMessageLike().toString()).doesNotContain("SECRET_SKILL_PATCH");
                    assertThat(observation.details().toString()).doesNotContain("SECRET_SKILL_PATCH");
                })
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeUpdateProposalRequest> requestCaptor = ArgumentCaptor.forClass(AgentRuntimeUpdateProposalRequest.class);
        verify(updateProposalService).create(requestCaptor.capture());
        assertThat(requestCaptor.getValue().proposalType()).isEqualTo(AgentRuntimeUpdateProposalType.SKILL_UPDATE);
        assertThat(requestCaptor.getValue().targetRef()).isEqualTo("skill:api-e2e");
        assertThat(requestCaptor.getValue().payload().toString()).contains("SECRET_SKILL_PATCH");
        assertThat(requestCaptor.getValue().details())
                .containsEntry("skillLifecyclePolicy", "progressive_disclosure")
                .containsEntry("directSkillWriteAllowed", false)
                .containsEntry("protectedPinnedGuard", true);
        verify(skillRuntimeService, never()).resolveForAgent(any(), any(), any(), any());
    }

    @Test
    void skillUpdateProposeRefusesProtectedSkillWithoutCreatingProposal() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService
        );
        AgentRuntimeState state = state(catalog());

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.skillUpdatePropose("skill:protected-core", Map.of(
                                "summary", "Patch protected skill",
                                "patch", "SECRET_PROTECTED_PATCH",
                                "protected", true
                        ), "governance check"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.UNSUPPORTED);
                    assertThat(observation.details())
                            .containsEntry("skillWriteBlocked", true)
                            .containsEntry("reason", "protected_skill")
                            .containsEntry("proposalRequired", true)
                            .containsEntry("directSkillWriteAllowed", false)
                            .containsEntry("payloadRedacted", true);
                    assertThat(observation.details().get("auditEvent").toString())
                            .contains("SKILL_UPDATE_POLICY", "BLOCKED", "protected_skill")
                            .doesNotContain("SECRET_PROTECTED_PATCH");
                    assertThat(observation.messageLike().toString()).doesNotContain("SECRET_PROTECTED_PATCH");
                    assertThat(observation.plannerMessageLike().toString()).doesNotContain("SECRET_PROTECTED_PATCH");
                })
                .verifyComplete();

        verify(updateProposalService, never()).create(any());
        verify(skillRuntimeService, never()).resolveForAgent(any(), any(), any(), any());
    }

    @Test
    void callPipelineInvokesPipelineAndSummarizesResults() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        AgentRuntimeState state = state(catalog(pipeline("release-readiness-pipeline", false)));
        AgentResult first = new AgentResult("test-quality-gate", AgentResult.Status.SUCCESS, "Gate passed", Map.of());
        AgentResult second = new AgentResult("project-statistics", AgentResult.Status.SUCCESS, "Stats collected", Map.of());

        when(orchestratorService.runPipeline(eq("release-readiness-pipeline"), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(List.of(first, second)));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callPipeline("release-readiness-pipeline", Map.of("query", "Check release"), "pipeline"),
                        state,
                        taskId
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).contains("test-quality-gate").contains("project-statistics");
                    assertThat(observation.details()).containsEntry("pipelineName", "release-readiness-pipeline");
                })
                .verifyComplete();
    }

    @Test
    void callCustomAgentUsesBuilderRuntimeAndHidesRenderedPrompt() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        AgentInvocationDto mention = new AgentInvocationDto(
                "custom-qa",
                "QA Reviewer",
                "Review test cases",
                "Hidden custom prompt",
                "qa-model",
                List.of(),
                List.of(),
                true
        );
        AgentRuntimeState state = state(catalog(customAgent("custom-qa")), List.of(mention));
        CustomAgentTestResponse response = new CustomAgentTestResponse(
                "Reviewed successfully",
                "SECRET_RENDERED_PROMPT",
                10,
                5,
                15,
                42,
                "qa-model",
                OffsetDateTime.now(),
                List.of()
        );
        when(customAgentRuntimeService.test(any(CustomAgentTestRequest.class))).thenReturn(Mono.just(response));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent("custom-qa", Map.of("task", "Review these cases"), "explicit custom"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo("Reviewed successfully");
                    assertThat(observation.details()).containsEntry("customAgentId", "custom-qa");
                    assertThat(observation.details()).doesNotContainKey("renderedPrompt");
                    assertThat(observation.details().toString()).doesNotContain("SECRET_RENDERED_PROMPT");
                })
                .verifyComplete();

        ArgumentCaptor<CustomAgentTestRequest> requestCaptor = ArgumentCaptor.forClass(CustomAgentTestRequest.class);
        verify(customAgentRuntimeService).test(requestCaptor.capture());
        assertThat(requestCaptor.getValue().agentId()).isEqualTo("custom-qa");
        assertThat(requestCaptor.getValue().task()).isEqualTo("Review these cases");
        assertThat(requestCaptor.getValue().modelName()).isEqualTo("qa-model");
    }

    @Test
    void delegateTaskUsesSubtaskServiceForSystemAgent() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        AgentRuntimeState state = state(catalog(agent("root-cause-analyzer", false)));
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "root-cause-analyzer",
                Map.of("subtask", "Inspect logs"),
                "delegate"
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:root-cause-analyzer",
                AgentRuntimeObservation.Status.SUCCESS,
                "RCA summary",
                Map.of("childExecutionId", UUID.randomUUID().toString())
        );
        when(subtaskService.delegate(decision, state, taskId, false, null)).thenReturn(Mono.just(observation));

        StepVerifier.create(engine.execute(decision, state, taskId))
                .expectNext(observation)
                .verifyComplete();
    }

    @Test
    void delegateTaskContractValidationUsesDelegatedDefaultsBeforeSubtaskLaunch() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        AgentRuntimeState state = state(catalog(toolAgentWithContract(
                "read-only-checklist",
                List.of("question", "context")
        )));
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Run delegated read-only checklist"),
                "delegated read-only"
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "delegated ok",
                Map.of("childExecutionId", UUID.randomUUID().toString())
        );
        when(subtaskService.delegate(decision, state, taskId, false, null)).thenReturn(Mono.just(observation));

        StepVerifier.create(engine.execute(decision, state, taskId))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(result.summary()).isEqualTo("delegated ok");
                })
                .verifyComplete();

        verify(subtaskService).delegate(decision, state, taskId, false, null);
    }

    @Test
    void backgroundDelegateTaskStartsChildAndReturnsHandleObservation() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        AgentRuntimeState state = state(catalog(agent("read-only-checklist", false)));
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Run late checklist", "background", true),
                "delegate in background"
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "DELEGATE_TASK",
                AgentRuntimeObservation.Status.SUCCESS,
                "Фоновая дочерняя задача запущена. Результат будет добавлен в этот чат.",
                Map.of("background", true, "reentryExpected", true)
        );
        when(subtaskService.delegateInBackground(decision, state, taskId, false, null)).thenReturn(Mono.just(observation));

        StepVerifier.create(engine.execute(decision, state, taskId))
                .expectNext(observation)
                .verifyComplete();

        verify(subtaskService).delegateInBackground(decision, state, taskId, false, null);
        verify(subtaskService, never()).delegate(decision, state, taskId, false, null);
    }

    @Test
    void parallelDelegateTaskFansOutThroughSubtaskService() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        UUID taskId = UUID.randomUUID();
        AgentRuntimeState state = state(catalog(
                agent("read-only-checklist", false),
                agent("root-cause-analyzer", false)
        ));
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of(
                        "parallel", true,
                        "targets", List.of("read-only-checklist", "root-cause-analyzer"),
                        "subtask", "Run parallel read-only analysis"
                ),
                "parallel fanout"
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "DELEGATE_TASK",
                AgentRuntimeObservation.Status.SUCCESS,
                "Результаты параллельно делегированных подагентов:\n- read-only-checklist [УСПЕХ]: ok\n- root-cause-analyzer [УСПЕХ]: ok",
                Map.of("parallel", true, "targetCount", 2)
        );
        when(subtaskService.delegateParallel(decision, state, taskId, false, null)).thenReturn(Mono.just(observation));

        StepVerifier.create(engine.execute(decision, state, taskId))
                .expectNext(observation)
                .verifyComplete();

        verify(subtaskService).delegateParallel(decision, state, taskId, false, null);
        verify(subtaskService, never()).delegate(decision, state, taskId, false, null);
        verify(subtaskService, never()).delegateInBackground(decision, state, taskId, false, null);
    }

    @Test
    void delegatedApprovalContextExecutesTargetWithoutSecondPendingApproval() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService,
                chatMessageRepository,
                approvalService
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "data-subset-masker",
                Map.of("task", "Mask a safe local sample"),
                "child call after approved delegation"
        );
        UniversalRequest request = new UniversalRequest(
                "use call agent target data-subset-masker",
                UUID.randomUUID(),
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
                InteractionMode.AGENT
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(UUID.randomUUID(), "trace-child", Map.of(
                        AgentSubtaskService.DELEGATED_RUNTIME_KEY, true,
                        AgentSubtaskService.DELEGATED_APPROVAL_SATISFIED_KEY, true,
                        AgentSubtaskService.DELEGATED_APPROVAL_TARGET_KEY, "data-subset-masker",
                        AgentSubtaskService.DELEGATED_APPROVAL_ID_KEY, "approval-123"
                )),
                catalog(agent("data-subset-masker", true)),
                List.of(),
                0
        );
        when(orchestratorService.runSingleAgentApproved(
                eq("data-subset-masker"),
                any(AgentContext.class),
                eq("approval-123")
        ))
                .thenReturn(Mono.just(new AgentResult(
                        "data-subset-masker",
                        AgentResult.Status.SUCCESS,
                        "Subset masking SQL generated",
                        Map.of("answer", "Subset masking SQL generated")
                )));

        StepVerifier.create(engine.execute(decision, state, UUID.randomUUID()))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo("Subset masking SQL generated");
                    assertThat(observation.details())
                            .containsEntry("approvalSatisfied", true)
                            .containsEntry("approvalId", "approval-123");
                })
                .verifyComplete();

        verify(approvalService, never()).createPendingApproval(any(), any(), any(), any());
        verify(orchestratorService).runSingleAgentApproved(
                eq("data-subset-masker"),
                any(AgentContext.class),
                eq("approval-123")
        );
        verify(orchestratorService, never()).runSingleAgent(
                eq("data-subset-masker"),
                any(AgentContext.class)
        );
    }

    @Test
    void callAgentReturnsControlledObservationWhenRequiredContractFieldIsMissing() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        AgentRuntimeState state = state(catalog(toolAgentWithContract("bug-report-summarizer", List.of("bugText"))));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent("bug-report-summarizer", Map.of("query", "Summarize bug"), "explicit"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.summary())
                            .contains("нужно указать обязательные поля")
                            .contains("bugText");
                    assertThat(observation.details())
                            .containsEntry("controlledObservation", true)
                            .containsEntry("contractValidation", "missing_required_fields")
                            .containsEntry("target", "bug-report-summarizer")
                            .containsEntry("rawPayloadIncluded", false)
                            .doesNotContainKeys("terminalAnswer", "terminalAnswerReason");
                    assertThat(observation.details().get("missingRequiredFields").toString()).contains("bugText");
                })
                .verifyComplete();

        verify(orchestratorService, never()).runSingleAgent(eq("bug-report-summarizer"), any(AgentContext.class));
    }

    @Test
    void explicitTerminalCallAgentKeepsTerminalIntentWhenContractValidationFails() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        AgentRuntimeState state = state(catalog(toolAgentWithContract(
                "data-subset-masker",
                List.of("tableSchema", "goal")
        )));
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "data-subset-masker",
                Map.of(
                        "query", "Prepare a masked subset",
                        "explicitAgentCall", true,
                        "terminalAnswer", true,
                        "terminalAnswerReason", "EXPLICIT_AGENT_CALL_SUCCESS",
                        "terminalFailureReason", "EXPLICIT_AGENT_CALL_FAILURE"
                ),
                "explicit slash-selected agent"
        );

        StepVerifier.create(engine.execute(decision, state, UUID.randomUUID()))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.summary()).contains("tableSchema", "goal");
                    assertThat(observation.details())
                            .containsEntry("contractValidation", "missing_required_fields")
                            .containsEntry("terminalAnswer", true)
                            .containsEntry("terminalAnswerReason", "EXPLICIT_AGENT_CALL_FAILURE")
                            .containsEntry("explicitAgentCall", true);
                    assertThat(observation.details().get("missingRequiredFields").toString())
                            .contains("tableSchema", "goal");
                })
                .verifyComplete();

        verify(orchestratorService, never()).runSingleAgent(eq("data-subset-masker"), any(AgentContext.class));
    }

    @Test
    void callAgentExecutesWhenRequiredContractFieldIsPresent() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        AgentRuntimeState state = state(catalog(toolAgentWithContract("bug-report-summarizer", List.of("bugText"))));
        AgentResult result = new AgentResult(
                "bug-report-summarizer",
                AgentResult.Status.SUCCESS,
                "Bug summarized",
                Map.of("answer", "Bug summarized")
        );

        when(orchestratorService.runSingleAgent(eq("bug-report-summarizer"), any(AgentContext.class)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent(
                                "bug-report-summarizer",
                                Map.of("bugText", "Ошибка воспроизводится при сохранении формы."),
                                "explicit"
                        ),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo("Bug summarized");
                })
                .verifyComplete();

        verify(orchestratorService).runSingleAgent(eq("bug-report-summarizer"), any(AgentContext.class));
    }

    @Test
    void callAgentContractValidationUsesTypedDefaultsBeforeExecution() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);
        String query = "используй вызов целевого агента read-only-checklist для UI ретеста";
        AgentRuntimeState state = state(catalog(toolAgentWithContract(
                "read-only-checklist",
                List.of("question", "context")
        )));
        AgentResult result = new AgentResult(
                "read-only-checklist",
                AgentResult.Status.SUCCESS,
                "Чек-лист только для чтения подготовлен.",
                Map.of("answer", "### Чек-лист агента только для чтения")
        );

        when(orchestratorService.runSingleAgent(eq("read-only-checklist"), any(AgentContext.class)))
                .thenReturn(Mono.just(result));

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.callAgent("read-only-checklist", Map.of("query", query), "explicit"),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).contains("Чек-лист агента только для чтения");
                })
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("read-only-checklist"), contextCaptor.capture());
        assertThat(contextCaptor.getValue().payload())
                .containsEntry("question", query)
                .containsKey("context")
                .doesNotContainKeys("userQuestion", "technicalContext");
    }

    @Test
    void callAgentFailsWhenTargetIsMissing() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);

        StepVerifier.create(engine.execute(
                        new AgentRuntimeDecision(AgentRuntimeDecisionType.CALL_AGENT, null, Map.of(), "missing"),
                        state(catalog()),
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.summary()).contains("Нужно указать целевого агента");
                })
                .verifyComplete();
    }

    @Test
    void capabilityDescribeReturnsScopeDenialForWorkerOnlyTaskBoardToolInNormalChat() {
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.create(orchestratorService, ragService, customAgentRuntimeService, subtaskService);

        StepVerifier.create(engine.execute(
                        AgentRuntimeDecision.capabilityDescribe("TASK_BOARD_COMPLETE", "describe worker tool"),
                        state(catalog()),
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.UNSUPPORTED);
                    assertThat(observation.summary()).contains("доступна только исполнителю task-board");
                    assertThat(observation.details())
                            .containsEntry("requestedCapability", "TASK_BOARD_COMPLETE")
                            .containsEntry("scopeDenied", true)
                            .containsEntry("workerOnly", true)
                            .containsEntry("hiddenFromNormalChat", true)
                            .containsEntry("requiredCapabilityProfile", CapabilityProfile.TASK_WORKER.name())
                            .containsEntry("currentCapabilityProfile", CapabilityProfile.AGENT.name());
                })
                .verifyComplete();
    }

    private AgentRuntimeState state(AgentCapabilityCatalog catalog) {
        return state(catalog, List.of());
    }

    private AgentRuntimeState state(AgentCapabilityCatalog catalog, List<AgentInvocationDto> agentMentions) {
        return state(catalog, agentMentions, List.of());
    }

    private AgentRuntimeState state(AgentCapabilityCatalog catalog, Map<String, Object> contextPayload) {
        UniversalRequest request = new UniversalRequest(
                "Build regression tests",
                UUID.randomUUID(),
                null,
                null,
                List.of(),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
        Map<String, Object> payload = new java.util.LinkedHashMap<>(contextPayload);
        payload.putIfAbsent("query", request.query());
        return new AgentRuntimeState(request, new AgentContext(request.sessionId(), "trace-test", payload), catalog, List.of(), 0);
    }

    private AgentRuntimeState state(
            AgentCapabilityCatalog catalog,
            List<AgentInvocationDto> agentMentions,
            List<MessageDto> history
    ) {
        UniversalRequest request = new UniversalRequest(
                "Build regression tests",
                UUID.randomUUID(),
                null,
                null,
                history,
                null,
                null,
                null,
                null,
                null,
                agentMentions,
                null,
                InteractionMode.AGENT
        );
        return new AgentRuntimeState(request, new AgentContext(Map.of("query", request.query())), catalog, List.of(), 0);
    }

    private AgentCapabilityCatalog catalog(AgentCapability... capabilities) {
        return new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(capabilities), List.of());
    }

    private AgentCapabilityCatalog catalog(List<AgentCapability> visible, List<AgentCapability> deferrable) {
        return new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), visible, deferrable);
    }

    private AgentCapabilityCatalog catalogWithMode(AgentRuntimeModeSpec mode, AgentCapability... capabilities) {
        return new AgentCapabilityCatalog(
                0,
                mode.compatibilityProfile(),
                Instant.now(),
                List.of(capabilities),
                List.of(),
                null,
                mode
        );
    }

    private Map<String, Object> capabilityMatch(List<?> matches) {
        return castMap(matches.getFirst());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }

    private AgentCapability agent(String name, boolean requiresApproval) {
        return new AgentCapability(
                name,
                AgentCapabilityType.SYSTEM_AGENT,
                "Agent",
                CapabilityProfile.AGENT,
                true,
                false,
                requiresApproval,
                CapabilityAvailability.available(),
                Map.of(),
                List.of()
        );
    }

    private AgentCapability agentWithContract(String name, boolean requiresApproval, List<String> requiredFields) {
        return new AgentCapability(
                name,
                AgentCapabilityType.SYSTEM_AGENT,
                "Agent",
                CapabilityProfile.AGENT,
                true,
                false,
                requiresApproval,
                CapabilityAvailability.available(),
                Map.of("contract", Map.of("requiredFields", requiredFields)),
                List.of()
        );
    }

    private AgentCapability pipeline(String name, boolean requiresApproval) {
        return new AgentCapability(
                name,
                AgentCapabilityType.PIPELINE,
                "Pipeline",
                CapabilityProfile.AGENT,
                false,
                true,
                requiresApproval,
                CapabilityAvailability.available(),
                Map.of(),
                List.of("pipeline")
        );
    }

    private AgentCapability toolAgent(String name) {
        return new AgentCapability(
                name,
                AgentCapabilityType.TOOL_AGENT,
                "Tool agent",
                CapabilityProfile.AGENT,
                false,
                true,
                false,
                CapabilityAvailability.available(),
                Map.of(),
                List.of("tool")
        );
    }

    private AgentCapability toolAgentWithContract(String name, List<String> requiredFields) {
        return new AgentCapability(
                name,
                AgentCapabilityType.TOOL_AGENT,
                "Tool agent",
                CapabilityProfile.AGENT,
                false,
                true,
                false,
                CapabilityAvailability.available(),
                Map.of("contract", Map.of("requiredFields", requiredFields)),
                List.of("tool")
        );
    }

    private AgentCapability customAgent(String name) {
        return new AgentCapability(
                name,
                AgentCapabilityType.CUSTOM_AGENT,
                "Custom agent",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of("id", name),
                List.of("custom-agent")
        );
    }

    private AgentCapability skillCapability(String id, String name, String ownerAgent) {
        Map<String, Object> metadata = new java.util.LinkedHashMap<>();
        metadata.put("id", id);
        metadata.put("ownerAgent", ownerAgent);
        if (name != null) {
            metadata.put("name", name);
        }
        return new AgentCapability(
                "skill:" + id,
                AgentCapabilityType.SKILL,
                "Runtime skill",
                CapabilityProfile.AGENT,
                false,
                true,
                false,
                CapabilityAvailability.available(),
                metadata,
                List.of("skill")
        );
    }

    private AgentRuntimeUpdateProposal proposal(
            UUID id,
            AgentRuntimeUpdateProposalType type,
            String targetRef,
            UUID sessionId
    ) {
        AgentRuntimeUpdateProposal proposal = new AgentRuntimeUpdateProposal();
        proposal.setId(id);
        proposal.setProposalType(type.name());
        proposal.setStatus(AgentRuntimeUpdateProposalStatus.PENDING.name());
        proposal.setTargetRef(targetRef);
        proposal.setSessionId(sessionId);
        return proposal;
    }

    private ChatMessage chatMessage(MessageRole role, String content) {
        return ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(role)
                .content(content)
                .createdAt(OffsetDateTime.now())
                .build();
    }

    private AgentRuntimeArtifact artifactFor(String content, String artifactId) {
        return new AgentRuntimeArtifact(
                artifactId,
                "runtime-observation",
                "a".repeat(64),
                content.length(),
                "preview",
                Instant.parse("2026-09-19T00:00:00Z"),
                Map.of("rawContentInTrace", false),
                "text/plain; charset=UTF-8",
                "runtime-artifact-v1",
                "db://agent-runtime-artifacts/" + artifactId,
                Instant.parse("2026-10-19T00:00:00Z"),
                AgentRuntimeArtifactResolutionStatus.RESOLVED
        );
    }
}
