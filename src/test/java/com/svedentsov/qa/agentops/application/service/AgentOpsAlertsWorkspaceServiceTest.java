package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertActionRequest;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertRuleUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsEscalationChainUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAlertsWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelSummaryResponse;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentAlert;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertEventAction;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertRuleMetadata;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsEscalationChain;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsEscalationStep;
import com.svedentsov.qa.agentops.domain.alerting.entity.AlertNotification;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentAlertRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsAlertEventActionRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsAlertRuleMetadataRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEscalationChainRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEscalationStepRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AlertNotificationRepository;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRule;
import com.svedentsov.qa.agentops.domain.signalquality.repository.AgentOpsSignalQualityRuleRepository;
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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsAlertsWorkspaceServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID MODEL_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID VERSION_ID = UUID.fromString("10000000-0000-0000-0000-000000000003");
    private static final UUID CHAIN_ID = UUID.fromString("10000000-0000-0000-0000-000000000004");
    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 5, 16, 9, 0, 0, 0, ZoneOffset.UTC);

    @Mock
    private EvaluationModelQueryService evaluationModelQueryService;

    @Mock
    private AgentOpsSignalQualityRuleRepository signalQualityRuleRepository;

    @Mock
    private AgentOpsAlertRuleMetadataRepository metadataRepository;

    @Mock
    private AgentOpsEscalationChainRepository chainRepository;

    @Mock
    private AgentOpsEscalationStepRepository stepRepository;

    @Mock
    private AgentAlertRepository alertRepository;

    @Mock
    private AlertNotificationRepository notificationRepository;

    @Mock
    private AgentOpsAlertEventActionRepository actionRepository;

    @Mock
    private AgentOpsAuditService auditService;

    @Mock
    private AgentOpsActorResolver actorResolver;

    private AgentOpsAlertsWorkspaceService service;
    private AgentOpsJsonService jsonService;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new AgentOpsAlertsWorkspaceService(
                evaluationModelQueryService,
                signalQualityRuleRepository,
                metadataRepository,
                chainRepository,
                stepRepository,
                alertRepository,
                notificationRepository,
                actionRepository,
                jsonService,
                auditService,
                actorResolver
        );
        org.mockito.Mockito.lenient()
                .when(actorResolver.resolve(nullable(String.class)))
                .thenAnswer(invocation -> {
                    String actor = invocation.getArgument(0);
                    return Mono.just(actor == null ? "security-user" : actor);
                });
    }

    @Test
    void shouldAggregateMetricGroupAndSignalRulesWithFallbackChainAndSeverityMapping() {
        UUID metricRuleId = UUID.randomUUID();
        UUID groupRuleId = UUID.randomUUID();
        UUID signalRuleId = UUID.randomUUID();
        AgentOpsAlertRuleMetadata groupMetadata = metadata(groupRuleId)
                .severity("medium")
                .displayName("Group quality override")
                .routingTarget("#group-alerts")
                .ownerTeam("Качество AI")
                .escalationDelayMinutes(45)
                .active(false)
                .notificationChannels(jsonService.toJson(List.of("#group-alerts")))
                .actionCodes(jsonService.toJson(List.of("notify", "assign_owner")))
                .build();
        AgentAlert activeAlert = activeAlert();

        stubWorkspace(
                List.of(metricRule(metricRuleId, "hallucination_risk", "Риск галлюцинаций", "high", true)),
                List.of(groupRule(groupRuleId, "safety", "Безопасность", "critical", true)),
                List.of(signalRule(signalRuleId, "schema_failure", "Сбой схемы", "low", true)),
                List.of(groupMetadata),
                List.of(primaryChain()),
                List.of(chainStep(1, false), chainStep(2, true)),
                List.of(activeAlert),
                List.of(AlertNotification.builder()
                        .id(UUID.randomUUID())
                        .alertId(activeAlert.getId())
                        .channel("slack")
                        .recipient("#runtime-alerts")
                        .status("sent")
                        .sentAt(NOW)
                        .build()),
                List.of(AgentOpsAlertEventAction.builder()
                        .id(UUID.randomUUID())
                        .alertId(activeAlert.getId())
                        .actionType("created")
                        .actionStatus("completed")
                        .actor("system")
                        .details(Json.of("{}"))
                        .createdAt(NOW)
                        .build())
        );

        StepVerifier.create(service.getWorkspace(PROJECT_ID, null, null, null, null, null, false, null, null, null, 0, 25))
                .assertNext(response -> {
                    assertEquals(PROJECT_ID, response.projectId());
                    assertEquals(VERSION_ID, response.selectedModelVersionId());
                    assertEquals(3, response.rules().size());
                    assertEquals(1, response.escalationChains().size());
                    assertEquals(CHAIN_ID, response.escalationChains().getFirst().id());
                    assertEquals(2, response.escalationChains().getFirst().steps().size());

                    AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto metric = ruleByCode(response, "hallucination_risk");
                    assertEquals("metric_rule", metric.sourceType());
                    assertEquals("critical", metric.severity());
                    assertEquals("#runtime-alerts", metric.routingTarget());
                    assertEquals(15, metric.escalationDelayMinutes());
                    assertEquals(CHAIN_ID, metric.escalationChainId());

                    AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto group = ruleByCode(response, "safety");
                    assertEquals("group_rule", group.sourceType());
                    assertEquals("Group quality override", group.displayName());
                    assertEquals("warning", group.severity());
                    assertEquals(false, group.active());
                    assertEquals("#group-alerts", group.routingTarget());
                    assertEquals(45, group.escalationDelayMinutes());

                    AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto signal = ruleByCode(response, "schema_failure");
                    assertEquals("signal_quality_rule", signal.sourceType());
                    assertEquals("info", signal.severity());
                    assertEquals(true, signal.active());

                    assertEquals(3, response.summary().totalRules());
                    assertEquals(2, response.summary().activeRules());
                    assertEquals(1, response.summary().criticalRules());
                    assertEquals(1, response.summary().activeAlerts());
                    assertEquals(1, response.summary().pendingConfirmation());
                    assertEquals(1, response.recentAlerts().size());
                    assertEquals("critical", response.recentAlerts().getFirst().severity());
                    assertEquals(1, response.recentAlerts().getFirst().notifications().size());
                    assertEquals(1, response.recentAlerts().getFirst().actions().size());
                })
                .verifyComplete();
    }

    @Test
    void shouldApplyActiveOnlyAndQueryFiltering() {
        UUID activeMetricId = UUID.randomUUID();
        UUID pausedMetricId = UUID.randomUUID();

        stubWorkspace(
                List.of(
                        metricRule(activeMetricId, "p95_latency", "p95 латентность", "warning", true),
                        metricRule(pausedMetricId, "cost_overrun", "Превышение стоимости", "critical", false)
                ),
                List.of(),
                List.of(),
                List.of(),
                List.of(primaryChain()),
                List.of(chainStep(1, true)),
                List.of(),
                List.of(),
                List.of()
        );

        StepVerifier.create(service.getWorkspace(PROJECT_ID, VERSION_ID, "latency", null, "warning", "active", true, null, null, null, 0, 25))
                .assertNext(response -> {
                    assertEquals(1, response.rules().size());
                    assertEquals("p95_latency", response.rules().getFirst().sourceCode());
                    assertEquals(1, response.pageMeta().total());
                    assertEquals(false, response.pageMeta().hasMore());
                })
                .verifyComplete();
    }

    @Test
    void shouldAcknowledgeAlertAndWriteActionHistoryAndAuditEvent() {
        UUID alertId = UUID.randomUUID();
        AgentAlert alert = activeAlert(alertId);
        AtomicReference<AgentOpsAlertEventAction> savedAction = new AtomicReference<>();

        when(alertRepository.findById(alertId)).thenReturn(Mono.just(alert));
        when(alertRepository.save(any(AgentAlert.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(actionRepository.save(any(AgentOpsAlertEventAction.class))).thenAnswer(invocation -> {
            AgentOpsAlertEventAction action = invocation.getArgument(0);
            savedAction.set(action);
            return Mono.just(action);
        });
        when(auditService.record(eq(PROJECT_ID), eq("agent_alert"), eq(alertId), eq("acknowledged"), eq("qa-owner"), anyMap()))
                .thenReturn(Mono.empty());
        when(notificationRepository.findByAlertIdOrderBySentAtDesc(alertId)).thenReturn(Flux.empty());
        when(actionRepository.findByAlertIdOrderByCreatedAtDesc(alertId)).thenReturn(Flux.empty());

        StepVerifier.create(service.acknowledgeAlert(alertId, AgentOpsAlertActionRequest.builder()
                        .projectId(PROJECT_ID)
                        .actor("qa-owner")
                        .comment("Проверено")
                        .build()))
                .assertNext(response -> {
                    assertEquals("acknowledged", response.status());
                    assertEquals("qa-owner", response.acknowledgedBy());
                    assertNotNull(response.acknowledgedAt());
                })
                .verifyComplete();

        assertEquals("ACKNOWLEDGED", alert.getStatus());
        assertEquals("qa-owner", alert.getAcknowledgedBy());
        assertNotNull(savedAction.get());
        assertEquals("acknowledged", savedAction.get().getActionType());
        assertEquals("completed", savedAction.get().getActionStatus());
        assertEquals("qa-owner", savedAction.get().getActor());
        verify(auditService).record(eq(PROJECT_ID), eq("agent_alert"), eq(alertId), eq("acknowledged"), eq("qa-owner"), anyMap());
    }

    @Test
    void shouldResolveAlertAndWriteActionHistoryAndAuditEvent() {
        UUID alertId = UUID.randomUUID();
        AgentAlert alert = activeAlert(alertId);
        AtomicReference<AgentOpsAlertEventAction> savedAction = new AtomicReference<>();

        when(alertRepository.findById(alertId)).thenReturn(Mono.just(alert));
        when(alertRepository.save(any(AgentAlert.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(actionRepository.save(any(AgentOpsAlertEventAction.class))).thenAnswer(invocation -> {
            AgentOpsAlertEventAction action = invocation.getArgument(0);
            savedAction.set(action);
            return Mono.just(action);
        });
        when(auditService.record(eq(PROJECT_ID), eq("agent_alert"), eq(alertId), eq("resolved"), eq("qa-owner"), anyMap()))
                .thenReturn(Mono.empty());
        when(notificationRepository.findByAlertIdOrderBySentAtDesc(alertId)).thenReturn(Flux.empty());
        when(actionRepository.findByAlertIdOrderByCreatedAtDesc(alertId)).thenReturn(Flux.empty());

        StepVerifier.create(service.resolveAlert(alertId, AgentOpsAlertActionRequest.builder()
                        .projectId(PROJECT_ID)
                        .actor("qa-owner")
                        .comment("Исправлено")
                        .build()))
                .assertNext(response -> {
                    assertEquals("resolved", response.status());
                    assertNotNull(response.resolvedAt());
                })
                .verifyComplete();

        assertEquals("RESOLVED", alert.getStatus());
        assertNotNull(alert.getResolvedAt());
        assertNotNull(savedAction.get());
        assertEquals("resolved", savedAction.get().getActionType());
        assertEquals("qa-owner", savedAction.get().getActor());
        verify(auditService).record(eq(PROJECT_ID), eq("agent_alert"), eq(alertId), eq("resolved"), eq("qa-owner"), anyMap());
    }

    @Test
    void shouldCreateEscalationChainFromRequestWithoutDefaultRoute() {
        AtomicReference<AgentOpsEscalationChain> savedChain = new AtomicReference<>();
        AtomicReference<AgentOpsEscalationStep> savedStep = new AtomicReference<>();

        when(chainRepository.findByCode("qa-escalation")).thenReturn(Mono.empty());
        when(chainRepository.clearPrimaryForScope(nullable(UUID.class), nullable(UUID.class))).thenReturn(Mono.empty());
        when(chainRepository.save(any(AgentOpsEscalationChain.class))).thenAnswer(invocation -> {
            AgentOpsEscalationChain chain = invocation.getArgument(0);
            chain.setId(CHAIN_ID);
            savedChain.set(chain);
            return Mono.just(chain);
        });
        when(stepRepository.save(any(AgentOpsEscalationStep.class))).thenAnswer(invocation -> {
            AgentOpsEscalationStep step = invocation.getArgument(0);
            step.setId(UUID.randomUUID());
            savedStep.set(step);
            return Mono.just(step);
        });
        when(stepRepository.findByChainIdOrderBySortOrderAscStepNumberAsc(CHAIN_ID))
                .thenAnswer(invocation -> savedStep.get() == null ? Flux.empty() : Flux.just(savedStep.get()));
        when(auditService.record(nullable(UUID.class), eq("agentops_escalation_chain"), eq(CHAIN_ID), eq("created"), eq("qa-owner"), anyMap()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.createChain(AgentOpsEscalationChainUpsertRequest.builder()
                        .code("QA Escalation")
                        .name("QA escalation")
                        .primary(true)
                        .active(true)
                        .steps(List.of(AgentOpsEscalationChainUpsertRequest.EscalationStepRequest.builder()
                                .stepNumber(1)
                                .title("Уведомить QA")
                                .targetType("channel")
                                .target("#qa-alerts")
                                .waitMinutes(0)
                                .actionType("notify")
                                .terminal(false)
                                .sortOrder(10)
                                .build()))
                        .actor("qa-owner")
                        .build()))
                .assertNext(response -> {
                    assertEquals(CHAIN_ID, response.id());
                    assertEquals("qa-escalation", response.code());
                    assertNull(response.primaryChannel());
                    assertEquals(1, response.steps().size());
                    assertEquals("#qa-alerts", response.steps().getFirst().target());
                })
                .verifyComplete();

        assertNotNull(savedChain.get());
        assertEquals("qa-escalation", savedChain.get().getCode());
        assertNull(savedChain.get().getPrimaryChannel());
        verify(chainRepository).clearPrimaryForScope(nullable(UUID.class), nullable(UUID.class));
        verify(auditService).record(nullable(UUID.class), eq("agentops_escalation_chain"), eq(CHAIN_ID), eq("created"), eq("qa-owner"), anyMap());
    }

    @Test
    void shouldRejectInvalidRuleRequestsBeforePersistence() {
        StepVerifier.create(service.createRule(AgentOpsAlertRuleUpsertRequest.builder()
                        .projectId(PROJECT_ID)
                        .sourceCode("broken_critical_rule")
                        .displayName("Некорректное критическое правило")
                        .severity("critical")
                        .escalationDelayMinutes(-1)
                        .actor("qa-owner")
                        .build()))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("Задержка эскалации не может быть отрицательной"))
                .verify();

        StepVerifier.create(service.createRule(AgentOpsAlertRuleUpsertRequest.builder()
                        .projectId(PROJECT_ID)
                        .sourceCode("unrouted_critical_rule")
                        .displayName("Критическое правило без маршрута")
                        .severity("critical")
                        .actor("qa-owner")
                        .build()))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("Для критического правила нужен маршрут"))
                .verify();

        verify(metadataRepository, never()).save(any(AgentOpsAlertRuleMetadata.class));
    }

    private void stubWorkspace(
            List<EvaluationModelRuleResponse> metricRules,
            List<EvaluationModelGroupRuleResponse> groupRules,
            List<AgentOpsSignalQualityRule> signalRules,
            List<AgentOpsAlertRuleMetadata> metadata,
            List<AgentOpsEscalationChain> chains,
            List<AgentOpsEscalationStep> steps,
            List<AgentAlert> alerts,
            List<AlertNotification> notifications,
            List<AgentOpsAlertEventAction> actions
    ) {
        when(evaluationModelQueryService.getModels(PROJECT_ID)).thenReturn(Flux.just(model()));
        when(evaluationModelQueryService.getRules(VERSION_ID)).thenReturn(Flux.fromIterable(metricRules));
        when(evaluationModelQueryService.getGroupRules(VERSION_ID)).thenReturn(Flux.fromIterable(groupRules));
        when(signalQualityRuleRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.fromIterable(signalRules));
        when(metadataRepository.findForWorkspace(PROJECT_ID)).thenReturn(Flux.fromIterable(metadata));
        when(chainRepository.findActiveForScope(eq(PROJECT_ID), eq(VERSION_ID))).thenReturn(Flux.fromIterable(chains));
        if (!chains.isEmpty()) {
            when(stepRepository.findByChainIds(any(UUID[].class))).thenReturn(Flux.fromIterable(steps));
        }
        when(alertRepository.findRecent(nullable(String.class), nullable(String.class), nullable(String.class), eq(PROJECT_ID), eq(30)))
                .thenReturn(Flux.fromIterable(alerts));
        if (!alerts.isEmpty()) {
            when(notificationRepository.findByAlertIds(any(UUID[].class))).thenReturn(Flux.fromIterable(notifications));
            when(actionRepository.findByAlertIds(any(UUID[].class))).thenReturn(Flux.fromIterable(actions));
        }
    }

    private EvaluationModelSummaryResponse model() {
        return EvaluationModelSummaryResponse.builder()
                .id(MODEL_ID)
                .projectId(PROJECT_ID)
                .name("Стандартные защитные правила оценки")
                .status("published")
                .profileCode("default")
                .domainCode("ai-quality")
                .publishedVersionId(VERSION_ID)
                .build();
    }

    private EvaluationModelRuleResponse metricRule(UUID id, String code, String name, String severity, boolean included) {
        return EvaluationModelRuleResponse.builder()
                .id(id)
                .modelVersionId(VERSION_ID)
                .metricId(UUID.randomUUID())
                .metricCode(code)
                .metricName(name)
                .metricDescription(name + " description")
                .weightPercent(BigDecimal.valueOf(20))
                .warnThreshold(BigDecimal.valueOf(0.1))
                .failThreshold(BigDecimal.valueOf(0.2))
                .aggregation("average")
                .impactMode("FULL")
                .impactWeightFactor(BigDecimal.ONE)
                .normalizationEnabled(true)
                .hardGate("critical".equals(severity) || "high".equals(severity))
                .hardGateAction("block")
                .severity(severity)
                .escalationTarget("#runtime-alerts")
                .escalationPolicy("runtime-quality-guardrails")
                .escalationSlaMinutes(15)
                .included(included)
                .sortOrder(10)
                .build();
    }

    private EvaluationModelGroupRuleResponse groupRule(UUID id, String code, String name, String severity, boolean included) {
        return EvaluationModelGroupRuleResponse.builder()
                .id(id)
                .modelVersionId(VERSION_ID)
                .groupId(UUID.randomUUID())
                .groupCode(code)
                .groupName(name)
                .groupDescription(name + " description")
                .weightPercent(BigDecimal.valueOf(40))
                .warnThreshold(BigDecimal.valueOf(0.8))
                .failThreshold(BigDecimal.valueOf(0.6))
                .aggregation("minimum")
                .impactMode("FULL")
                .impactWeightFactor(BigDecimal.ONE)
                .normalizationEnabled(true)
                .hardGate("critical".equals(severity) || "high".equals(severity))
                .hardGateAction("block")
                .severity(severity)
                .escalationTarget("#group-default-alerts")
                .escalationPolicy("runtime-quality-guardrails")
                .escalationSlaMinutes(30)
                .included(included)
                .sortOrder(20)
                .build();
    }

    private AgentOpsSignalQualityRule signalRule(UUID id, String code, String name, String severity, boolean enabled) {
        return AgentOpsSignalQualityRule.builder()
                .id(id)
                .code(code)
                .name(name)
                .description(name + " description")
                .signalCode(code)
                .conditionType("rate")
                .severity(severity)
                .action("notify")
                .enabled(enabled)
                .updatedAt(NOW)
                .build();
    }

    private AgentOpsAlertRuleMetadata.AgentOpsAlertRuleMetadataBuilder metadata(UUID sourceRuleId) {
        return AgentOpsAlertRuleMetadata.builder()
                .id(UUID.randomUUID())
                .projectId(PROJECT_ID)
                .sourceType("group_rule")
                .sourceRuleId(sourceRuleId)
                .sourceCode("safety")
                .displayName("Rule override")
                .severity("warning")
                .routingTarget("#runtime-alerts")
                .escalationDelayMinutes(30)
                .notificationChannels(jsonService.toJson(List.of("#runtime-alerts")))
                .actionCodes(jsonService.toJson(List.of("notify")))
                .active(true)
                .updatedAt(NOW);
    }

    private AgentOpsEscalationChain primaryChain() {
        return AgentOpsEscalationChain.builder()
                .id(CHAIN_ID)
                .code("runtime-quality-guardrails")
                .name("Стандартные защитные правила оценки")
                .primaryChannel("#runtime-alerts")
                .primary(true)
                .active(true)
                .updatedAt(NOW)
                .build();
    }

    private AgentOpsEscalationStep chainStep(int number, boolean terminal) {
        return AgentOpsEscalationStep.builder()
                .id(UUID.randomUUID())
                .chainId(CHAIN_ID)
                .stepNumber(number)
                .title(number == 1 ? "Уведомить канал" : "Создать инцидент")
                .targetType(number == 1 ? "channel" : "terminal")
                .target(number == 1 ? "#runtime-alerts" : "Контроль релиза")
                .waitMinutes(number == 1 ? 0 : 15)
                .actionType(number == 1 ? "notify" : "create_incident")
                .terminal(terminal)
                .sortOrder(number * 10)
                .build();
    }

    private AgentAlert activeAlert() {
        return activeAlert(UUID.randomUUID());
    }

    private AgentAlert activeAlert(UUID id) {
        return AgentAlert.builder()
                .id(id)
                .alertType("evaluation_guardrail")
                .severity("high")
                .agentId("legal-copilot")
                .agentName("Legal Copilot")
                .title("Риск галлюцинаций")
                .message("Превышен порог риска галлюцинаций")
                .metricName("hallucination_risk")
                .metricValue(0.21)
                .thresholdValue(0.15)
                .status("ACTIVE")
                .triggeredAt(NOW)
                .details(Json.of("{\"scenario\":\"regression\"}"))
                .build();
    }

    private AgentOpsAlertsWorkspaceResponse.AlertRuleRowDto ruleByCode(
            AgentOpsAlertsWorkspaceResponse response,
            String sourceCode
    ) {
        return response.rules().stream()
                .filter(rule -> sourceCode.equals(rule.sourceCode()))
                .findFirst()
                .orElseThrow();
    }
}
