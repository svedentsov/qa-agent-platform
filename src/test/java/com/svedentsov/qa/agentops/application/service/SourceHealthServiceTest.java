package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalQualityEvent;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalSource;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSourceHealthSnapshot;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalQualityEventRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalSourceRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSourceHealthSnapshotRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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

    private SourceHealthService service;

    @BeforeEach
    void setUp() {
        service = new SourceHealthService(sourceRepository, snapshotRepository, eventRepository);
    }

    @Test
    void shouldCombineSourcesLatestSnapshotsAndOpenEvents() {
        UUID sourceWithSnapshot = UUID.randomUUID();
        UUID sourceWithoutSnapshot = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        when(sourceRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(
                source(sourceWithSnapshot, "llm_telemetry", "LLM Telemetry", "v3"),
                source(sourceWithoutSnapshot, "audit_logs", "Audit Logs", "v1")
        ));
        when(snapshotRepository.findLatestForSources(any())).thenReturn(Flux.just(snapshot(sourceWithSnapshot)));
        when(eventRepository.findEvents(eq(sourceWithSnapshot), eq(true), eq(1))).thenReturn(Flux.just(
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

                    var fallbackSource = response.sources().get(1);
                    assertEquals("audit_logs", fallbackSource.code());
                    assertEquals(BigDecimal.valueOf(100), fallbackSource.healthScore());
                    assertEquals("low", fallbackSource.riskLevel());
                    assertEquals(0L, fallbackSource.signalsCount());
                    assertNull(fallbackSource.lastSyncAt());

                    assertEquals(1, response.events().size());
                    assertEquals(eventId, response.events().getFirst().id());
                    assertEquals("freshness_degradation", response.events().getFirst().eventType());
                })
                .verifyComplete();

        verify(snapshotRepository).findLatestForSources(
                org.mockito.ArgumentMatchers.argThat(ids ->
                        Arrays.equals(ids, new UUID[]{sourceWithSnapshot, sourceWithoutSnapshot}))
        );
    }

    @Test
    void shouldSkipSnapshotQueryWhenThereAreNoSources() {
        when(sourceRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.empty());
        when(eventRepository.findEvents(eq(null), eq(false), eq(25))).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(null, false, 25))
                .assertNext(response -> {
                    assertEquals(0, response.sources().size());
                    assertEquals(0, response.events().size());
                })
                .verifyComplete();

        verify(snapshotRepository, never()).findLatestForSources(any());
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
                .lastSyncAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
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
}
