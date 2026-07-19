package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.SignalMetricLinksUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAuditEventResponse;
import com.svedentsov.qa.agentops.api.dto.response.RawSignalRegistryResponse;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalQualityEvent;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalSource;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalQualityEventRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalSourceRepository;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.ACTOR_ID;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.authenticatedActorResolver;

@ExtendWith(MockitoExtension.class)
class RawSignalRegistryServiceTest {

    @Mock
    private AgentOpsRawSignalRepository rawSignalRepository;

    @Mock
    private AgentOpsRawSignalMetricLinkRepository rawSignalMetricLinkRepository;

    @Mock
    private AgentOpsSignalSourceRepository sourceRepository;

    @Mock
    private AgentOpsSignalQualityEventRepository qualityEventRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    @Mock
    private AgentOpsMetricGroupRepository metricGroupRepository;

    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;

    @Mock
    private AgentOpsAuditService auditService;

    private AgentOpsJsonService jsonService;
    private RawSignalRegistryService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new RawSignalRegistryService(
                rawSignalRepository,
                rawSignalMetricLinkRepository,
                sourceRepository,
                qualityEventRepository,
                metricDefinitionRepository,
                metricGroupRepository,
                runReadModelRepository,
                auditService,
                authenticatedActorResolver(),
                jsonService
        );
    }

    @Test
    void shouldFilterSignalsAndBuildFacets() {
        AgentOpsSignalSource telemetry = source("llm_telemetry", "Run Telemetry");
        AgentOpsSignalSource tools = source("tool_execution_traces", "Tool Calls");
        AgentOpsRawSignal promptTokens = signal(
                "prompt_tokens",
                "Prompt Tokens",
                "tokens",
                telemetry.getId(),
                true,
                "excellent",
                BigDecimal.valueOf(0.0002),
                List.of("GenAI", "Cost")
        );
        AgentOpsRawSignal timeoutCount = signal(
                "timeout_count",
                "Timeout Count",
                "tooling",
                tools.getId(),
                true,
                "attention",
                BigDecimal.valueOf(0.0034),
                List.of("Reliability", "UX")
        );
        AgentOpsRawSignalMetricLink promptLink = link(promptTokens.getId(), UUID.randomUUID());

        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(promptTokens, timeoutCount));
        when(sourceRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(telemetry, tools));
        when(rawSignalMetricLinkRepository.findBySignalIds(any())).thenReturn(Flux.just(promptLink));
        when(qualityEventRepository.findEvents(isNull(), eq(true), eq(10_000))).thenReturn(Flux.empty());

        StepVerifier.create(service.searchSignals(
                        "prompt",
                        telemetry.getId(),
                        "tokens",
                        "GenAI",
                        "excellent",
                        true,
                        true,
                        0,
                        50,
                        "code"
                ))
                .assertNext(response -> {
                    assertEquals(1, response.items().size());
                    assertEquals("prompt_tokens", response.items().getFirst().code());
                    assertEquals(2, response.sources().size());
                    assertTrue(response.facets().categories().stream().anyMatch(facet -> "tokens".equals(facet.value())));
                    assertEquals(1, response.pageMeta().total());
                    assertFalse(response.pageMeta().hasMore());
                })
                .verifyComplete();
    }

    @Test
    void shouldBuildDetailPanelWithMetricUsageAndWarnings() {
        AgentOpsSignalSource tools = source("tool_execution_traces", "Tool Calls");
        AgentOpsRawSignal timeoutCount = signal(
                "timeout_count",
                "Timeout Count",
                "tooling",
                tools.getId(),
                true,
                "attention",
                BigDecimal.valueOf(0.0034),
                List.of("Reliability", "UX")
        );
        AgentOpsMetricGroup reliability = group("reliability", "Reliability");
        AgentOpsMetricDefinition timeoutRate = metric("timeout_rate", "Timeout Rate", reliability.getId());
        AgentOpsRawSignalMetricLink link = link(timeoutCount.getId(), timeoutRate.getId());
        AgentOpsSignalQualityEvent event = AgentOpsSignalQualityEvent.builder()
                .id(UUID.randomUUID())
                .sourceId(tools.getId())
                .eventType("missing_rate_spike")
                .severity("medium")
                .title("Missing Rate spike")
                .description("timeout_count crossed the attention threshold.")
                .payload(jsonService.toJson(Map.of("signalCode", "timeout_count")))
                .detectedAt(OffsetDateTime.parse("2026-04-26T10:15:00Z"))
                .build();
        AgentRunReadModel timeoutRun = AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName("tool-orchestrator")
                .status("completed")
                .verdict("PASS")
                .startedAt(OffsetDateTime.parse("2026-04-26T10:16:00Z"))
                .outputResult(jsonService.toJson(Map.of("metrics", Map.of("timeout_count", 1))))
                .build();

        when(rawSignalRepository.findById(timeoutCount.getId())).thenReturn(Mono.just(timeoutCount));
        when(sourceRepository.findById(tools.getId())).thenReturn(Mono.just(tools));
        when(rawSignalMetricLinkRepository.findBySignalId(timeoutCount.getId())).thenReturn(Flux.just(link));
        when(qualityEventRepository.findEvents(eq(tools.getId()), eq(false), eq(100))).thenReturn(Flux.just(event));
        when(metricGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(reliability));
        when(metricDefinitionRepository.findAllById(anyIterable())).thenReturn(Flux.just(timeoutRate));
        when(runReadModelRepository.findRuns(any(), any(), isNull(), anyInt())).thenReturn(Flux.just(timeoutRun));
        when(auditService.getAuditEvents(eq("raw_signal"), eq(timeoutCount.getId()), eq(50))).thenReturn(Flux.empty());

        StepVerifier.create(service.getSignalDetail(timeoutCount.getId()))
                .assertNext(response -> {
                    assertEquals("timeout_count", response.signal().code());
                    assertEquals(tools.getName(), response.source().name());
                    assertEquals(1, response.metrics().size());
                    assertEquals("timeout_rate", response.metrics().getFirst().code());
                    assertEquals(2, response.derivedSignals().size());
                    assertFalse(response.sampleValues().isEmpty());
                    assertEquals(timeoutRun.id(), response.relatedRuns().getFirst().runId());
                    assertTrue(response.warnings().stream().anyMatch(warning -> event.getTitle().equals(warning.title())));
                    assertTrue(response.warnings().stream().anyMatch(warning -> warning.title() != null && warning.title().contains("доля пропусков")));
                    assertEquals(1, response.events().size());
                })
                .verifyComplete();
    }

    @Test
    void shouldReturnNullSourceWhenSignalSourceIsMissing() {
        UUID missingSourceId = UUID.randomUUID();
        AgentOpsRawSignal orphanSignal = signal(
                "orphan_signal",
                "Orphan Signal",
                "runtime",
                missingSourceId,
                true,
                "attention",
                BigDecimal.ZERO,
                List.of("Reliability")
        );

        when(rawSignalRepository.findById(orphanSignal.getId())).thenReturn(Mono.just(orphanSignal));
        when(sourceRepository.findById(missingSourceId)).thenReturn(Mono.empty());
        when(rawSignalMetricLinkRepository.findBySignalId(orphanSignal.getId())).thenReturn(Flux.empty());
        when(qualityEventRepository.findEvents(eq(missingSourceId), eq(false), eq(100))).thenReturn(Flux.empty());
        when(metricGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(any(), any(), isNull(), anyInt())).thenReturn(Flux.empty());
        when(auditService.getAuditEvents(eq("raw_signal"), eq(orphanSignal.getId()), eq(50))).thenReturn(Flux.empty());

        StepVerifier.create(service.getSignalDetail(orphanSignal.getId()))
                .assertNext(response -> {
                    assertEquals("orphan_signal", response.signal().code());
                    assertNull(response.signal().source());
                    assertNull(response.source());
                })
                .verifyComplete();
    }

    @Test
    void shouldComputeQualityMatrixFromThresholdRules() {
        AgentOpsSignalSource telemetry = source("llm_telemetry", "Run Telemetry");
        AgentOpsRawSignal healthy = signal(
                "healthy_count",
                "Healthy Count",
                "tokens",
                telemetry.getId(),
                true,
                "good",
                BigDecimal.valueOf(0.0001),
                List.of("GenAI")
        );
        AgentOpsRawSignal stale = signal(
                "stale_count",
                "Stale Count",
                "tokens",
                telemetry.getId(),
                true,
                "good",
                BigDecimal.ZERO,
                List.of("GenAI")
        );
        stale.setFreshnessSeconds(600L);
        AgentOpsRawSignal volumeAnomaly = signal(
                "volume_drop_count",
                "Volume Drop Count",
                "tokens",
                telemetry.getId(),
                true,
                "good",
                BigDecimal.ZERO,
                List.of("GenAI")
        );
        volumeAnomaly.setVolumeDeltaPercent(BigDecimal.valueOf(-25));
        AgentOpsRawSignal criticalMissing = signal(
                "critical_missing_count",
                "Critical Missing Count",
                "tokens",
                telemetry.getId(),
                true,
                "good",
                BigDecimal.valueOf(0.006),
                List.of("GenAI")
        );

        when(rawSignalRepository.findAllByOrderByCodeAsc())
                .thenReturn(Flux.just(healthy, stale, volumeAnomaly, criticalMissing));
        when(sourceRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(telemetry));
        when(rawSignalMetricLinkRepository.findBySignalIds(any())).thenReturn(Flux.empty());
        when(qualityEventRepository.findEvents(isNull(), eq(true), eq(10_000))).thenReturn(Flux.empty());

        StepVerifier.create(service.searchSignals(
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        0,
                        50,
                        "code"
                ))
                .assertNext(response -> {
                    assertEquals(4, response.items().size());
                    assertEquals(2, response.counts().warning());
                    assertEquals(1, response.counts().critical());
                    assertEquals("good", summary(response, "healthy_count").quality().status());
                    assertEquals("good_with_warnings", summary(response, "stale_count").quality().status());
                    assertTrue(summary(response, "stale_count").quality().hasWarnings());
                    assertEquals("good_with_warnings", summary(response, "volume_drop_count").quality().status());
                    assertEquals("critical", summary(response, "critical_missing_count").quality().status());
                })
                .verifyComplete();
    }

    @Test
    void shouldMapRelatedRunsFromReadModelWithLimit() {
        AgentOpsRawSignal promptTokens = signal(
                "prompt_tokens",
                "Prompt Tokens",
                "tokens",
                UUID.randomUUID(),
                true,
                "good",
                BigDecimal.ZERO,
                List.of("GenAI")
        );
        AgentRunReadModel firstRun = AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName("agent_sales_v2")
                .status("completed")
                .verdict("PASS")
                .inputTokens(1_245)
                .startedAt(OffsetDateTime.parse("2026-04-26T10:21:33Z"))
                .build();
        AgentRunReadModel secondRun = AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName("agent_sales_v2")
                .status("failed")
                .verdict("FAIL")
                .inputTokens(987)
                .startedAt(OffsetDateTime.parse("2026-04-26T10:20:11Z"))
                .build();
        AgentRunReadModel thirdRun = AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName("agent_sales_v2")
                .status("running")
                .verdict("WARN")
                .inputTokens(2_134)
                .startedAt(OffsetDateTime.parse("2026-04-26T10:19:02Z"))
                .build();

        when(rawSignalRepository.findById(promptTokens.getId())).thenReturn(Mono.just(promptTokens));
        when(runReadModelRepository.findRuns(any(), any(), isNull(), anyInt()))
                .thenReturn(Flux.just(firstRun, secondRun, thirdRun));

        StepVerifier.create(service.getRelatedRuns(promptTokens.getId(), 2))
                .assertNext(run -> {
                    assertEquals(firstRun.id(), run.runId());
                    assertEquals("agent_sales_v2", run.agentName());
                    assertEquals("success", run.status());
                    assertEquals(0, BigDecimal.valueOf(1_245).compareTo(run.value()));
                })
                .assertNext(run -> {
                    assertEquals(secondRun.id(), run.runId());
                    assertEquals("failed", run.status());
                    assertEquals(0, BigDecimal.valueOf(987).compareTo(run.value()));
                })
                .verifyComplete();
    }

    @Test
    void shouldNotUseStoredSampleValuesWhenRealRunsAreMissing() {
        AgentOpsRawSignal promptTokens = signal(
                "prompt_tokens",
                "Prompt Tokens",
                "tokens",
                UUID.randomUUID(),
                true,
                "good",
                BigDecimal.ZERO,
                List.of("GenAI")
        );

        when(rawSignalRepository.findById(promptTokens.getId())).thenReturn(Mono.just(promptTokens));
        when(runReadModelRepository.findRuns(any(), any(), isNull(), anyInt())).thenReturn(Flux.empty());

        StepVerifier.create(service.getRelatedRuns(promptTokens.getId(), 10))
                .verifyComplete();
    }

    @Test
    void shouldSkipRunsWithoutSignalValueInsteadOfFailing() {
        AgentOpsRawSignal promptTokens = signal(
                "prompt_tokens",
                "Prompt Tokens",
                "tokens",
                UUID.randomUUID(),
                true,
                "good",
                BigDecimal.ZERO,
                List.of("GenAI")
        );
        AgentRunReadModel runWithoutSignalValue = AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName("agent_without_tokens")
                .status("completed")
                .startedAt(OffsetDateTime.parse("2026-04-26T10:22:00Z"))
                .build();
        AgentRunReadModel runWithSignalValue = AgentRunReadModel.builder()
                .id(UUID.randomUUID())
                .agentName("agent_with_tokens")
                .status("completed")
                .inputTokens(512)
                .startedAt(OffsetDateTime.parse("2026-04-26T10:21:00Z"))
                .build();

        when(rawSignalRepository.findById(promptTokens.getId())).thenReturn(Mono.just(promptTokens));
        when(runReadModelRepository.findRuns(any(), any(), isNull(), anyInt()))
                .thenReturn(Flux.just(runWithoutSignalValue, runWithSignalValue));

        StepVerifier.create(service.getRelatedRuns(promptTokens.getId(), 10))
                .assertNext(run -> {
                    assertEquals(runWithSignalValue.id(), run.runId());
                    assertEquals(0, BigDecimal.valueOf(512).compareTo(run.value()));
                })
                .verifyComplete();
    }

    @Test
    void shouldReturnSignalHistoryFromAuditEvents() {
        AgentOpsRawSignal promptTokens = signal(
                "prompt_tokens",
                "Prompt Tokens",
                "tokens",
                UUID.randomUUID(),
                true,
                "good",
                BigDecimal.ZERO,
                List.of("GenAI")
        );
        AgentOpsAuditEventResponse auditEvent = AgentOpsAuditEventResponse.builder()
                .id(UUID.randomUUID())
                .entityType("raw_signal")
                .entityId(promptTokens.getId())
                .action("status_update")
                .actor("qa")
                .details(Map.of("status", "archived"))
                .createdAt(OffsetDateTime.parse("2026-04-26T11:00:00Z"))
                .build();

        when(rawSignalRepository.findById(promptTokens.getId())).thenReturn(Mono.just(promptTokens));
        when(auditService.getAuditEvents("raw_signal", promptTokens.getId(), 5)).thenReturn(Flux.just(auditEvent));

        StepVerifier.create(service.getSignalHistory(promptTokens.getId(), 5))
                .assertNext(event -> {
                    assertEquals("status_update", event.action());
                    assertEquals("qa", event.actor());
                    assertEquals("archived", event.details().get("status"));
                })
                .verifyComplete();
    }

    @Test
    void shouldCreateDerivedSignalAndRecordAudit() {
        AgentOpsSignalSource telemetry = source("llm_telemetry", "Run Telemetry");
        AtomicReference<AgentOpsRawSignal> savedSignal = new AtomicReference<>();
        SignalUpsertRequest request = signalRequest(
                telemetry.getId(),
                "derived_latency",
                "Derived Latency",
                "derived",
                "latency_ms / 1000"
        );

        when(rawSignalRepository.findByCode("derived_latency")).thenReturn(Mono.empty());
        when(rawSignalRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsRawSignal signal = invocation.getArgument(0);
            savedSignal.set(signal);
            return Mono.just(signal);
        });
        when(rawSignalRepository.findById(any(UUID.class))).thenAnswer(invocation -> Mono.just(savedSignal.get()));
        stubEmptyDetailDependencies(telemetry);
        when(auditService.record(isNull(), eq("raw_signal"), any(UUID.class), eq("create"), eq(ACTOR_ID), anyMap()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.createSignal(request))
                .assertNext(response -> {
                    assertEquals("derived_latency", response.signal().code());
                    assertEquals("derived", response.signal().signalType());
                    assertEquals("latency_ms / 1000", response.signal().formula());
                })
                .verifyComplete();

        verify(auditService).record(isNull(), eq("raw_signal"), eq(savedSignal.get().getId()), eq("create"), eq(ACTOR_ID), anyMap());
    }

    @Test
    void shouldRejectDerivedSignalWithoutFormula() {
        SignalUpsertRequest request = signalRequest(
                UUID.randomUUID(),
                "derived_latency",
                "Derived Latency",
                "derived",
                " "
        );

        assertThrows(IllegalArgumentException.class, () -> service.createSignal(request));
    }

    @Test
    void shouldUpdateSignalMetadataAndRecordAudit() {
        AgentOpsSignalSource telemetry = source("llm_telemetry", "Run Telemetry");
        AgentOpsRawSignal signal = signal(
                "latency_sec",
                "Latency Seconds",
                "performance",
                telemetry.getId(),
                true,
                "good",
                BigDecimal.ZERO,
                List.of("Perf")
        );
        signal.setSignalType("derived");
        signal.setFormula("latency_ms / 1000");
        signal.setSampleValues(jsonService.toJson(List.of(Map.of("runId", "real_run_42", "value", 1.2))));
        signal.setQualityStatus("attention");
        signal.setMissingRate(BigDecimal.valueOf(0.1234));
        signal.setFreshnessSeconds(777L);
        signal.setVolume7d(42L);
        signal.setVolume24h(6L);
        signal.setVolume7dAvg(7L);
        signal.setVolumeDeltaPercent(BigDecimal.valueOf(-14));
        signal.setDuplicateRate(BigDecimal.valueOf(0.02));
        AtomicReference<AgentOpsRawSignal> savedSignal = new AtomicReference<>(signal);
        SignalUpsertRequest request = signalRequest(
                telemetry.getId(),
                "latency_sec",
                "Latency Seconds P95",
                "derived",
                "P95(latency_ms) / 1000"
        );

        when(rawSignalRepository.findByCode("latency_sec")).thenReturn(Mono.just(signal));
        when(rawSignalRepository.findById(signal.getId())).thenAnswer(invocation -> Mono.just(savedSignal.get()));
        when(rawSignalRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsRawSignal updated = invocation.getArgument(0);
            savedSignal.set(updated);
            return Mono.just(updated);
        });
        stubEmptyDetailDependencies(telemetry);
        when(auditService.record(isNull(), eq("raw_signal"), eq(signal.getId()), eq("update"), eq(ACTOR_ID), anyMap()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.updateSignal(signal.getId(), request))
                .assertNext(response -> {
                    assertEquals("Latency Seconds P95", response.signal().displayName());
                    assertEquals("derived", response.signal().signalType());
                    assertEquals("P95(latency_ms) / 1000", response.signal().formula());
                    assertEquals("attention", savedSignal.get().getQualityStatus());
                    assertEquals(0, BigDecimal.valueOf(0.1234).compareTo(savedSignal.get().getMissingRate()));
                    assertEquals(777L, savedSignal.get().getFreshnessSeconds());
                    assertEquals(42L, savedSignal.get().getVolume7d());
                    assertEquals(6L, savedSignal.get().getVolume24h());
                    assertEquals(7L, savedSignal.get().getVolume7dAvg());
                    assertEquals(0, BigDecimal.valueOf(-14).compareTo(savedSignal.get().getVolumeDeltaPercent()));
                    assertEquals(0, BigDecimal.valueOf(0.02).compareTo(savedSignal.get().getDuplicateRate()));
                    assertTrue(savedSignal.get().getSampleValues().asString().contains("real_run_42"));
                })
                .verifyComplete();

        verify(auditService).record(isNull(), eq("raw_signal"), eq(signal.getId()), eq("update"), eq(ACTOR_ID), anyMap());
    }

    @Test
    void shouldUpdateSignalStatusAndRecordAudit() {
        AgentOpsSignalSource telemetry = source("llm_telemetry", "Run Telemetry");
        AgentOpsRawSignal signal = signal(
                "prompt_tokens",
                "Prompt Tokens",
                "tokens",
                telemetry.getId(),
                true,
                "good",
                BigDecimal.ZERO,
                List.of("GenAI")
        );
        AtomicReference<AgentOpsRawSignal> savedSignal = new AtomicReference<>(signal);

        when(rawSignalRepository.findById(signal.getId())).thenAnswer(invocation -> Mono.just(savedSignal.get()));
        when(rawSignalRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsRawSignal updated = invocation.getArgument(0);
            savedSignal.set(updated);
            return Mono.just(updated);
        });
        stubEmptyDetailDependencies(telemetry);
        when(auditService.record(isNull(), eq("raw_signal"), eq(signal.getId()), eq("status_update"), eq(ACTOR_ID), anyMap()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.updateSignalStatus(signal.getId(), new SignalStatusUpdateRequest("archived", "qa")))
                .assertNext(response -> {
                    assertEquals("archived", response.signal().status());
                    assertEquals(ACTOR_ID, response.signal().changedBy());
                })
                .verifyComplete();

        verify(auditService).record(isNull(), eq("raw_signal"), eq(signal.getId()), eq("status_update"), eq(ACTOR_ID), anyMap());
    }

    @Test
    void shouldReplaceSignalMetricLinks() {
        AgentOpsSignalSource tools = source("tool_execution_traces", "Tool Calls");
        AgentOpsRawSignal signal = signal(
                "timeout_count",
                "Timeout Count",
                "tooling",
                tools.getId(),
                true,
                "good",
                BigDecimal.ZERO,
                List.of("Reliability")
        );
        AgentOpsMetricDefinition timeoutRate = metric("timeout_rate", "Timeout Rate", UUID.randomUUID());
        AtomicReference<AgentOpsRawSignalMetricLink> savedLink = new AtomicReference<>();

        when(rawSignalRepository.findById(signal.getId())).thenReturn(Mono.just(signal));
        when(metricDefinitionRepository.findByCode("timeout_rate")).thenReturn(Mono.just(timeoutRate));
        when(rawSignalMetricLinkRepository.deleteBySignalId(signal.getId())).thenReturn(Mono.empty());
        when(rawSignalMetricLinkRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsRawSignalMetricLink link = invocation.getArgument(0);
            savedLink.set(link);
            return Mono.just(link);
        });
        stubEmptyDetailDependencies(tools);
        when(auditService.record(isNull(), eq("raw_signal"), eq(signal.getId()), eq("metric_links_update"), eq(ACTOR_ID), anyMap()))
                .thenReturn(Mono.empty());

        SignalMetricLinksUpdateRequest request = new SignalMetricLinksUpdateRequest(
                List.of(new SignalMetricLinksUpdateRequest.SignalMetricLinkRequest(
                        null,
                        "timeout_rate",
                        "Supporting",
                        BigDecimal.valueOf(0.88)
                )),
                "qa"
        );

        StepVerifier.create(service.updateSignalMetricLinks(signal.getId(), request))
                .assertNext(response -> assertEquals("timeout_count", response.signal().code()))
                .verifyComplete();

        assertEquals(timeoutRate.getId(), savedLink.get().getMetricId());
        assertEquals("supporting", savedLink.get().getRole());
        assertEquals(BigDecimal.valueOf(0.88), savedLink.get().getConfidence());
        verify(rawSignalMetricLinkRepository).deleteBySignalId(signal.getId());
        verify(auditService).record(isNull(), eq("raw_signal"), eq(signal.getId()), eq("metric_links_update"), eq(ACTOR_ID), anyMap());
    }

    private RawSignalRegistryResponse.RawSignalSummaryDto summary(RawSignalRegistryResponse response, String code) {
        return response.items()
                .stream()
                .filter(item -> code.equals(item.code()))
                .findFirst()
                .orElseThrow();
    }

    private void stubEmptyDetailDependencies(AgentOpsSignalSource source) {
        when(sourceRepository.findById(source.getId())).thenReturn(Mono.just(source));
        when(rawSignalMetricLinkRepository.findBySignalId(any(UUID.class))).thenReturn(Flux.empty());
        when(qualityEventRepository.findEvents(eq(source.getId()), eq(false), eq(100))).thenReturn(Flux.empty());
        when(metricGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(any(), any(), isNull(), anyInt())).thenReturn(Flux.empty());
        when(auditService.getAuditEvents(eq("raw_signal"), any(UUID.class), eq(50))).thenReturn(Flux.empty());
    }

    private SignalUpsertRequest signalRequest(
            UUID sourceId,
            String code,
            String displayName,
            String signalType,
            String formula
    ) {
        return new SignalUpsertRequest(
                code,
                displayName,
                "performance",
                signalType,
                "active",
                sourceId,
                "decimal",
                "sec",
                "per_run",
                true,
                displayName + " description",
                "qa-team",
                List.of("Perf"),
                List.of(),
                "derived".equals(signalType) ? List.of("latency_ms") : List.of(),
                formula,
                Map.<String, Object>of("operator", "divide", "input", "latency_ms", "by", 1000),
                Map.<String, Object>of(
                        "missingRateWarning", BigDecimal.valueOf(0.001),
                        "missingRateCritical", BigDecimal.valueOf(0.01),
                        "freshnessWarningSeconds", 300,
                        "freshnessCriticalSeconds", 900,
                        "volumeDeltaWarningPercent", 20
                ),
                "qa"
        );
    }

    private AgentOpsSignalSource source(String code, String name) {
        return AgentOpsSignalSource.builder()
                .id(UUID.randomUUID())
                .code(code)
                .name(name)
                .sourceType("telemetry")
                .owner("platform")
                .schemaVersion("v1.0.0")
                .active(true)
                .build();
    }

    private AgentOpsRawSignal signal(
            String code,
            String name,
            String category,
            UUID sourceId,
            boolean required,
            String qualityStatus,
            BigDecimal missingRate,
            List<String> domains
    ) {
        return AgentOpsRawSignal.builder()
                .id(UUID.randomUUID())
                .code(code)
                .displayName(name)
                .category(category)
                .sourceId(sourceId)
                .dataType("integer")
                .unit("count")
                .frequency("per_run")
                .required(required)
                .description(name + " description")
                .owner("data-eng")
                .domains(jsonService.toJson(domains))
                .derivedSignalCodes(jsonService.toJson(List.of(code + "_rate", code + "_bucket")))
                .sampleValues(jsonService.toJson(List.of(Map.of("runId", "run_01", "value", 1))))
                .qualityStatus(qualityStatus)
                .missingRate(missingRate)
                .freshnessSeconds(120L)
                .volume7d(1_000L)
                .duplicateRate(BigDecimal.valueOf(0.0001))
                .lastSeenAt(OffsetDateTime.parse("2026-04-26T10:00:00Z"))
                .build();
    }

    private AgentOpsRawSignalMetricLink link(UUID signalId, UUID metricId) {
        return AgentOpsRawSignalMetricLink.builder()
                .id(UUID.randomUUID())
                .signalId(signalId)
                .metricId(metricId)
                .role("primary")
                .confidence(BigDecimal.valueOf(0.95))
                .build();
    }

    private AgentOpsMetricGroup group(String code, String name) {
        return AgentOpsMetricGroup.builder()
                .id(UUID.randomUUID())
                .code(code)
                .name(name)
                .displayNameRu(name)
                .sortOrder(1)
                .active(true)
                .build();
    }

    private AgentOpsMetricDefinition metric(String code, String name, UUID groupId) {
        return AgentOpsMetricDefinition.builder()
                .id(UUID.randomUUID())
                .code(code)
                .name(name)
                .groupId(groupId)
                .unit("ratio")
                .direction("lower_is_better")
                .status("active")
                .active(true)
                .domains(jsonService.toJson(List.of("Reliability")))
                .build();
    }
}
