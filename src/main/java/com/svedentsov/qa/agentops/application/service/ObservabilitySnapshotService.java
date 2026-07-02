package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.CostPerformanceQuery;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsDashboardSnapshot;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsDashboardSnapshotRepository;
import com.svedentsov.qa.shared.metrics.MetricService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ObservabilitySnapshotService {

    private static final String DASHBOARD_TYPE = "cost-performance-v2";

    private final AgentOpsDashboardSnapshotRepository snapshotRepository;
    private final ObjectMapper objectMapper;
    private final MetricService metricService;
    private final DatabaseClient databaseClient;

    public Mono<CostPerformanceDashboardResponse> findActual(CostPerformanceQuery query) {
        return snapshotRepository.findActualSnapshot(
                        DASHBOARD_TYPE,
                        toOffset(query.start()),
                        toOffset(query.end()),
                        query.granularity(),
                        query.projectId()
                )
                .flatMap(snapshot -> {
                    metricService.incrementCacheHit();
                    return deserialize(snapshot.getPayloadJson());
                })
                .switchIfEmpty(Mono.defer(() -> {
                    metricService.incrementCacheMiss();
                    return Mono.empty();
                }))
                .onErrorResume(e -> {
                    log.warn("Не удалось прочитать кэш снимка, используется живая агрегация: {}", e.getMessage());
                    return Mono.empty();
                });
    }

    public Mono<Void> save(CostPerformanceQuery query, CostPerformanceDashboardResponse response, int ttlSeconds) {
        return serialize(response)
                .flatMap(payload -> {
                    OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                    UUID id = UUID.randomUUID();
                    
                    DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                            INSERT INTO agentops_dashboard_snapshots 
                                (id, dashboard_type, period_start, period_end, project_id, granularity, payload_json, generated_at, expires_at)
                            VALUES (cast(:id as uuid), :dashboardType, :periodStart, :periodEnd, cast(:projectId as uuid), :granularity, cast(:payload as jsonb), :generatedAt, :expiresAt)
                            """)
                            .bind("id", id)
                            .bind("dashboardType", DASHBOARD_TYPE)
                            .bind("periodStart", toOffset(query.start()))
                            .bind("periodEnd", toOffset(query.end()))
                            .bind("granularity", query.granularity())
                            .bind("payload", payload)
                            .bind("generatedAt", now)
                            .bind("expiresAt", now.plusSeconds(ttlSeconds));
                    
                    spec = query.projectId() == null 
                            ? spec.bindNull("projectId", UUID.class) 
                            : spec.bind("projectId", query.projectId());
                    
                    return spec.fetch().rowsUpdated().then();
                })
                .onErrorResume(e -> {
                    log.warn("Не удалось записать кэш снимка: {}", e.getMessage());
                    return Mono.empty();
                });
    }

    public Mono<Integer> cleanupExpired() {
        return snapshotRepository.deleteExpired(OffsetDateTime.now(ZoneOffset.UTC));
    }

    private Mono<String> serialize(CostPerformanceDashboardResponse response) {
        try {
            return Mono.just(objectMapper.writeValueAsString(response));
        } catch (JsonProcessingException e) {
            return Mono.error(e);
        }
    }

    private Mono<CostPerformanceDashboardResponse> deserialize(String payload) {
        try {
            return Mono.just(objectMapper.readValue(payload, CostPerformanceDashboardResponse.class));
        } catch (JsonProcessingException e) {
            return Mono.error(e);
        }
    }

    private OffsetDateTime toOffset(java.time.Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
