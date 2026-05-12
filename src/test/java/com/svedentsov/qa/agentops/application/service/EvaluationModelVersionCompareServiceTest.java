package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionCompareResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvaluationModelVersionCompareServiceTest {

    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    @Mock
    private EvaluationModelQueryService queryService;

    private EvaluationModelVersionCompareService service;
    private AgentOpsJsonService jsonService;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new EvaluationModelVersionCompareService(
                versionRepository,
                queryService,
                new ScoreVerdictThresholdService(jsonService, BigDecimal.valueOf(80), BigDecimal.valueOf(60), BigDecimal.valueOf(40)),
                new ScoringSettingsResolver(jsonService)
        );
    }

    @Test
    void shouldReportChangedWeightHardGateAndThresholds() {
        UUID leftVersionId = UUID.randomUUID();
        UUID rightVersionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        stubVersions(
                version(leftVersionId, "1.0.0", thresholds(80, 60, 40)),
                version(rightVersionId, "1.1.0", thresholds(85, 65, 45))
        );
        when(queryService.getRules(leftVersionId)).thenReturn(Flux.just(rule(metricId, "accuracy", 20, false, "block", "medium")));
        when(queryService.getRules(rightVersionId)).thenReturn(Flux.just(rule(metricId, "accuracy", 25, true, "fail", "critical")));
        when(queryService.getGroupRules(leftVersionId)).thenReturn(Flux.empty());
        when(queryService.getGroupRules(rightVersionId)).thenReturn(Flux.empty());

        EvaluationModelVersionCompareResponse response = service.compare(leftVersionId, rightVersionId).block();

        assertTrue(response.summary().changed() >= 5);
        assertTrue(response.summary().thresholdsChanged());
        assertTrue(response.diffs().stream().anyMatch(diff -> "weightPercent".equals(diff.field())
                && BigDecimal.valueOf(5).compareTo(diff.delta()) == 0));
        assertTrue(response.diffs().stream().anyMatch(diff -> "hardGate".equals(diff.field())));
        assertTrue(response.diffs().stream().anyMatch(diff -> "hardGateAction".equals(diff.field())
                && "fail".equals(diff.rightValue())));
    }

    @Test
    void shouldReportAddedAndRemovedMetrics() {
        UUID leftVersionId = UUID.randomUUID();
        UUID rightVersionId = UUID.randomUUID();
        UUID removedMetricId = UUID.randomUUID();
        UUID addedMetricId = UUID.randomUUID();
        stubVersions(version(leftVersionId, "1.0.0", null), version(rightVersionId, "1.1.0", null));
        when(queryService.getRules(leftVersionId)).thenReturn(Flux.just(rule(removedMetricId, "legacy_metric", 100, false, "block", "medium")));
        when(queryService.getRules(rightVersionId)).thenReturn(Flux.just(rule(addedMetricId, "new_metric", 100, false, "block", "medium")));
        when(queryService.getGroupRules(leftVersionId)).thenReturn(Flux.empty());
        when(queryService.getGroupRules(rightVersionId)).thenReturn(Flux.empty());

        EvaluationModelVersionCompareResponse response = service.compare(leftVersionId, rightVersionId).block();

        assertEquals(1, response.summary().added());
        assertEquals(1, response.summary().removed());
        assertTrue(response.diffs().stream().anyMatch(diff -> "presence".equals(diff.field())
                && "new_metric".equals(diff.entityCode())
                && diff.leftValue() == null));
        assertTrue(response.diffs().stream().anyMatch(diff -> "presence".equals(diff.field())
                && "legacy_metric".equals(diff.entityCode())
                && diff.rightValue() == null));
    }

    private void stubVersions(AgentOpsEvaluationModelVersion left, AgentOpsEvaluationModelVersion right) {
        when(versionRepository.findById(left.getId())).thenReturn(Mono.just(left));
        when(versionRepository.findById(right.getId())).thenReturn(Mono.just(right));
    }

    private AgentOpsEvaluationModelVersion version(UUID id, String version, Json thresholds) {
        return AgentOpsEvaluationModelVersion.builder()
                .id(id)
                .version(version)
                .verdictThresholds(thresholds)
                .build();
    }

    private Json thresholds(int pass, int warn, int fail) {
        return jsonService.toJson(java.util.Map.of("pass", pass, "warn", warn, "fail", fail));
    }

    private EvaluationModelRuleResponse rule(
            UUID metricId,
            String metricCode,
            double weight,
            boolean hardGate,
            String hardGateAction,
            String severity
    ) {
        return EvaluationModelRuleResponse.builder()
                .id(UUID.randomUUID())
                .modelVersionId(UUID.randomUUID())
                .metricId(metricId)
                .metricCode(metricCode)
                .metricName(metricCode)
                .groupId(UUID.randomUUID())
                .weightPercent(BigDecimal.valueOf(weight))
                .targetValue(BigDecimal.valueOf(0.90))
                .warnThreshold(BigDecimal.valueOf(0.80))
                .failThreshold(BigDecimal.valueOf(0.60))
                .hardGate(hardGate)
                .hardGateAction(hardGateAction)
                .severity(severity)
                .impactMode("FULL")
                .included(true)
                .sortOrder(10)
                .build();
    }
}
