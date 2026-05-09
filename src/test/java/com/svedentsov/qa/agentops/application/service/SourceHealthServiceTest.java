package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricSourceLink;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalQualityEvent;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalSource;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSourceHealthSnapshot;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricSourceLinkRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.recommendation.entity.AgentOpsRecommendation;
import com.svedentsov.qa.agentops.domain.recommendation.repository.AgentOpsRecommendationRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalQualityEventRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalSourceRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSourceHealthSnapshotRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SourceHealthServiceTest {

    @Mock
    private AgentOpsSignalSourceRepository sourceRepository;

    @Mock
    private AgentOpsSourceHealthSnapshotRepository snapshotRepository;

    @Mock
    private AgentOpsSignalQualityEventRepository eventRepository;
    @Mock
    private AgentOpsMetricSourceLinkRepository sourceLinkRepository;
    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    @Mock
    private AgentOpsMetricGroupRepository metricGroupRepository;
    @Mock
    private AgentOpsRawSignalRepository rawSignalRepository;
    @Mock
    private AgentOpsRawSignalMetricLinkRepository rawSignalMetricLinkRepository;
    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;
    @Mock
    private AgentOpsRecommendationRepository recommendationRepository;

    private SourceHealthService service;

    @BeforeEach
    void setUp() {
        service = new SourceHealthService(
                sourceRepository,
                snapshotRepository,
                eventRepository,
                sourceLinkRepository,
                metricDefinitionRepository,
                metricGroupRepository,
                rawSignalRepository,
                rawSignalMetricLinkRepository,
                metricResultRepository,
                recommendationRepository,
                new AgentOpsJsonService(new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules())
        );
    }

    @Test
    void shouldCombineSourcesLatestSnapshotsAndOpenEvents() {
        UUID sourceWithSnapshot = UUID.randomUUID();
        UUID sourceWithoutSnapshot = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        when(sourceRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(
                source(sourceWithSnapshot, "llm_telemetry", "LLM Telemetry", "v3"),
                source(sourceWithoutSnapshot, "audit_logs", "Audit Logs", "v1")
        ));
        when(snapshotRepository.findLatestForSources(any(UUID[].class), isNull(), isNull(), eq("all"))).thenReturn(Flux.just(snapshot(sourceWithSnapshot)));
        when(snapshotRepository.findPreviousForSources(any(UUID[].class), any(), eq("all"))).thenReturn(Flux.empty());
        when(snapshotRepository.findHistoryForSources(any(UUID[].class), isNull(), isNull(), eq("all"), eq(200))).thenReturn(Flux.just(snapshot(sourceWithSnapshot)));
        when(recommendationRepository.findOpenBySourceIds(any(UUID[].class))).thenReturn(Flux.just(
                recommendation(UUID.randomUUID(), sourceWithSnapshot, "Восстановить качество источника")
        ));
        when(sourceLinkRepository.findBySourceIds(any())).thenReturn(Flux.just(metricSourceLink(sourceWithSnapshot, metricId)));
        when(metricDefinitionRepository.findAllById(org.mockito.ArgumentMatchers.<Iterable<UUID>>any())).thenReturn(Flux.just(metricDefinition(metricId, groupId)));
        when(metricGroupRepository.findAllById(org.mockito.ArgumentMatchers.<Iterable<UUID>>any())).thenReturn(Flux.just(metricGroup(groupId)));
        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(metricResultRepository.findRecentAgentResultsByMetricCodes(any(String[].class), isNull(), isNull(), eq(500))).thenReturn(Flux.empty());
        when(eventRepository.findEvents(eq(sourceWithSnapshot), eq(true), eq(1), isNull(), isNull(), eq("all"))).thenReturn(Flux.just(
                event(eventId, sourceWithSnapshot)
        ));
        when(eventRepository.findEvents(isNull(), eq(true), eq(10000), isNull(), isNull(), eq("all"))).thenReturn(Flux.just(
                event(eventId, sourceWithSnapshot)
        ));

        StepVerifier.create(service.getDashboard(sourceWithSnapshot, true, 0))
                .assertNext(response -> {
                    assertEquals(2, response.sources().size());
                    var firstSource = response.sources().getFirst();
                    assertEquals("llm_telemetry", firstSource.code());
                    assertEquals("v3.1", firstSource.schemaVersion());
                    assertEquals(BigDecimal.valueOf(88), firstSource.healthScore());
                    assertEquals("medium", firstSource.riskLevel());
                    assertEquals(128L, firstSource.signalsCount());
                    assertEquals(1, firstSource.affectedMetricsCount());
                    assertEquals(1, firstSource.openEventCount());

                    var fallbackSource = response.sources().get(1);
                    assertEquals("audit_logs", fallbackSource.code());
                    assertNull(fallbackSource.healthScore());
                    assertEquals("unknown", fallbackSource.riskLevel());
                    assertEquals(0L, fallbackSource.signalsCount());
                    assertNull(fallbackSource.lastSyncAt());

                    assertEquals(1, response.events().size());
                    assertEquals(eventId, response.events().getFirst().id());
                    assertEquals("freshness_degradation", response.events().getFirst().eventType());
                    assertEquals(9, response.kpis().size());
                    assertEquals("source_health_score", response.kpis().getFirst().code());
                    assertEquals(1, response.kpis().getFirst().history().size());
                    var signalFreshnessHistory = response.kpis().stream()
                            .filter(kpi -> "signal_freshness".equals(kpi.code()))
                            .findFirst()
                            .orElseThrow()
                            .history();
                    assertEquals(1, signalFreshnessHistory.size());
                    assertEquals(new BigDecimal("97.66"), signalFreshnessHistory.getFirst().value());
                    var brokenPipelinesHistory = response.kpis().stream()
                            .filter(kpi -> "broken_pipelines".equals(kpi.code()))
                            .findFirst()
                            .orElseThrow()
                            .history();
                    assertEquals(1, brokenPipelinesHistory.size());
                    assertEquals(new BigDecimal("2.00"), brokenPipelinesHistory.getFirst().value());
                    var unmappedSignalsHistory = response.kpis().stream()
                            .filter(kpi -> "unmapped_signals".equals(kpi.code()))
                            .findFirst()
                            .orElseThrow()
                            .history();
                    assertEquals(1, unmappedSignalsHistory.size());
                    assertEquals(new BigDecimal("4.00"), unmappedSignalsHistory.getFirst().value());
                    assertEquals(BigDecimal.valueOf(88).setScale(2), response.confidenceImpact().sourceHealthScore());
                    assertEquals("llm_telemetry", response.confidenceImpact().topNegativeSources().getFirst().sourceCode());
                    assertEquals("safety_violation_rate", response.metricsUnderThreat().getFirst().metricCode());
                    assertEquals("safety", response.metricsUnderThreat().getFirst().groupCode());
                    assertEquals("medium", response.metricsUnderThreat().getFirst().riskLevel());
                    assertEquals(1, response.selectedSourceImpact().metricImpacts().size());
                    assertEquals(1, response.selectedSourceImpact().recommendedActions().size());
                    assertEquals("Восстановить качество источника", response.selectedSourceImpact().recommendedActions().getFirst().label());
                    assertEquals("stored_recommendation", response.selectedSourceImpact().recommendedActions().getFirst().type());
                    assertEquals(sourceWithSnapshot, response.summary().selectedSourceId());
                })
                .verifyComplete();

        verify(snapshotRepository).findLatestForSources(
                org.mockito.ArgumentMatchers.argThat(ids ->
                        Arrays.equals(ids, new UUID[]{sourceWithSnapshot, sourceWithoutSnapshot})),
                isNull(),
                isNull(),
                eq("all")
        );
    }

    @Test
    void shouldSkipSnapshotQueryWhenThereAreNoSources() {
        when(sourceRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.empty());
        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(eventRepository.findEvents(isNull(), eq(false), eq(25), isNull(), isNull(), eq("all"))).thenReturn(Flux.empty());
        when(eventRepository.findEvents(isNull(), eq(true), eq(10000), isNull(), isNull(), eq("all"))).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(null, false, 25))
                .assertNext(response -> {
                    assertEquals(0, response.sources().size());
                    assertEquals(0, response.events().size());
                    assertEquals(0, response.summary().totalSources());
                    assertEquals(0, response.kpis().getFirst().history().size());
                })
                .verifyComplete();

        verify(snapshotRepository, never()).findLatestForSources(any(UUID[].class), any(), any(), any());
        verify(recommendationRepository, never()).findOpenBySourceIds(any(UUID[].class));
    }

    @Test
    void shouldRecalculateSnapshotsFromEventsWithoutAutoCreatingRecommendations() {
        UUID sourceId = UUID.randomUUID();
        AgentOpsSignalSource source = source(sourceId, "security_events", "Security Events", "v1");
        when(sourceRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(source));
        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(eventRepository.findEvents(isNull(), eq(true), eq(10000))).thenReturn(Flux.just(
                event(UUID.randomUUID(), sourceId),
                event(UUID.randomUUID(), sourceId),
                event(UUID.randomUUID(), sourceId),
                event(UUID.randomUUID(), sourceId),
                event(UUID.randomUUID(), sourceId)
        ));
        when(sourceLinkRepository.findBySourceIds(any(UUID[].class))).thenReturn(Flux.empty());
        when(eventRepository.save(any(AgentOpsSignalQualityEvent.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(snapshotRepository.save(any(AgentOpsSourceHealthSnapshot.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.recalculateSnapshots())
                .expectNext(1)
                .verifyComplete();

        verify(recommendationRepository, never()).save(any(AgentOpsRecommendation.class));
        verify(snapshotRepository).save(argThat(snapshot -> "unknown".equals(snapshot.getEnvironment())));
    }

    private AgentOpsSignalSource source(UUID id, String code, String name, String schemaVersion) {
        return AgentOpsSignalSource.builder()
                .id(id)
                .code(code)
                .name(name)
                .sourceType("telemetry")
                .owner("platform")
                .schemaVersion(schemaVersion)
                .active(true)
                .build();
    }

    private AgentOpsSourceHealthSnapshot snapshot(UUID sourceId) {
        return AgentOpsSourceHealthSnapshot.builder()
                .id(UUID.randomUUID())
                .sourceId(sourceId)
                .signalsCount(128L)
                .metricsUsedCount(12)
                .completenessPercent(BigDecimal.valueOf(98.5))
                .freshnessP95Seconds(BigDecimal.valueOf(120))
                .errorRatePercent(BigDecimal.valueOf(0.12))
                .schemaVersion("v3.1")
                .riskLevel("medium")
                .healthScore(BigDecimal.valueOf(88))
                .details(Json.of("""
                        {
                          "qualityEvents": 6,
                          "highSeverityEvents": 2,
                          "linkedMetrics": 1,
                          "staleSignals": 3,
                          "unmappedSignals": 4,
                          "brokenPipelines": 2,
                          "schemaErrors": 1
                        }
                        """))
                .lastSyncAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                .periodStart(OffsetDateTime.parse("2026-04-24T09:00:00Z"))
                .periodEnd(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                .calculatedAt(OffsetDateTime.parse("2026-04-24T10:05:00Z"))
                .build();
    }

    private AgentOpsMetricSourceLink metricSourceLink(UUID sourceId, UUID metricId) {
        return AgentOpsMetricSourceLink.builder()
                .id(UUID.randomUUID())
                .sourceId(sourceId)
                .metricId(metricId)
                .role("primary")
                .confidence(BigDecimal.valueOf(0.85))
                .build();
    }

    private AgentOpsMetricDefinition metricDefinition(UUID metricId, UUID groupId) {
        return AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("safety_violation_rate")
                .name("Safety Violation Rate")
                .groupId(groupId)
                .active(true)
                .build();
    }

    private AgentOpsMetricGroup metricGroup(UUID groupId) {
        return AgentOpsMetricGroup.builder()
                .id(groupId)
                .code("safety")
                .name("Safety")
                .displayNameEn("Safety")
                .sortOrder(10)
                .active(true)
                .build();
    }

    private AgentOpsSignalQualityEvent event(UUID eventId, UUID sourceId) {
        return AgentOpsSignalQualityEvent.builder()
                .id(eventId)
                .sourceId(sourceId)
                .eventType("freshness_degradation")
                .severity("high")
                .title("Freshness degraded")
                .description("P95 freshness crossed the threshold")
                .detectedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                .build();
    }

    private AgentOpsRecommendation recommendation(UUID recommendationId, UUID sourceId, String title) {
        return AgentOpsRecommendation.builder()
                .id(recommendationId)
                .sourceId(sourceId)
                .title(title)
                .description("Открытая рекомендация из agentops_recommendations")
                .priority("high")
                .status("open")
                .build();
    }
}
