package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricSourceLinkRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSourceHealthSnapshotRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MetricCollectorSourceRoutingTest {

    private final AgentOpsMetricResultRepository metricResultRepository =
            mock(AgentOpsMetricResultRepository.class);
    private final List<MetricValueCollector> collectors = List.of(
            new TelemetryMetricValueCollector(metricResultRepository),
            new RagMetricValueCollector(metricResultRepository),
            new LlmJudgeMetricValueCollector(metricResultRepository),
            new HumanFeedbackMetricValueCollector(metricResultRepository),
            new BillingMetricValueCollector(metricResultRepository),
            new SourceHealthMetricValueCollector(
                    mock(AgentOpsMetricSourceLinkRepository.class),
                    mock(AgentOpsSourceHealthSnapshotRepository.class)
            ),
            new PersistedMetricResultValueCollector(metricResultRepository)
    );

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("sourceRoutes")
    void everyCatalogSourceTypeHasAnExplicitCollectorRoute(
            String sourceType,
            String expectedCollector
    ) {
        AgentOpsMetricDefinition metric = AgentOpsMetricDefinition.builder()
                .code("contract_" + sourceType)
                .sourceType(sourceType)
                .build();

        String actualCollector = collectors.stream()
                .filter(collector -> collector.supports(metric))
                .findFirst()
                .orElseThrow()
                .collectorType();

        assertEquals(expectedCollector, actualCollector);
    }

    @Test
    void persistedFallbackPreservesTheExactRunLineage() {
        UUID runId = UUID.randomUUID();
        UUID resultId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = AgentOpsMetricDefinition.builder()
                .code("contract_audit")
                .sourceType("audit")
                .build();
        when(metricResultRepository.findLatestCollectable(
                "contract_audit",
                null,
                null,
                null,
                runId,
                null,
                null
        )).thenReturn(Flux.just(AgentOpsMetricResult.builder()
                .id(resultId)
                .metricCode("contract_audit")
                .rawValue(new BigDecimal("0.980000"))
                .collectorType("audit")
                .provenance(Json.of("{\"runId\":\"" + runId + "\",\"evidenceId\":\"audit-42\"}"))
                .build()));

        CollectedMetricValue collected = new PersistedMetricResultValueCollector(metricResultRepository)
                .collect(metric, new MetricCollectionContext(
                        runId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        Map.of()
                ))
                .block();

        assertEquals(runId.toString(), collected.provenance().get("runId"));
        assertEquals("audit-42", collected.provenance().get("evidenceId"));
        assertEquals(resultId.toString(), collected.provenance().get("sourceMetricResultId"));
    }

    private static Stream<Arguments> sourceRoutes() {
        return Stream.of(
                Arguments.of("audit", "persisted_metric_result"),
                Arguments.of("billing", "billing"),
                Arguments.of("business", "persisted_metric_result"),
                Arguments.of("cache", "persisted_metric_result"),
                Arguments.of("evaluation", "llm_judge"),
                Arguments.of("feedback", "human_feedback"),
                Arguments.of("policy", "persisted_metric_result"),
                Arguments.of("rag", "rag"),
                Arguments.of("security", "persisted_metric_result"),
                Arguments.of("source_health", "source_health"),
                Arguments.of("telemetry", "telemetry"),
                Arguments.of("testing", "persisted_metric_result"),
                Arguments.of("tooling", "persisted_metric_result"),
                Arguments.of("traceability", "persisted_metric_result"),
                Arguments.of("tracing", "telemetry"),
                Arguments.of("validator", "persisted_metric_result"),
                Arguments.of("workflow", "persisted_metric_result")
        );
    }
}
