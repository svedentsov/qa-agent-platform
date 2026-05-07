package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.SignalAnomalyDashboardResponse;
import com.svedentsov.qa.agentops.application.query.SignalAnomalyDashboardQuery;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.SignalAnomalyReadRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.SignalAnomalyReadRepository.SignalValueRow;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SignalAnomalyDashboardServiceTest {

    @Mock
    private SignalAnomalyReadRepository readRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    @Mock
    private AgentOpsMetricGroupRepository metricGroupRepository;

    private SignalAnomalyDashboardService service;

    @BeforeEach
    void setUp() {
        service = new SignalAnomalyDashboardService(
                readRepository,
                metricDefinitionRepository,
                metricGroupRepository,
                new SignalMetricAliasService(),
                new SignalAnomalyDetectionService(),
                new AgentOpsJsonService(new ObjectMapper())
        );
    }

    @Test
    void shouldBuildDashboardFromRuntimeSignalValues() {
        UUID groupId = UUID.randomUUID();
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(metric(groupId)));
        when(metricGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(group(groupId)));
        when(readRepository.findSignalValues(
                nullable(UUID.class),
                nullable(UUID.class),
                nullable(String.class),
                nullable(String.class),
                nullable(String.class),
                nullable(String.class),
                any(OffsetDateTime.class),
                any(OffsetDateTime.class),
                anyInt()
        )).thenReturn(
                Flux.fromIterable(List.of(
                        row(10, "0.02"),
                        row(11, "0.025"),
                        row(12, "0.12")
                )),
                Flux.fromIterable(List.of(
                        row(0, "0.020"),
                        row(1, "0.021"),
                        row(2, "0.019"),
                        row(3, "0.020"),
                        row(4, "0.022")
                ))
        );

        SignalAnomalyDashboardQuery query = new SignalAnomalyDashboardQuery(
                null,
                null,
                Instant.parse("2026-05-06T00:00:00Z"),
                Instant.parse("2026-05-07T00:00:00Z"),
                Instant.parse("2026-05-05T00:00:00Z"),
                Instant.parse("2026-05-06T00:00:00Z"),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                "hallucination_rate",
                10,
                5
        );

        StepVerifier.create(service.getDashboard(query))
                .assertNext(response -> {
                    assertEquals(1, response.summary().activeAnomalies());
                    assertEquals("critical", response.summary().status());
                    assertFalse(response.anomalies().isEmpty());
                    assertEquals("hallucination_rate", response.signals().get(0).signalCode());
                    assertEquals("hallucination_risk", response.anomalies().get(0).affectedMetrics().get(0).metricCode());
                    assertEquals("hallucination_rate", response.selectedSignal().signalCode());
                    assertFalse(response.selectedSignal().recommendedActions().isEmpty());
                    assertEquals("ok", response.dataQuality().status());
                })
                .verifyComplete();
    }

    private AgentOpsMetricDefinition metric(UUID groupId) {
        return AgentOpsMetricDefinition.builder()
                .id(UUID.randomUUID())
                .code("hallucination_risk")
                .name("Риск галлюцинаций")
                .groupId(groupId)
                .unit("ratio")
                .direction("lower_is_better")
                .build();
    }

    private AgentOpsMetricGroup group(UUID groupId) {
        return AgentOpsMetricGroup.builder()
                .id(groupId)
                .code("safety")
                .name("Безопасность")
                .build();
    }

    private SignalValueRow row(int hour, String value) {
        UUID runId = UUID.randomUUID();
        OffsetDateTime timestamp = OffsetDateTime.of(2026, 5, 6, hour, 0, 0, 0, ZoneOffset.UTC);
        return new SignalValueRow(
                UUID.randomUUID(),
                runId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Исследовательский агент",
                "L3",
                "продакшен",
                "hallucination_rate",
                "Частота галлюцинаций",
                "raw",
                new BigDecimal(value),
                "ratio",
                "runtime",
                "healthy",
                Json.of("[\"hallucination_risk\"]"),
                Json.of("[\"hallucination_risk\"]"),
                timestamp,
                timestamp,
                new BigDecimal("87.50"),
                "warning"
        );
    }
}
