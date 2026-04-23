package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.CostPerformanceQuery;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsDashboardSnapshot;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsDashboardSnapshotRepository;
import com.svedentsov.qa.shared.metrics.MetricService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ObservabilitySnapshotServiceTest {

    @Mock
    private AgentOpsDashboardSnapshotRepository repository;

    @Mock
    private MetricService metricService;

    private ObservabilitySnapshotService service;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        service = new ObservabilitySnapshotService(repository, objectMapper, metricService, null);
    }

    @Test
    void shouldReturnCachedSnapshotAndIncrementCacheHit() throws Exception {
        CostPerformanceDashboardResponse payload = CostPerformanceDashboardResponse.builder()
                .headerMeta(CostPerformanceDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .autoRefreshSeconds(60)
                        .dataFreshness("near-real-time")
                        .build())
                .build();
        String json = objectMapper.writeValueAsString(payload);

        AgentOpsDashboardSnapshot snapshot = AgentOpsDashboardSnapshot.builder()
                .id(UUID.randomUUID())
                .dashboardType("cost-performance")
                .periodStart(OffsetDateTime.now(ZoneOffset.UTC).minusHours(1))
                .periodEnd(OffsetDateTime.now(ZoneOffset.UTC))
                .granularity("day")
                .payloadJson(json)
                .build();

        when(repository.findActualSnapshot(anyString(), any(), any(), anyString(), any()))
                .thenReturn(Mono.just(snapshot));

        CostPerformanceDashboardResponse response = service.findActual(sampleQuery()).block();

        assertNotNull(response);
        assertEquals(60, response.headerMeta().autoRefreshSeconds());
        verify(metricService).incrementCacheHit();
    }

    @Test
    void shouldIncrementCacheMissWhenSnapshotAbsent() {
        when(repository.findActualSnapshot(anyString(), any(), any(), anyString(), any()))
                .thenReturn(Mono.empty());

        CostPerformanceDashboardResponse response = service.findActual(sampleQuery()).block();

        assertNull(response);
        verify(metricService).incrementCacheMiss();
    }

    private CostPerformanceQuery sampleQuery() {
        return CostPerformanceQuery.builder()
                .start(Instant.parse("2026-04-01T00:00:00Z"))
                .end(Instant.parse("2026-04-08T00:00:00Z"))
                .granularity("day")
                .projectId(UUID.fromString("123e4567-e89b-12d3-a456-426614174000"))
                .build();
    }
}