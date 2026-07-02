package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.MetricsHubResponse;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsDashboardSnapshotRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class MetricsHubSnapshotService {

    private static final String DASHBOARD_TYPE = "metrics-hub-v1";

    private final AgentOpsDashboardSnapshotRepository snapshotRepository;
    private final ObjectMapper objectMapper;
    private final DatabaseClient databaseClient;

    public Mono<MetricsHubResponse> findActual(
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd,
            UUID compareModelVersionId
    ) {
        if (start == null || end == null) {
            return Mono.empty();
        }
        return snapshotRepository.findActualSnapshot(
                        DASHBOARD_TYPE,
                        toOffset(start),
                        toOffset(end),
                        cacheKey(modelVersionId, agentName, compareStart, compareEnd, compareModelVersionId),
                        projectId
                )
                .flatMap(snapshot -> deserialize(snapshot.getPayloadJson()))
                .onErrorResume(error -> {
                    log.warn("Не удалось прочитать кэш снимка центра метрик: {}", error.getMessage());
                    return Mono.empty();
                });
    }

    public Mono<Void> save(
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd,
            UUID compareModelVersionId,
            MetricsHubResponse response,
            int ttlSeconds
    ) {
        if (start == null || end == null) {
            return Mono.empty();
        }
        return serialize(response)
                .flatMap(payload -> {
                    OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                    DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                            INSERT INTO agentops_dashboard_snapshots
                                (id, dashboard_type, period_start, period_end, project_id, granularity, payload_json, generated_at, expires_at)
                            VALUES (cast(:id as uuid), :dashboardType, :periodStart, :periodEnd, cast(:projectId as uuid), :granularity, cast(:payload as jsonb), :generatedAt, :expiresAt)
                            """)
                            .bind("id", UUID.randomUUID())
                            .bind("dashboardType", DASHBOARD_TYPE)
                            .bind("periodStart", toOffset(start))
                            .bind("periodEnd", toOffset(end))
                            .bind("granularity", cacheKey(modelVersionId, agentName, compareStart, compareEnd, compareModelVersionId))
                            .bind("payload", payload)
                            .bind("generatedAt", now)
                            .bind("expiresAt", now.plusSeconds(ttlSeconds));
                    spec = projectId == null ? spec.bindNull("projectId", UUID.class) : spec.bind("projectId", projectId);
                    return spec.fetch().rowsUpdated().then();
                })
                .onErrorResume(error -> {
                    log.warn("Не удалось записать кэш снимка центра метрик: {}", error.getMessage());
                    return Mono.empty();
                });
    }

    public Mono<Integer> invalidateAll() {
        return databaseClient.sql("DELETE FROM agentops_dashboard_snapshots WHERE dashboard_type = :dashboardType")
                .bind("dashboardType", DASHBOARD_TYPE)
                .fetch()
                .rowsUpdated()
                .map(Long::intValue);
    }

    private String cacheKey(
            UUID modelVersionId,
            String agentName,
            Instant compareStart,
            Instant compareEnd,
            UUID compareModelVersionId
    ) {
        return "model=%s;agent=%s;compareStart=%s;compareEnd=%s;compareModel=%s".formatted(
                modelVersionId == null ? "default" : modelVersionId,
                agentName == null || agentName.isBlank() ? "*" : agentName.trim(),
                compareStart == null ? "-" : compareStart,
                compareEnd == null ? "-" : compareEnd,
                compareModelVersionId == null ? "-" : compareModelVersionId
        );
    }

    private Mono<String> serialize(MetricsHubResponse response) {
        try {
            return Mono.just(objectMapper.writeValueAsString(response));
        } catch (JsonProcessingException e) {
            return Mono.error(e);
        }
    }

    private Mono<MetricsHubResponse> deserialize(String payload) {
        try {
            return Mono.just(objectMapper.readValue(payload, MetricsHubResponse.class));
        } catch (JsonProcessingException e) {
            return Mono.error(e);
        }
    }

    private OffsetDateTime toOffset(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
