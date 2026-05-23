package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunTraceEvent;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunTraceEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RunInspectorRuntimePersistenceServiceTest {

    @Mock
    private AgentOpsRunSignalValueRepository signalValueRepository;

    @Mock
    private AgentOpsRunTraceEventRepository traceEventRepository;

    private AgentOpsJsonService jsonService;
    private RunInspectorRuntimePersistenceService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new RunInspectorRuntimePersistenceService(signalValueRepository, traceEventRepository, jsonService);
    }

    @Test
    void shouldPersistSignalValueCommand() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        OffsetDateTime observedAt = OffsetDateTime.parse("2026-04-28T10:15:30Z");
        when(signalValueRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        AgentOpsRunSignalValue saved = service.recordSignalValue(RunInspectorRuntimePersistenceService.SignalValueCommand.builder()
                .runId(runId)
                .scorecardId(scorecardId)
                .signalCode(" response_time ")
                .value(1450)
                .numericValue(BigDecimal.valueOf(1450))
                .unit("ms")
                .source("agent.observer")
                .qualityStatus("high")
                .usedMetricCodes(List.of("responsiveness", "speed", "responsiveness", " "))
                .provenance(Map.of("collector", "observer"))
                .observedAt(observedAt)
                .build()).block();

        ArgumentCaptor<AgentOpsRunSignalValue> captor = ArgumentCaptor.forClass(AgentOpsRunSignalValue.class);
        verify(signalValueRepository).save(captor.capture());
        AgentOpsRunSignalValue entity = captor.getValue();

        assertNotNull(saved);
        assertNotNull(entity.getId());
        assertEquals(runId, entity.getRunId());
        assertEquals(scorecardId, entity.getScorecardId());
        assertEquals("response_time", entity.getSignalCode());
        assertEquals("raw", entity.getSignalType());
        assertEquals(BigDecimal.valueOf(1450), entity.getNumericValue());
        assertEquals("ms", entity.getUnit());
        assertEquals("agent.observer", entity.getSource());
        assertEquals("high", entity.getQualityStatus());
        assertEquals(observedAt, entity.getObservedAt());
        assertEquals(Map.of("value", 1450), jsonService.toMap(entity.getValue()));
        assertEquals(List.of("responsiveness", "speed"), jsonService.toStringList(entity.getUsedMetricCodes()));
        assertEquals(Map.of("collector", "observer"), jsonService.toMap(entity.getProvenance()));
        assertNotNull(entity.getCreatedAt());
    }

    @Test
    void shouldPersistTraceEventCommand() {
        UUID runId = UUID.randomUUID();
        UUID parentEventId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-04-28T10:00:00Z");
        OffsetDateTime completedAt = OffsetDateTime.parse("2026-04-28T10:00:01Z");
        when(traceEventRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        AgentOpsRunTraceEvent saved = service.recordTraceEvent(RunInspectorRuntimePersistenceService.TraceEventCommand.builder()
                .runId(runId)
                .parentEventId(parentEventId)
                .traceId("trace-1")
                .spanKind("tool")
                .agentName("support-agent")
                .provider("openai")
                .modelName("gpt-4.1")
                .promptVersionId("support-v3")
                .inputTokens(120)
                .outputTokens(45)
                .costUsd(BigDecimal.valueOf(0.0123))
                .stateDelta(Map.of("step", "tool-call"))
                .eventType(" tool_call ")
                .name("Search knowledge base")
                .status("success")
                .startedAt(startedAt)
                .completedAt(completedAt)
                .offsetMs(500L)
                .durationMs(1000L)
                .payload(Map.of("toolName", "search_knowledge_base", "resultCount", 5))
                .build()).block();

        ArgumentCaptor<AgentOpsRunTraceEvent> captor = ArgumentCaptor.forClass(AgentOpsRunTraceEvent.class);
        verify(traceEventRepository).save(captor.capture());
        AgentOpsRunTraceEvent entity = captor.getValue();

        assertNotNull(saved);
        assertNotNull(entity.getId());
        assertEquals(runId, entity.getRunId());
        assertEquals(parentEventId, entity.getParentEventId());
        assertEquals("trace-1", entity.getTraceId());
        assertNotNull(entity.getSpanId());
        assertEquals(parentEventId.toString(), entity.getParentSpanId());
        assertEquals("TOOL", entity.getSpanKind());
        assertEquals("tool_call", entity.getEventType());
        assertEquals("Search knowledge base", entity.getName());
        assertEquals("success", entity.getStatus());
        assertEquals(startedAt, entity.getStartedAt());
        assertEquals(completedAt, entity.getCompletedAt());
        assertEquals(500L, entity.getOffsetMs());
        assertEquals(1000L, entity.getDurationMs());
        assertEquals("support-agent", entity.getAgentName());
        assertEquals("openai", entity.getProvider());
        assertEquals("gpt-4.1", entity.getModelName());
        assertEquals("support-v3", entity.getPromptVersionId());
        assertEquals("search_knowledge_base", entity.getToolName());
        assertEquals(120, entity.getInputTokens());
        assertEquals(45, entity.getOutputTokens());
        assertEquals(BigDecimal.valueOf(0.0123), entity.getCostUsd());
        assertEquals(Map.of("step", "tool-call"), jsonService.toMap(entity.getStateDelta()));
        assertEquals(Map.of("toolName", "search_knowledge_base", "resultCount", 5), jsonService.toMap(entity.getPayload()));
        assertNotNull(entity.getCreatedAt());
    }

    @Test
    void shouldPersistRuntimeBatch() {
        UUID runId = UUID.randomUUID();
        when(signalValueRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(traceEventRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.recordRuntime(
                        List.of(RunInspectorRuntimePersistenceService.SignalValueCommand.builder()
                                .runId(runId)
                                .signalCode("confidence_score")
                                .signalType("raw")
                                .value(Map.of("value", 0.82, "scale", "0-1"))
                                .numericValue(BigDecimal.valueOf(0.82))
                                .build()),
                        List.of(RunInspectorRuntimePersistenceService.TraceEventCommand.builder()
                                .runId(runId)
                                .eventType("self_eval")
                                .status("success")
                                .payload(Map.of("confidence", 0.82))
                                .build())
                ))
                .verifyComplete();

        verify(signalValueRepository).save(any());
        verify(traceEventRepository).save(any());
    }

    @Test
    void shouldRejectSignalValueWithoutRunId() {
        StepVerifier.create(service.recordSignalValue(RunInspectorRuntimePersistenceService.SignalValueCommand.builder()
                        .signalCode("response_time")
                        .value(1450)
                        .build()))
                .expectErrorSatisfies(error -> assertInstanceOf(IllegalArgumentException.class, error))
                .verify();

        verifyNoInteractions(signalValueRepository, traceEventRepository);
    }

    @Test
    void shouldRejectTraceEventWithoutStatus() {
        StepVerifier.create(service.recordTraceEvent(RunInspectorRuntimePersistenceService.TraceEventCommand.builder()
                        .runId(UUID.randomUUID())
                        .eventType("tool_call")
                        .build()))
                .expectErrorSatisfies(error -> assertInstanceOf(IllegalArgumentException.class, error))
                .verify();

        verifyNoInteractions(signalValueRepository, traceEventRepository);
    }
}
