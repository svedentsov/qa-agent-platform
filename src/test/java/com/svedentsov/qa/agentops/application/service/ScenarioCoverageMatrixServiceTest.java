package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioCoverageMatrixQuery;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioCoverageMatrixResponse;
import com.svedentsov.qa.agentops.domain.metrics.repository.ScenarioCoverageMatrixReadRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.ScenarioCoverageMatrixReadRepository.RunActivityRow;
import com.svedentsov.qa.agentops.domain.metrics.repository.ScenarioCoverageMatrixReadRepository.ScenarioRow;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScenarioCoverageMatrixServiceTest {

    private static final OffsetDateTime NOW = OffsetDateTime.now(ZoneOffset.UTC).withNano(0);

    @Mock
    private ScenarioCoverageMatrixReadRepository readRepository;

    @Mock
    private AgentRegistryService agentRegistryService;

    private ScenarioCoverageMatrixService service;

    @BeforeEach
    void setUp() {
        service = new ScenarioCoverageMatrixService(
                readRepository,
                agentRegistryService,
                new AgentOpsJsonService(new ObjectMapper()),
                matrixProperties()
        );
    }

    @Test
    void shouldClassifyDimensionsAndCalculateCoverageSignals() {
        UUID functionalRunId = UUID.randomUUID();
        UUID securityRunId = UUID.randomUUID();
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(agent("core-orchestrator", AgentLevel.L4, AgentCategory.TESTING)));
        when(readRepository.findScenarios(any(), any(), any(), any(), anyInt())).thenReturn(Flux.just(
                scenario("functional-1", "Functional happy path", "functional", "functional", 0, 0, 0, null, 30, functionalRunId, NOW.minusDays(1), "completed", "passed", 1, 0, tags("happy-path"), tags(), tags()),
                scenario("security-1", "Security RBAC", "security", "security", 0, 0, 1, BigDecimal.valueOf(0.91), 30, securityRunId, NOW.minusDays(45), "failed", "failed", 1, 1, tags("rbac"), tags("policy"), tags("security")),
                scenario("negative-edge-1", "Negative edge", null, null, 2, 3, 0, null, 30, UUID.randomUUID(), NOW.minusDays(2), "completed", "passed", 1, 0, tags("adversarial", "boundary"), tags(), tags())
        ));
        when(readRepository.findRunActivity(any(), any(), any(), anyInt())).thenReturn(Flux.just(
                new RunActivityRow(functionalRunId, "core-orchestrator", "L4", "prod", "completed", "passed", NOW.minusDays(1)),
                new RunActivityRow(securityRunId, "core-orchestrator", "L4", "prod", "failed", "failed", NOW.minusDays(45))
        ));
        when(readRepository.findDailySnapshots(any(), any(), any(), anyInt())).thenReturn(Flux.just(
                new ScenarioCoverageMatrixReadRepository.SnapshotRow(NOW.toLocalDate().minusDays(1), 2, BigDecimal.valueOf(30), 2, 1),
                new ScenarioCoverageMatrixReadRepository.SnapshotRow(NOW.toLocalDate(), 3, BigDecimal.valueOf(40), 2, 1)
        ));
        when(readRepository.findDetailedDailySnapshots(any(), any(), any(), anyInt())).thenReturn(Flux.just(
                new ScenarioCoverageMatrixReadRepository.DetailedSnapshotRow(NOW.toLocalDate().minusDays(1), "core-orchestrator", "L4", "functional", 1, BigDecimal.valueOf(35), 1, 0),
                new ScenarioCoverageMatrixReadRepository.DetailedSnapshotRow(NOW.toLocalDate(), "core-orchestrator", "L4", "security", 1, BigDecimal.valueOf(20), 1, 1)
        ));

        StepVerifier.create(service.getMatrix(query("agent", false)))
                .assertNext(response -> {
                    assertThat(response.summary().totalAgents()).isEqualTo(1);
                    assertThat(response.summary().totalScenarios()).isEqualTo(3);
                    assertThat(response.summary().duplicateScenarios()).isEqualTo(1);
                    assertThat(response.summary().staleScenarios()).isEqualTo(1);
                    assertThat(response.kpis()).filteredOn(kpi -> "averageCoverage".equals(kpi.key()))
                            .singleElement()
                            .satisfies(kpi -> assertThat(kpi.delta()).isNotNull());

                    ScenarioCoverageMatrixResponse.AgentCoverageRowDto row = response.rows().get(0);
                    assertThat(row.rowType()).isEqualTo("agent");
                    assertThat(row.displayName()).isEqualTo("core-orchestrator");
                    assertThat(row.active()).isTrue();
                    assertThat(row.problem()).isTrue();

                    ScenarioCoverageMatrixResponse.CoverageCellDto functional = cell(row, "functional");
                    assertThat(functional.scenarioCount()).isEqualTo(1);
                    assertThat(functional.freshScenarioCount()).isEqualTo(1);
                    assertThat(functional.passedScenarioCount()).isEqualTo(1);
                    assertThat(functional.coveragePercent()).isEqualByComparingTo("35.8");

                    ScenarioCoverageMatrixResponse.CoverageCellDto security = cell(row, "security");
                    assertThat(security.scenarioCount()).isEqualTo(1);
                    assertThat(security.staleScenarioCount()).isEqualTo(1);
                    assertThat(security.failedScenarioCount()).isEqualTo(1);
                    assertThat(security.duplicateScenarioCount()).isEqualTo(1);
                    assertThat(security.status()).isEqualTo("fail");
                    assertThat(security.riskLevel()).isEqualTo("critical");
                    assertThat(security.formula()).isNotNull();
                    assertThat(security.dataQuality().issues()).contains("Есть устаревшие сценарии", "Есть проваленные сценарии");

                    assertThat(cell(row, "negative").scenarioCount()).isEqualTo(1);
                    assertThat(cell(row, "edge_cases").scenarioCount()).isEqualTo(1);
                    assertThat(response.recommendations().duplicateScenarios()).hasSize(1);
                    assertThat(response.recommendations().missingTests().get(0).priorityScore()).isNotNull();
                    assertThat(response.insights().freshnessBuckets()).extracting(ScenarioCoverageMatrixResponse.FreshnessBucketDto::key)
                            .containsExactly("fresh", "stale");
                    assertThat(response.insights().dimensionTrends()).isNotEmpty();
                    assertThat(response.insights().periodComparison().deltaPercentPoints()).isNotNull();
                    assertThat(response.formula().explanation()).contains("сценариям");
                    assertThat(response.selectedCell()).isNotNull();
                    assertThat(response.selectedCell().scenarios()).isNotEmpty();
                    assertThat(response.selectedCell().dataQuality()).isNotNull();
                })
                .verifyComplete();
    }

    @Test
    void shouldReturnNoDataCellsForRegisteredAgentWithoutScenarios() {
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(agent("idle-agent", AgentLevel.L3, AgentCategory.ANALYTICS)));
        when(readRepository.findScenarios(any(), any(), any(), any(), anyInt())).thenReturn(Flux.empty());
        when(readRepository.findRunActivity(any(), any(), any(), anyInt())).thenReturn(Flux.empty());
        when(readRepository.findDailySnapshots(any(), any(), any(), anyInt())).thenReturn(Flux.empty());
        when(readRepository.findDetailedDailySnapshots(any(), any(), any(), anyInt())).thenReturn(Flux.empty());

        StepVerifier.create(service.getMatrix(query("agent", false)))
                .assertNext(response -> {
                    assertThat(response.summary().totalAgents()).isEqualTo(1);
                    assertThat(response.summary().activeAgents()).isZero();
                    assertThat(response.summary().totalScenarios()).isZero();
                    assertThat(response.rows()).hasSize(1);

                    ScenarioCoverageMatrixResponse.AgentCoverageRowDto row = response.rows().get(0);
                    assertThat(row.displayName()).isEqualTo("idle-agent");
                    assertThat(row.active()).isFalse();
                    assertThat(row.totalScenarios()).isZero();
                    assertThat(row.cells()).allSatisfy(cell -> {
                        assertThat(cell.scenarioCount()).isZero();
                        assertThat(cell.status()).isEqualTo("no_data");
                        assertThat(cell.riskLevel()).isEqualTo("no_data");
                    });
                })
                .verifyComplete();
    }

    private ScenarioCoverageMatrixQuery query(String grouping, boolean problemOnly) {
        return ScenarioCoverageMatrixQuery.builder()
                .periodStart(NOW.minusDays(60))
                .periodEnd(NOW)
                .grouping(grouping)
                .problemOnly(problemOnly)
                .limit(1000)
                .build();
    }

    private AgentDefinition agent(String name, AgentLevel level, AgentCategory category) {
        return new AgentDefinition(name, "agent", "example.Agent", level, category, List.of(), null, null, null, null);
    }

    private ScenarioCoverageMatrixProperties matrixProperties() {
        ScenarioCoverageMatrixProperties properties = new ScenarioCoverageMatrixProperties();
        properties.setDefaultLookbackDays(30);
        properties.setDefaultStaleAfterDays(30);
        properties.setDefaultLimit(20_000);
        properties.setMaxLimit(50_000);
        properties.setTrendDays(7);
        properties.setRecommendationLimit(6);
        properties.setSelectedCellScenarioLimit(12);
        properties.setSelectedCellRunLimit(8);
        properties.setEnvironmentStatusLimit(4);
        properties.setMaxFailedCellsForHighRisk(3);
        properties.setRecommendationEffortSmallMax(2);
        properties.setRecommendationEffortMediumMax(6);
        properties.setDefaultGrouping("level_group_agent");
        properties.setDefaultDensity("comfortable");
        properties.setDefaultDimensionKey("functional");
        properties.setDefaultCheckType("functional");
        properties.setDefaultPackageVersion("v1");
        properties.setDefaultGeneratedVersion("generated");
        properties.setDefaultGeneratedDomain("generated");
        properties.setTargetCoveragePercent(BigDecimal.valueOf(80));
        properties.setWarningCoveragePercent(BigDecimal.valueOf(65));
        properties.setCriticalCoveragePercent(BigDecimal.valueOf(50));
        properties.setDuplicateScoreThreshold(new BigDecimal("0.85"));
        properties.setExistenceWeight(new BigDecimal("0.70"));
        properties.setFreshnessWeight(new BigDecimal("0.20"));
        properties.setPassRateWeight(new BigDecimal("0.10"));
        properties.setRecommendationRiskWeight(new BigDecimal("25"));
        properties.setRecommendationImpactWeight(new BigDecimal("1"));
        properties.setRecommendationEffortWeight(new BigDecimal("0.8"));
        properties.setLevelOrder(List.of("L6", "L5", "L4", "L3", "L2"));
        properties.setLevelLabels(labels());
        properties.setCriticalDimensions(List.of("security", "negative", "traceability"));
        properties.setRisks(List.of("low", "medium", "high", "critical", "no_data"));
        properties.setGroupings(List.of("level_group_agent", "level_agent", "level", "agent"));
        properties.setDimensions(dimensions());
        return properties;
    }

    private Map<String, String> labels() {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("L6", "L6 Ядро");
        labels.put("L5", "L5 Губернаторы");
        labels.put("L4", "L4 Оркестраторы");
        labels.put("L3", "L3 Специалисты");
        labels.put("L2", "L2 Инструменты");
        return labels;
    }

    private Map<String, ScenarioCoverageMatrixProperties.DimensionProperties> dimensions() {
        Map<String, ScenarioCoverageMatrixProperties.DimensionProperties> dimensions = new LinkedHashMap<>();
        dimensions.put("functional", dimension("Функциональные", "Позитивные и основные пользовательские сценарии", "1.20", 12, targets(8, 10, 12, 8, 5)));
        dimensions.put("regression", dimension("Регрессия", "Повторные проверки, базовая линия и защита от дрейфа", "1.10", 10, targets(5, 8, 10, 6, 3)));
        dimensions.put("security", dimension("Безопасность", "Политики, персональные данные, RBAC, злоупотребления и safety-регрессии", "1.20", 6, targets(3, 5, 6, 4, 2)));
        dimensions.put("performance", dimension("Производительность", "Задержка, стоимость, пропускная способность и ресурсные проверки", "1.00", 6, targets(3, 4, 6, 3, 1)));
        dimensions.put("rag", dimension("RAG", "Поиск, цитирование, обоснованность ответов и пробелы базы знаний", "1.00", 5, targets(2, 4, 5, 4, 1)));
        dimensions.put("contract", dimension("Контракт", "API, схемы, контракты данных и совместимость полезной нагрузки", "1.00", 5, targets(2, 4, 5, 3, 1)));
        dimensions.put("negative", dimension("Негативные", "Ошибочные, запрещенные и состязательные сценарии", "1.10", 8, targets(4, 6, 8, 5, 2)));
        dimensions.put("edge_cases", dimension("Граничные случаи", "Граничные значения, редкие ветки и исключения", "1.10", 8, targets(4, 6, 8, 5, 2)));
        dimensions.put("load", dimension("Нагрузка", "Стрессовые и нагрузочные проверки, устойчивость при всплесках", "0.80", 5, targets(2, 3, 5, 2, 1)));
        dimensions.put("traceability", dimension("Трассировка", "Доказательства, происхождение, требования и объяснимые связи", "1.00", 6, targets(3, 5, 6, 4, 2)));
        return dimensions;
    }

    private ScenarioCoverageMatrixProperties.DimensionProperties dimension(String label, String description, String weight, int defaultTarget, Map<String, Integer> targets) {
        ScenarioCoverageMatrixProperties.DimensionProperties properties = new ScenarioCoverageMatrixProperties.DimensionProperties();
        properties.setLabel(label);
        properties.setDescription(description);
        properties.setWeight(new BigDecimal(weight));
        properties.setDefaultTarget(defaultTarget);
        properties.setEnabled(true);
        properties.setTargets(targets);
        return properties;
    }

    private Map<String, Integer> targets(int l6, int l5, int l4, int l3, int l2) {
        Map<String, Integer> targets = new LinkedHashMap<>();
        targets.put("L6", l6);
        targets.put("L5", l5);
        targets.put("L4", l4);
        targets.put("L3", l3);
        targets.put("L2", l2);
        return targets;
    }

    private ScenarioCoverageMatrixResponse.CoverageCellDto cell(ScenarioCoverageMatrixResponse.AgentCoverageRowDto row, String dimension) {
        return row.cells().stream()
                .filter(candidate -> dimension.equals(candidate.dimensionKey()))
                .findFirst()
                .orElseThrow();
    }

    private ScenarioRow scenario(
            String code,
            String name,
            String checkType,
            String scenarioType,
            int negativeVariantsCount,
            int edgeCasesCount,
            int duplicateCount,
            BigDecimal duplicateScore,
            int staleAfterDays,
            UUID lastRunId,
            OffsetDateTime lastRunAt,
            String lastStatus,
            String lastVerdict,
            int runCount,
            int failedCount,
            Json tags,
            Json riskTags,
            Json checkedMetrics
    ) {
        return new ScenarioRow(
                UUID.randomUUID(),
                "package",
                UUID.randomUUID(),
                null,
                "core-package",
                "Core package",
                code,
                name,
                name,
                "core",
                checkType,
                scenarioType,
                "v1",
                "core-orchestrator",
                "L4",
                "Testing",
                "prod",
                null,
                tags("L4"),
                tags,
                riskTags,
                checkedMetrics,
                negativeVariantsCount,
                edgeCasesCount,
                duplicateCount,
                duplicateScore,
                staleAfterDays,
                lastRunId,
                lastRunAt,
                lastStatus,
                lastVerdict,
                BigDecimal.valueOf(0.91),
                runCount,
                failedCount
        );
    }

    private Json tags(String... values) {
        if (values == null || values.length == 0) {
            return Json.of("[]");
        }
        return Json.of("[\"" + String.join("\",\"", values) + "\"]");
    }
}
