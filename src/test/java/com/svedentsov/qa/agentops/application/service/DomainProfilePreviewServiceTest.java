package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DomainProfilePreviewServiceTest {

    private final DomainProfilePreviewService service = new DomainProfilePreviewService();

    @Test
    void shouldBuildLocalizedRulePreviewWithEnvironmentOverride() {
        Map<String, Object> preview = service.build(profile(), matrix(), "Prod");

        assertThat(preview)
                .containsEntry("профиль", "Качество RAG")
                .containsEntry("код_профиля", "rag_quality")
                .containsEntry("домен", "rag")
                .containsEntry("среда", "Prod")
                .containsEntry("статус", "Активен")
                .containsEntry("логика_жестких_порогов", "любой_провал");

        List<?> groups = (List<?>) preview.get("группы");
        assertThat(groups).hasSize(1);
        Map<?, ?> group = (Map<?, ?>) groups.getFirst();
        assertThat(group.get("название")).isEqualTo("Качество ответа");

        List<?> metrics = (List<?>) group.get("метрики");
        Map<?, ?> metric = (Map<?, ?>) metrics.getFirst();
        assertThat(metric.get("название")).isEqualTo("Точность");
        assertThat(metric.get("действие_порога")).isEqualTo("Блокировать");
        assertThat(metric.get("происхождение")).isEqualTo("Переопределено");
        assertThat(metric.get("переопределение_среды")).isEqualTo(List.of("вес", "пороги", "жесткий_порог"));
    }

    @Test
    void shouldReturnEmptyPreviewWhenProfileIsMissing() {
        Map<String, Object> preview = service.build(null, null, "");

        assertThat(preview)
                .containsEntry("профиль", null)
                .containsEntry("среда", null);
        assertThat((List<?>) preview.get("группы")).isEmpty();
    }

    private DomainProfilesWorkspaceResponse.ProfileDto profile() {
        return DomainProfilesWorkspaceResponse.ProfileDto.builder()
                .id(UUID.randomUUID())
                .name("Качество RAG")
                .profileCode("rag_quality")
                .domainCode("rag")
                .inheritsFromName("Universal Default")
                .supportedAgentTypes(List.of("rag-test-data-generator"))
                .build();
    }

    private DomainProfilesWorkspaceResponse.ProfileMatrixDto matrix() {
        return DomainProfilesWorkspaceResponse.ProfileMatrixDto.builder()
                .version("1.0")
                .status("active")
                .conflicts(List.of())
                .groups(List.of(DomainProfilesWorkspaceResponse.GroupRowDto.builder()
                        .origin("inherited")
                        .rule(EvaluationModelGroupRuleResponse.builder()
                                .groupCode("quality")
                                .groupName("Качество ответа")
                                .weightPercent(BigDecimal.valueOf(60))
                                .build())
                        .metrics(List.of(DomainProfilesWorkspaceResponse.MetricRowDto.builder()
                                .origin("overridden")
                                .environmentOverride(DomainProfilesWorkspaceResponse.EnvironmentOverrideDto.builder()
                                        .weightPercent(BigDecimal.valueOf(20))
                                        .warnThreshold(BigDecimal.valueOf(0.9))
                                        .failThreshold(BigDecimal.valueOf(0.65))
                                        .hardGate(true)
                                        .hardGateAction("block")
                                        .build())
                                .rule(EvaluationModelRuleResponse.builder()
                                        .metricCode("accuracy")
                                        .metricName("Точность")
                                        .weightPercent(BigDecimal.valueOf(20))
                                        .targetValue(BigDecimal.valueOf(0.85))
                                        .warnThreshold(BigDecimal.valueOf(0.8))
                                        .failThreshold(BigDecimal.valueOf(0.6))
                                        .hardGate(true)
                                        .hardGateAction("block")
                                        .build())
                                .build()))
                        .build()))
                .build();
    }
}
