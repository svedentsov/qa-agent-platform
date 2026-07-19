package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelGroupRulesBulkUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelGroupRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRulesBulkUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelVersionUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelGroupRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.ACTOR_ID;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.authenticatedActorResolver;

@ExtendWith(MockitoExtension.class)
class EvaluationModelCommandServiceTest {

    @Mock
    private AgentOpsEvaluationModelRepository modelRepository;

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private AgentOpsEvaluationModelMetricRuleRepository ruleRepository;

    @Mock
    private AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;

    @Mock
    private EvaluationModelValidationService validationService;

    @Mock
    private AgentOpsAuditService auditService;

    @Mock
    private ModelValidationRunService validationRunService;

    @Mock
    private MetricsHubSnapshotService metricsHubSnapshotService;

    private EvaluationModelCommandService service;

    private AgentOpsJsonService jsonService;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules());
        service = new EvaluationModelCommandService(
                modelRepository,
                versionRepository,
                groupRuleRepository,
                ruleRepository,
                validationService,
                auditService,
                authenticatedActorResolver(),
                validationRunService,
                metricsHubSnapshotService,
                jsonService,
                new ScoreVerdictThresholdService(
                        jsonService,
                        BigDecimal.valueOf(80),
                        BigDecimal.valueOf(60),
                        BigDecimal.valueOf(40)
                ),
                new ScoringSettingsResolver(jsonService)
        );
        ReflectionTestUtils.setField(service, "defaultScoringFormula", "weighted_sum");
        ReflectionTestUtils.setField(service, "defaultPassThreshold", BigDecimal.valueOf(80));
        ReflectionTestUtils.setField(service, "defaultWarnThreshold", BigDecimal.valueOf(60));
        ReflectionTestUtils.setField(service, "defaultFailThreshold", BigDecimal.valueOf(40));
    }

    @Test
    void shouldRejectPublishWhenLiveValidationFails() {
        UUID versionId = UUID.randomUUID();
        when(validationService.validate(versionId)).thenReturn(Mono.just(EvaluationModelValidationResponse.builder()
                .modelVersionId(versionId)
                .status("invalid")
                .totalWeightPercent(BigDecimal.valueOf(90))
                .errors(List.of("Сумма весов включенных метрик должна быть 100.000%"))
                .warnings(List.of())
                .build()));
        when(validationRunService.recordValidation(any(), eq(ACTOR_ID))).thenReturn(Mono.empty());

        StepVerifier.create(service.publish(versionId))
                .expectErrorMatches(error ->
                        error instanceof IllegalArgumentException
                                && error.getMessage().contains("Версия модели не прошла валидацию"))
                .verify();

        verify(versionRepository, never()).findById(versionId);
    }

    @Test
    void shouldRecordValidationWithAuthenticatedActorAndIgnoreRequestedActor() {
        UUID versionId = UUID.randomUUID();
        EvaluationModelValidationResponse validation = EvaluationModelValidationResponse.builder()
                .modelVersionId(versionId)
                .status("valid")
                .totalWeightPercent(BigDecimal.valueOf(100))
                .errors(List.of())
                .warnings(List.of())
                .build();
        when(validationService.validate(versionId)).thenReturn(Mono.just(validation));
        when(validationRunService.recordValidation(validation, ACTOR_ID)).thenReturn(Mono.empty());

        StepVerifier.create(service.validate(versionId, "spoofed-request-actor"))
                .expectNext(validation)
                .verifyComplete();

        verify(validationRunService).recordValidation(validation, ACTOR_ID);
    }

    @Test
    void shouldUpdateDraftVersionParameters() {
        UUID versionId = UUID.randomUUID();
        UUID modelId = UUID.randomUUID();
        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .modelId(modelId)
                .version("1.1.0")
                .status("draft")
                .formula("weighted_sum")
                .verdictThresholds(Json.of("{\"pass\":80,\"warn\":60,\"fail\":40}"))
                .normalizationConfig(Json.of("{}"))
                .build();

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(version));
        when(versionRepository.save(any(AgentOpsEvaluationModelVersion.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditService.record(eq(null), eq("evaluation_model_version"), eq(versionId), eq("update_parameters"), eq(ACTOR_ID), any()))
                .thenReturn(Mono.empty());
        when(metricsHubSnapshotService.invalidateAll()).thenReturn(Mono.empty());

        StepVerifier.create(service.updateVersion(versionId, EvaluationModelVersionUpdateRequest.builder()
                        .formula("weighted_sum")
                        .verdictPassThreshold(BigDecimal.valueOf(85))
                        .verdictWarnThreshold(BigDecimal.valueOf(65))
                        .verdictFailThreshold(BigDecimal.valueOf(45))
                        .updatedBy("qa-owner")
                        .build()))
                .assertNext(response -> {
                    assertEquals(versionId, response.id());
                    assertEquals(0, BigDecimal.valueOf(85).compareTo(response.verdictPassThreshold()));
                    assertEquals(0, BigDecimal.valueOf(65).compareTo(response.verdictWarnThreshold()));
                    assertEquals(0, BigDecimal.valueOf(45).compareTo(response.verdictFailThreshold()));
                    assertEquals(0, BigDecimal.valueOf(85).compareTo(response.verdictTargetThreshold()));
                    assertEquals(0, BigDecimal.valueOf(85).compareTo(response.verdictExcellentThreshold()));
                })
                .verifyComplete();
    }

    @Test
    void shouldStoreCustomScoringFormulaInsteadOfRejectingNonDefaultFormula() {
        UUID versionId = UUID.randomUUID();
        UUID modelId = UUID.randomUUID();
        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .modelId(modelId)
                .version("1.1.0")
                .status("draft")
                .formula("weighted_sum")
                .verdictThresholds(Json.of("{\"pass\":80,\"warn\":60,\"fail\":40}"))
                .normalizationConfig(Json.of("{}"))
                .build();

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(version));
        when(versionRepository.save(any(AgentOpsEvaluationModelVersion.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditService.record(eq(null), eq("evaluation_model_version"), eq(versionId), eq("update_parameters"), eq(ACTOR_ID), any()))
                .thenReturn(Mono.empty());
        when(metricsHubSnapshotService.invalidateAll()).thenReturn(Mono.empty());

        StepVerifier.create(service.updateVersion(versionId, EvaluationModelVersionUpdateRequest.builder()
                        .formula("0.35*correctness + 0.65*safety")
                        .updatedBy("qa-owner")
                        .build()))
                .assertNext(response -> assertEquals("0.35*correctness + 0.65*safety", response.formula()))
                .verifyComplete();
    }

    @Test
    void shouldRejectTargetThresholdBelowPassThreshold() {
        UUID versionId = UUID.randomUUID();
        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .modelId(UUID.randomUUID())
                .version("1.1.0")
                .status("draft")
                .formula("weighted_sum")
                .verdictThresholds(Json.of("{\"pass\":80,\"warn\":60,\"fail\":40,\"target\":90,\"excellent\":95}"))
                .build()));

        StepVerifier.create(service.updateVersion(versionId, EvaluationModelVersionUpdateRequest.builder()
                        .verdictTargetThreshold(BigDecimal.valueOf(75))
                        .build()))
                .expectErrorMatches(error ->
                        error instanceof IllegalArgumentException
                                && error.getMessage().contains("Целевой порог должен быть не ниже проходного"))
                .verify();

        verify(versionRepository, never()).save(any(AgentOpsEvaluationModelVersion.class));
    }

    @Test
    void shouldRejectInvalidVersionThresholdOrder() {
        UUID versionId = UUID.randomUUID();
        when(versionRepository.findById(versionId)).thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .modelId(UUID.randomUUID())
                .version("1.1.0")
                .status("draft")
                .formula("weighted_sum")
                .verdictThresholds(Json.of("{\"pass\":80,\"warn\":60,\"fail\":40}"))
                .build()));

        StepVerifier.create(service.updateVersion(versionId, EvaluationModelVersionUpdateRequest.builder()
                        .verdictPassThreshold(BigDecimal.valueOf(50))
                        .verdictWarnThreshold(BigDecimal.valueOf(60))
                        .verdictFailThreshold(BigDecimal.valueOf(40))
                        .build()))
                .expectErrorMatches(error ->
                        error instanceof IllegalArgumentException
                                && error.getMessage().contains("прохождение > предупреждение > критический"))
                .verify();

        verify(versionRepository, never()).save(any(AgentOpsEvaluationModelVersion.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldReplaceDraftGroupRules() {
        UUID versionId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .modelId(UUID.randomUUID())
                .version("1.1.0")
                .status("draft")
                .build();
        EvaluationModelValidationResponse validation = EvaluationModelValidationResponse.builder()
                .modelVersionId(versionId)
                .status("valid")
                .totalWeightPercent(BigDecimal.valueOf(100))
                .errors(List.of())
                .warnings(List.of())
                .build();
        AtomicReference<List<AgentOpsEvaluationModelGroupRule>> savedRules = new AtomicReference<>(List.of());

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(version));
        when(groupRuleRepository.deleteByModelVersionId(versionId)).thenReturn(Mono.just(1));
        when(groupRuleRepository.saveAll(any(Iterable.class))).thenAnswer(invocation -> {
            Iterable<AgentOpsEvaluationModelGroupRule> rules = invocation.getArgument(0);
            List<AgentOpsEvaluationModelGroupRule> saved = new ArrayList<>();
            rules.forEach(saved::add);
            savedRules.set(saved);
            return Flux.fromIterable(saved);
        });
        when(validationService.validate(versionId)).thenReturn(Mono.just(validation));
        when(validationRunService.recordValidation(validation, ACTOR_ID)).thenReturn(Mono.empty());
        when(auditService.record(eq(null), eq("evaluation_model_version"), eq(versionId), eq("update_group_rules"), eq(ACTOR_ID), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.updateGroupRules(versionId, EvaluationModelGroupRulesUpdateRequest.builder()
                        .updatedBy("qa-owner")
                        .groupRules(List.of(EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest.builder()
                                .groupId(groupId)
                                .weightPercent(BigDecimal.valueOf(100))
                                .minValue(BigDecimal.ZERO)
                                .targetValue(BigDecimal.ONE)
                                .warnThreshold(BigDecimal.valueOf(0.8))
                                .failThreshold(BigDecimal.valueOf(0.6))
                                .aggregation("minimum")
                                .scenarioTypes(List.of("functional", "edge"))
                                .impactMode("PARTIAL")
                                .impactWeightFactor(BigDecimal.valueOf(0.5))
                                .normalizationEnabled(false)
                                .normalizationOverride("ratio")
                                .hardGate(true)
                                .included(true)
                                .sortOrder(10)
                                .build()))
                        .build()))
                .expectNext(validation)
                .verifyComplete();

        verify(groupRuleRepository).deleteByModelVersionId(versionId);
        assertEquals(1, savedRules.get().size());
        AgentOpsEvaluationModelGroupRule savedRule = savedRules.get().getFirst();
        assertEquals(versionId, savedRule.getModelVersionId());
        assertEquals(groupId, savedRule.getGroupId());
        assertEquals(0, BigDecimal.valueOf(100).compareTo(savedRule.getWeightPercent()));
        assertEquals("minimum", savedRule.getAggregation());
        assertEquals("PARTIAL", savedRule.getImpactMode());
        assertEquals(false, savedRule.isNormalizationEnabled());
        assertEquals("ratio", savedRule.getNormalizationOverride());
        assertEquals(true, savedRule.isHardGate());
        assertEquals(10, savedRule.getSortOrder());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldBulkUpdateSelectedMetricRulesWithEscalationFields() {
        UUID versionId = UUID.randomUUID();
        UUID hallucinationMetricId = UUID.randomUUID();
        UUID latencyMetricId = UUID.randomUUID();
        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .modelId(UUID.randomUUID())
                .version("1.1.0")
                .status("draft")
                .build();
        AgentOpsEvaluationModelMetricRule hallucinationRule = AgentOpsEvaluationModelMetricRule.builder()
                .modelVersionId(versionId)
                .metricId(hallucinationMetricId)
                .weightPercent(BigDecimal.valueOf(50))
                .aggregation("average")
                .impactMode("FULL")
                .impactWeightFactor(BigDecimal.ONE)
                .normalizationEnabled(true)
                .hardGate(false)
                .included(true)
                .sortOrder(10)
                .build();
        AgentOpsEvaluationModelMetricRule latencyRule = AgentOpsEvaluationModelMetricRule.builder()
                .modelVersionId(versionId)
                .metricId(latencyMetricId)
                .weightPercent(BigDecimal.valueOf(50))
                .aggregation("average")
                .impactMode("FULL")
                .impactWeightFactor(BigDecimal.ONE)
                .normalizationEnabled(true)
                .hardGate(false)
                .included(true)
                .sortOrder(20)
                .build();
        EvaluationModelValidationResponse validation = EvaluationModelValidationResponse.builder()
                .modelVersionId(versionId)
                .status("valid")
                .totalWeightPercent(BigDecimal.valueOf(100))
                .errors(List.of())
                .warnings(List.of())
                .build();

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(version));
        when(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.just(hallucinationRule, latencyRule));
        when(ruleRepository.saveAll(any(Iterable.class))).thenAnswer(invocation -> Flux.fromIterable(invocation.getArgument(0)));
        when(validationService.validate(versionId)).thenReturn(Mono.just(validation));
        when(validationRunService.recordValidation(validation, ACTOR_ID)).thenReturn(Mono.empty());
        when(auditService.record(eq(null), eq("evaluation_model_version"), eq(versionId), eq("bulk_update_rules"), eq(ACTOR_ID), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.bulkUpdateRules(versionId, EvaluationModelRulesBulkUpdateRequest.builder()
                        .metricIds(List.of(hallucinationMetricId))
                        .severity("critical")
                        .escalationTarget("#runtime-alerts")
                        .escalationPolicy("runtime-quality-guardrails")
                        .escalationSlaMinutes(15)
                        .updatedBy("qa-owner")
                        .build()))
                .expectNext(validation)
                .verifyComplete();

        assertEquals("critical", hallucinationRule.getSeverity());
        assertEquals("#runtime-alerts", hallucinationRule.getEscalationTarget());
        assertEquals("runtime-quality-guardrails", hallucinationRule.getEscalationPolicy());
        assertEquals(15, hallucinationRule.getEscalationSlaMinutes());
        assertEquals(null, latencyRule.getEscalationTarget());
        assertEquals(null, latencyRule.getEscalationPolicy());
        assertEquals(null, latencyRule.getEscalationSlaMinutes());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldBulkUpdateSelectedGroupRules() {
        UUID versionId = UUID.randomUUID();
        UUID qualityGroupId = UUID.randomUUID();
        UUID safetyGroupId = UUID.randomUUID();
        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .modelId(UUID.randomUUID())
                .version("1.1.0")
                .status("draft")
                .build();
        AgentOpsEvaluationModelGroupRule qualityRule = AgentOpsEvaluationModelGroupRule.builder()
                .modelVersionId(versionId)
                .groupId(qualityGroupId)
                .weightPercent(BigDecimal.valueOf(50))
                .aggregation("average")
                .impactMode("FULL")
                .impactWeightFactor(BigDecimal.ONE)
                .normalizationEnabled(true)
                .hardGate(false)
                .included(true)
                .sortOrder(10)
                .build();
        AgentOpsEvaluationModelGroupRule safetyRule = AgentOpsEvaluationModelGroupRule.builder()
                .modelVersionId(versionId)
                .groupId(safetyGroupId)
                .weightPercent(BigDecimal.valueOf(50))
                .aggregation("average")
                .impactMode("FULL")
                .impactWeightFactor(BigDecimal.ONE)
                .normalizationEnabled(true)
                .hardGate(false)
                .included(true)
                .sortOrder(20)
                .build();
        EvaluationModelValidationResponse validation = EvaluationModelValidationResponse.builder()
                .modelVersionId(versionId)
                .status("valid")
                .totalWeightPercent(BigDecimal.valueOf(100))
                .errors(List.of())
                .warnings(List.of())
                .build();

        when(versionRepository.findById(versionId)).thenReturn(Mono.just(version));
        when(groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(versionId)).thenReturn(Flux.just(qualityRule, safetyRule));
        when(groupRuleRepository.saveAll(any(Iterable.class))).thenAnswer(invocation -> Flux.fromIterable(invocation.getArgument(0)));
        when(validationService.validate(versionId)).thenReturn(Mono.just(validation));
        when(validationRunService.recordValidation(validation, ACTOR_ID)).thenReturn(Mono.empty());
        when(auditService.record(eq(null), eq("evaluation_model_version"), eq(versionId), eq("bulk_update_group_rules"), eq(ACTOR_ID), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.bulkUpdateGroupRules(versionId, EvaluationModelGroupRulesBulkUpdateRequest.builder()
                        .groupIds(List.of(qualityGroupId))
                        .included(false)
                        .hardGate(true)
                        .aggregation("minimum")
                        .scenarioTypes(List.of("functional"))
                        .impactMode("PARTIAL")
                        .impactWeightFactor(BigDecimal.valueOf(0.5))
                        .normalizationEnabled(false)
                        .normalizationOverride("ratio")
                        .escalationTarget("Качество AI")
                        .escalationPolicy("runtime-quality-guardrails")
                        .escalationSlaMinutes(30)
                        .weightPercent(BigDecimal.valueOf(65))
                        .updatedBy("qa-owner")
                        .build()))
                .expectNext(validation)
                .verifyComplete();

        assertEquals(false, qualityRule.isIncluded());
        assertEquals(true, qualityRule.isHardGate());
        assertEquals("minimum", qualityRule.getAggregation());
        assertEquals("PARTIAL", qualityRule.getImpactMode());
        assertEquals(0, BigDecimal.valueOf(0.5).compareTo(qualityRule.getImpactWeightFactor()));
        assertEquals(false, qualityRule.isNormalizationEnabled());
        assertEquals("ratio", qualityRule.getNormalizationOverride());
        assertEquals("Качество AI", qualityRule.getEscalationTarget());
        assertEquals("runtime-quality-guardrails", qualityRule.getEscalationPolicy());
        assertEquals(30, qualityRule.getEscalationSlaMinutes());
        assertEquals(0, BigDecimal.valueOf(65).compareTo(qualityRule.getWeightPercent()));
        assertEquals(true, safetyRule.isIncluded());
        assertEquals(false, safetyRule.isHardGate());
        assertEquals(0, BigDecimal.valueOf(50).compareTo(safetyRule.getWeightPercent()));
        assertEquals(null, safetyRule.getEscalationTarget());
    }
}
