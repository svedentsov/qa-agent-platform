package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertDryRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentAlert;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertEventAction;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsEscalationChain;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentAlertRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsAlertEventActionRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsAlertRuleMetadataRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEscalationChainRepository;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsAlertEvaluationServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID VERSION_ID = UUID.fromString("20000000-0000-0000-0000-000000000002");
    private static final UUID SCORECARD_ID = UUID.fromString("20000000-0000-0000-0000-000000000003");
    private static final UUID RUN_ID = UUID.fromString("20000000-0000-0000-0000-000000000004");
    private static final UUID RULE_ID = UUID.fromString("20000000-0000-0000-0000-000000000005");
    private static final UUID METRIC_ID = UUID.fromString("20000000-0000-0000-0000-000000000006");
    private static final UUID CHAIN_ID = UUID.fromString("20000000-0000-0000-0000-000000000007");
    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 5, 16, 9, 0, 0, 0, ZoneOffset.UTC);

    @Mock
    private EvaluationModelQueryService evaluationModelQueryService;

    @Mock
    private AgentOpsAlertRuleMetadataRepository metadataRepository;

    @Mock
    private AgentOpsEscalationChainRepository chainRepository;

    @Mock
    private AgentAlertRepository alertRepository;

    @Mock
    private AgentOpsAlertEventActionRepository actionRepository;

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;

    @Mock
    private AgentOpsAlertNotificationService notificationService;

    @Mock
    private AgentOpsAuditService auditService;

    private AgentOpsAlertEvaluationService service;
    private AgentOpsJsonService jsonService;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new AgentOpsAlertEvaluationService(
                evaluationModelQueryService,
                metadataRepository,
                chainRepository,
                alertRepository,
                actionRepository,
                scorecardRepository,
                runReadModelRepository,
                notificationService,
                jsonService,
                auditService
        );
        lenient().when(runReadModelRepository.findRunById(any(UUID.class), any(UUID.class))).thenReturn(Mono.empty());
    }

    @Test
    void shouldPersistMetricAlertFromFailedScorecardAndNotify() {
        AtomicReference<AgentAlert> savedAlert = new AtomicReference<>();
        stubRuleEngineInputs();
        stubRunContext();
        when(alertRepository.findOpenByDedupeKey(anyString())).thenReturn(Mono.empty());
        when(alertRepository.findOpenEvaluationAlerts(PROJECT_ID, VERSION_ID, "Quality Agent", 200)).thenReturn(Flux.empty());
        when(alertRepository.save(any(AgentAlert.class))).thenAnswer(invocation -> {
            AgentAlert alert = invocation.getArgument(0);
            alert.setId(UUID.randomUUID());
            savedAlert.set(alert);
            return Mono.just(alert);
        });
        when(actionRepository.save(any(AgentOpsAlertEventAction.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(notificationService.notifyInitial(any(AgentAlert.class))).thenReturn(Mono.empty());
        when(auditService.record(eq(PROJECT_ID), eq("agent_alert"), any(UUID.class), eq("created"), eq("agentops-alert-engine"), anyMap()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.evaluateAndPersist(scorecardResponse()))
                .expectNext(1)
                .verifyComplete();

        AgentAlert alert = savedAlert.get();
        assertNotNull(alert);
        assertEquals("evaluation_metric_rule", alert.getAlertType());
        assertEquals("critical", alert.getSeverity());
        assertEquals(PROJECT_ID, alert.getProjectId());
        assertEquals(VERSION_ID, alert.getModelVersionId());
        assertEquals(SCORECARD_ID, alert.getScorecardId());
        assertEquals("metric_rule", alert.getSourceType());
        assertEquals("hallucination_risk", alert.getSourceCode());
        assertEquals(CHAIN_ID, alert.getEscalationChainId());
        assertEquals("ACTIVE", alert.getStatus());
        assertNotNull(alert.getNextEscalationAt());
        Map<String, Object> details = jsonService.toMap(alert.getDetails());
        assertEquals(1, ((Number) details.get("observedCount")).intValue());
        assertEquals("staging", details.get("environment"));
        assertEquals("refund_flow", details.get("scenarioPackageCode"));
        assertEquals("customer_support", details.get("domainCode"));
        assertEquals(Boolean.TRUE, details.get("contextComplete"));
        @SuppressWarnings("unchecked")
        Map<String, Object> contextSources = (Map<String, Object>) details.get("contextSources");
        assertEquals("agent_execution_history", contextSources.get("environment"));
        assertEquals("agent_execution_history", contextSources.get("scenarioPackageCode"));
        assertEquals("agent_execution_history", contextSources.get("domainCode"));
        @SuppressWarnings("unchecked")
        List<String> missingContextKeys = (List<String>) details.get("missingContextKeys");
        assertTrue(missingContextKeys.isEmpty());
        assertTrue(alert.getDedupeKey().contains(":staging:refund-flow:"));
        verify(notificationService).notifyInitial(alert);
    }

    @Test
    void shouldNotInventNotifyActionWhenRuleHasNoConfiguredAction() {
        AtomicReference<AgentAlert> savedAlert = new AtomicReference<>();
        stubRuleEngineInputs(metricRuleWithoutAction());
        when(alertRepository.findOpenByDedupeKey(anyString())).thenReturn(Mono.empty());
        when(alertRepository.findOpenEvaluationAlerts(PROJECT_ID, VERSION_ID, "Quality Agent", 200)).thenReturn(Flux.empty());
        when(alertRepository.save(any(AgentAlert.class))).thenAnswer(invocation -> {
            AgentAlert alert = invocation.getArgument(0);
            alert.setId(UUID.randomUUID());
            savedAlert.set(alert);
            return Mono.just(alert);
        });
        when(actionRepository.save(any(AgentOpsAlertEventAction.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(notificationService.notifyInitial(any(AgentAlert.class))).thenReturn(Mono.empty());
        when(auditService.record(eq(PROJECT_ID), eq("agent_alert"), any(UUID.class), eq("created"), eq("agentops-alert-engine"), anyMap()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.evaluateAndPersist(scorecardResponse()))
                .expectNext(1)
                .verifyComplete();

        AgentAlert alert = savedAlert.get();
        assertNotNull(alert);
        assertTrue(jsonService.toStringList(alert.getActionCodes()).isEmpty());
        assertTrue(jsonService.toStringList(alert.getNotificationChannels()).isEmpty());
    }

    @Test
    void shouldKeepMissingRuntimeContextEmptyInsteadOfInventingUnknownValues() {
        AtomicReference<AgentAlert> savedAlert = new AtomicReference<>();
        stubRuleEngineInputs();
        when(alertRepository.findOpenByDedupeKey(anyString())).thenReturn(Mono.empty());
        when(alertRepository.findOpenEvaluationAlerts(PROJECT_ID, VERSION_ID, "Quality Agent", 200)).thenReturn(Flux.empty());
        when(alertRepository.save(any(AgentAlert.class))).thenAnswer(invocation -> {
            AgentAlert alert = invocation.getArgument(0);
            alert.setId(UUID.randomUUID());
            savedAlert.set(alert);
            return Mono.just(alert);
        });
        when(actionRepository.save(any(AgentOpsAlertEventAction.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(notificationService.notifyInitial(any(AgentAlert.class))).thenReturn(Mono.empty());
        when(auditService.record(eq(PROJECT_ID), eq("agent_alert"), any(UUID.class), eq("created"), eq("agentops-alert-engine"), anyMap()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.evaluateAndPersist(scorecardResponse()))
                .expectNext(1)
                .verifyComplete();

        AgentAlert alert = savedAlert.get();
        assertNotNull(alert);
        Map<String, Object> details = jsonService.toMap(alert.getDetails());
        assertFalse(details.containsKey("environment"));
        assertFalse(details.containsKey("scenarioPackageCode"));
        assertFalse(details.containsKey("domainCode"));
        assertEquals(Boolean.FALSE, details.get("contextComplete"));
        @SuppressWarnings("unchecked")
        List<String> missingContextKeys = (List<String>) details.get("missingContextKeys");
        assertTrue(missingContextKeys.contains("environment"));
        assertTrue(missingContextKeys.contains("scenarioPackageCode"));
        assertTrue(missingContextKeys.contains("domainCode"));
        assertFalse(alert.getDedupeKey().contains("unknown"));
        assertFalse(alert.getDedupeKey().contains("general"));
    }

    @Test
    void shouldDryRunRulesWithoutSavingAlerts() {
        stubRuleEngineInputs();
        when(scorecardRepository.findById(SCORECARD_ID)).thenReturn(Mono.just(scorecardEntity()));

        StepVerifier.create(service.dryRun(AgentOpsAlertDryRunRequest.builder()
                        .scorecardId(SCORECARD_ID)
                        .projectId(PROJECT_ID)
                        .modelVersionId(VERSION_ID)
                        .build()))
                .assertNext(response -> {
                    assertEquals(SCORECARD_ID, response.scorecardId());
                    assertEquals(1, response.candidateCount());
                    assertEquals("hallucination_risk", response.candidates().getFirst().sourceCode());
                    assertEquals("critical", response.candidates().getFirst().severity());
                })
                .verifyComplete();

        verify(alertRepository, never()).save(any(AgentAlert.class));
        verify(notificationService, never()).notifyInitial(any(AgentAlert.class));
    }

    @Test
    void shouldAutoCloseRecoveredEvaluationAlertWhenLatestScorecardDoesNotTriggerIt() {
        UUID alertId = UUID.fromString("20000000-0000-0000-0000-000000000008");
        AgentAlert openAlert = AgentAlert.builder()
                .id(alertId)
                .alertType("evaluation_metric_rule")
                .severity("critical")
                .projectId(PROJECT_ID)
                .modelVersionId(VERSION_ID)
                .agentName("Quality Agent")
                .dedupeKey("old-dedupe-key")
                .status("ACTIVE")
                .build();
        stubRuleEngineInputs();
        when(alertRepository.findOpenEvaluationAlerts(PROJECT_ID, VERSION_ID, "Quality Agent", 200)).thenReturn(Flux.just(openAlert));
        when(alertRepository.save(any(AgentAlert.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(actionRepository.save(any(AgentOpsAlertEventAction.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.evaluateAndPersist(recoveredScorecardResponse()))
                .expectNext(0)
                .verifyComplete();

        assertEquals("RESOLVED", openAlert.getStatus());
        assertEquals("agentops-alert-engine", openAlert.getResolvedBy());
        assertTrue(openAlert.isEscalationCompleted());
        verify(actionRepository).save(any(AgentOpsAlertEventAction.class));
    }

    private void stubRuleEngineInputs() {
        stubRuleEngineInputs(metricRule());
    }

    private void stubRuleEngineInputs(EvaluationModelRuleResponse metricRule) {
        when(evaluationModelQueryService.getRules(VERSION_ID)).thenReturn(Flux.just(metricRule));
        when(evaluationModelQueryService.getGroupRules(VERSION_ID)).thenReturn(Flux.empty());
        when(metadataRepository.findForWorkspace(PROJECT_ID)).thenReturn(Flux.empty());
        when(chainRepository.findActiveForScope(PROJECT_ID, VERSION_ID)).thenReturn(Flux.just(primaryChain()));
    }

    private void stubRunContext() {
        when(runReadModelRepository.findRunById(RUN_ID, PROJECT_ID)).thenReturn(Mono.just(AgentRunReadModel.builder()
                .id(RUN_ID)
                .status("failed")
                .startedAt(NOW)
                .modelName("gpt-4.1")
                .inputPayload(Json.of("""
                        {
                          "env": "staging",
                          "scenario_package_code": "refund_flow",
                          "metadata": {
                            "domain_code": "customer_support"
                          }
                        }
                        """))
                .outputResult(Json.of("{}"))
                .build()));
    }

    private ScorecardResponse scorecardResponse() {
        return ScorecardResponse.builder()
                .id(SCORECARD_ID)
                .projectId(PROJECT_ID)
                .modelVersionId(VERSION_ID)
                .runId(RUN_ID)
                .agentName("Quality Agent")
                .agentLevel("L4")
                .metricScores(List.of(metricScore()))
                .hardGateResults(List.of())
                .groupScores(Map.of())
                .calculatedAt(NOW)
                .build();
    }

    private ScorecardResponse recoveredScorecardResponse() {
        return ScorecardResponse.builder()
                .id(SCORECARD_ID)
                .projectId(PROJECT_ID)
                .modelVersionId(VERSION_ID)
                .runId(RUN_ID)
                .agentName("Quality Agent")
                .agentLevel("L4")
                .metricScores(List.of())
                .hardGateResults(List.of())
                .groupScores(Map.of())
                .calculatedAt(NOW)
                .build();
    }

    private AgentOpsScorecard scorecardEntity() {
        return AgentOpsScorecard.builder()
                .id(SCORECARD_ID)
                .projectId(PROJECT_ID)
                .modelVersionId(VERSION_ID)
                .runId(RUN_ID)
                .agentName("Quality Agent")
                .agentLevel("L4")
                .metricScores(jsonService.toJson(List.of(metricScore())))
                .hardGateResults(jsonService.toJson(List.of()))
                .groupScores(jsonService.toJson(Map.of()))
                .calculatedAt(NOW)
                .build();
    }

    private EvaluationModelRuleResponse metricRule() {
        return EvaluationModelRuleResponse.builder()
                .id(RULE_ID)
                .modelVersionId(VERSION_ID)
                .metricId(METRIC_ID)
                .metricCode("hallucination_risk")
                .metricName("Риск галлюцинаций")
                .severity("critical")
                .warnThreshold(BigDecimal.valueOf(0.10))
                .failThreshold(BigDecimal.valueOf(0.20))
                .hardGate(true)
                .hardGateAction("block_release")
                .escalationTarget("#runtime-alerts")
                .escalationSlaMinutes(15)
                .included(true)
                .sortOrder(10)
                .build();
    }

    private EvaluationModelRuleResponse metricRuleWithoutAction() {
        return EvaluationModelRuleResponse.builder()
                .id(RULE_ID)
                .modelVersionId(VERSION_ID)
                .metricId(METRIC_ID)
                .metricCode("hallucination_risk")
                .metricName("Риск галлюцинаций")
                .severity("critical")
                .warnThreshold(BigDecimal.valueOf(0.10))
                .failThreshold(BigDecimal.valueOf(0.20))
                .hardGate(true)
                .included(true)
                .sortOrder(10)
                .build();
    }

    private ScoringSimulationResponse.MetricScoreDto metricScore() {
        return ScoringSimulationResponse.MetricScoreDto.builder()
                .metricId(METRIC_ID)
                .metricCode("hallucination_risk")
                .metricName("Риск галлюцинаций")
                .groupCode("quality")
                .rawValue(BigDecimal.valueOf(0.33))
                .normalizedScore(BigDecimal.valueOf(0.44))
                .weightPercent(BigDecimal.valueOf(20))
                .contribution(BigDecimal.valueOf(8.8))
                .status("FAIL")
                .hardGate(true)
                .reason("Выше fail-порога")
                .build();
    }

    private AgentOpsEscalationChain primaryChain() {
        return AgentOpsEscalationChain.builder()
                .id(CHAIN_ID)
                .code("qa-chain")
                .name("QA chain")
                .projectId(PROJECT_ID)
                .modelVersionId(VERSION_ID)
                .primary(true)
                .active(true)
                .build();
    }
}
