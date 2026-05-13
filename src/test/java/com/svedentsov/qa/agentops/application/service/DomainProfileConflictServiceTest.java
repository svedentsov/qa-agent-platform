package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DomainProfileConflictServiceTest {

    private final DomainProfileConflictService service = new DomainProfileConflictService();

    @Test
    void shouldDetectWeightAgentThresholdAndEscalationConflicts() {
        UUID metricRuleId = UUID.randomUUID();
        List<DomainProfilesWorkspaceResponse.ConflictDto> conflicts = service.detect(
                List.of(group("quality", BigDecimal.valueOf(60), List.of(metric(metricRuleId)))),
                List.of(),
                "rag"
        );

        assertThat(conflicts)
                .extracting(DomainProfilesWorkspaceResponse.ConflictDto::code)
                .containsExactlyInAnyOrder(
                        "GROUP_WEIGHT_SUM",
                        "NO_SUPPORTED_AGENT_TYPES",
                        "THRESHOLD_ORDER",
                        "ESCALATION_TARGET_MISSING"
                );
        assertThat(conflicts)
                .filteredOn(conflict -> "THRESHOLD_ORDER".equals(conflict.code()))
                .extracting(DomainProfilesWorkspaceResponse.ConflictDto::ruleId)
                .containsExactly(metricRuleId);
        assertThat(conflicts)
                .filteredOn(conflict -> "ESCALATION_TARGET_MISSING".equals(conflict.code()))
                .first()
                .satisfies(conflict -> {
                    assertThat(conflict.title()).isEqualTo("Не задана цель эскалации");
                    assertThat(conflict.affectedEntityName()).isEqualTo("accuracy");
                    assertThat(conflict.suggestedFix()).contains("цель эскалации");
                });
    }

    @Test
    void shouldNotReportConflictsForBalancedProfile() {
        List<DomainProfilesWorkspaceResponse.ConflictDto> conflicts = service.detect(
                List.of(group("quality", BigDecimal.valueOf(100), List.of(validMetric()))),
                List.of("rag-test-data-generator"),
                "rag"
        );

        assertThat(conflicts).isEmpty();
    }

    @Test
    void shouldReportMetricDomainMismatchForIncludedMetricOutsideProfileDomain() {
        UUID metricRuleId = UUID.randomUUID();
        DomainProfilesWorkspaceResponse.MetricRowDto metric = validMetric(metricRuleId, List.of(
                DomainProfilesWorkspaceResponse.MetricDomainDto.builder()
                        .code("security")
                        .name("Безопасность")
                        .build()
        ));

        List<DomainProfilesWorkspaceResponse.ConflictDto> conflicts = service.detect(
                List.of(group("quality", BigDecimal.valueOf(100), List.of(metric))),
                List.of("rag-test-data-generator"),
                "rag"
        );

        assertThat(conflicts)
                .extracting(DomainProfilesWorkspaceResponse.ConflictDto::code)
                .containsExactly("METRIC_DOMAIN_MISMATCH");
        assertThat(conflicts.get(0).message()).contains("домена rag").contains("Безопасность");
        assertThat(conflicts.get(0).ruleId()).isEqualTo(metricRuleId);
        assertThat(conflicts.get(0).title()).isEqualTo("Несовпадение домена метрики");
        assertThat(conflicts.get(0).affectedEntityName()).isEqualTo("latency");
        assertThat(conflicts.get(0).suggestedFix()).contains("каталоге");
    }

    @Test
    void shouldReportMissingHardGateThresholdForGroupAndMetricRules() {
        UUID groupRuleId = UUID.randomUUID();
        UUID metricRuleId = UUID.randomUUID();

        List<DomainProfilesWorkspaceResponse.ConflictDto> conflicts = service.detect(
                List.of(hardGateGroup(groupRuleId, List.of(hardGateMetricWithoutThreshold(metricRuleId)))),
                List.of("rag-test-data-generator"),
                "rag"
        );

        assertThat(conflicts)
                .filteredOn(conflict -> "HARD_GATE_THRESHOLD_MISSING".equals(conflict.code()))
                .extracting(DomainProfilesWorkspaceResponse.ConflictDto::ruleId)
                .containsExactlyInAnyOrder(groupRuleId, metricRuleId);
    }


    @Test
    void shouldNotReportDomainMismatchForUniversalProfile() {
        DomainProfilesWorkspaceResponse.MetricRowDto metric = validMetric(UUID.randomUUID(), List.of());

        List<DomainProfilesWorkspaceResponse.ConflictDto> conflicts = service.detect(
                List.of(group("quality", BigDecimal.valueOf(100), List.of(metric))),
                List.of("rag-test-data-generator"),
                "universal"
        );

        assertThat(conflicts).isEmpty();
    }

    private DomainProfilesWorkspaceResponse.GroupRowDto group(
            String groupCode,
            BigDecimal weight,
            List<DomainProfilesWorkspaceResponse.MetricRowDto> metrics
    ) {
        return DomainProfilesWorkspaceResponse.GroupRowDto.builder()
                .rule(EvaluationModelGroupRuleResponse.builder()
                        .groupCode(groupCode)
                        .weightPercent(weight)
                        .included(true)
                        .build())
                .metrics(metrics)
                .build();
    }

    private DomainProfilesWorkspaceResponse.MetricRowDto metric(UUID ruleId) {
        return DomainProfilesWorkspaceResponse.MetricRowDto.builder()
                .rule(EvaluationModelRuleResponse.builder()
                        .id(ruleId)
                        .metricCode("accuracy")
                        .metricDirection("higher_is_better")
                        .warnThreshold(BigDecimal.valueOf(0.5))
                        .failThreshold(BigDecimal.valueOf(0.7))
                        .hardGate(true)
                        .hardGateAction("escalate")
                        .build())
                .build();
    }

    private DomainProfilesWorkspaceResponse.GroupRowDto hardGateGroup(
            UUID ruleId,
            List<DomainProfilesWorkspaceResponse.MetricRowDto> metrics
    ) {
        return DomainProfilesWorkspaceResponse.GroupRowDto.builder()
                .rule(EvaluationModelGroupRuleResponse.builder()
                        .id(ruleId)
                        .groupCode("quality")
                        .weightPercent(BigDecimal.valueOf(100))
                        .included(true)
                        .hardGate(true)
                        .build())
                .metrics(metrics)
                .build();
    }

    private DomainProfilesWorkspaceResponse.MetricRowDto hardGateMetricWithoutThreshold(UUID ruleId) {
        return DomainProfilesWorkspaceResponse.MetricRowDto.builder()
                .rule(EvaluationModelRuleResponse.builder()
                        .id(ruleId)
                        .metricCode("groundedness")
                        .metricDirection("higher_is_better")
                        .warnThreshold(BigDecimal.valueOf(0.8))
                        .hardGate(true)
                        .included(true)
                        .build())
                .catalogDomains(List.of(DomainProfilesWorkspaceResponse.MetricDomainDto.builder()
                        .code("rag")
                        .name("RAG")
                        .build()))
                .build();
    }

    private DomainProfilesWorkspaceResponse.MetricRowDto validMetric() {
        return validMetric(UUID.randomUUID(), List.of(
                DomainProfilesWorkspaceResponse.MetricDomainDto.builder()
                        .code("rag")
                        .name("RAG")
                        .build()
        ));
    }

    private DomainProfilesWorkspaceResponse.MetricRowDto validMetric(
            UUID ruleId,
            List<DomainProfilesWorkspaceResponse.MetricDomainDto> catalogDomains
    ) {
        return DomainProfilesWorkspaceResponse.MetricRowDto.builder()
                .rule(EvaluationModelRuleResponse.builder()
                        .id(ruleId)
                        .metricCode("latency")
                        .metricDirection("lower_is_better")
                        .warnThreshold(BigDecimal.valueOf(2))
                        .failThreshold(BigDecimal.valueOf(5))
                        .hardGate(false)
                        .included(true)
                        .build())
                .catalogDomains(catalogDomains)
                .build();
    }
}
