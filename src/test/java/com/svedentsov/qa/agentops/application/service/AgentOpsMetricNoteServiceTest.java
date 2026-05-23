package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.MetricNoteRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricNoteStatusUpdateRequest;
import com.svedentsov.qa.agentops.domain.metricnote.entity.AgentOpsMetricNote;
import com.svedentsov.qa.agentops.domain.metricnote.repository.AgentOpsMetricNoteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsMetricNoteServiceTest {

    @Mock
    private AgentOpsMetricNoteRepository noteRepository;

    @Mock
    private AgentOpsAuditService auditService;
    @Mock
    private AgentOpsActorResolver actorResolver;

    private AgentOpsMetricNoteService service;

    @BeforeEach
    void setUp() {
        service = new AgentOpsMetricNoteService(noteRepository, auditService, actorResolver);
    }

    @Test
    void shouldCreateMetricNoteWithNormalizedMetricCode() {
        UUID noteId = UUID.randomUUID();
        when(noteRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsMetricNote note = invocation.getArgument(0);
            note.setId(noteId);
            note.setCreatedAt(OffsetDateTime.parse("2026-05-23T10:00:00Z"));
            note.setUpdatedAt(OffsetDateTime.parse("2026-05-23T10:00:00Z"));
            return Mono.just(note);
        });
        when(auditService.record(any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());
        when(actorResolver.resolve("qa-lead")).thenReturn(Mono.just("qa-lead"));

        StepVerifier.create(service.createNote(MetricNoteRequest.builder()
                        .metricCode("P95-Latency-Sec")
                        .body("Проверить всплеск после релиза")
                        .createdBy("qa-lead")
                        .build()))
                .assertNext(response -> {
                    assertEquals(noteId, response.id());
                    assertEquals("p95_latency_sec", response.metricCode());
                    assertEquals("open", response.status());
                    assertEquals("operator_note", response.noteType());
                })
                .verifyComplete();

        ArgumentCaptor<AgentOpsMetricNote> captor = ArgumentCaptor.forClass(AgentOpsMetricNote.class);
        verify(noteRepository).save(captor.capture());
        assertEquals("p95_latency_sec", captor.getValue().getMetricCode());
    }

    @Test
    void shouldUpdateMetricNoteStatus() {
        UUID noteId = UUID.randomUUID();
        AgentOpsMetricNote note = AgentOpsMetricNote.builder()
                .id(noteId)
                .metricCode("p95_latency_sec")
                .body("Проверить всплеск после релиза")
                .status("open")
                .build();
        when(noteRepository.findById(noteId)).thenReturn(Mono.just(note));
        when(noteRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditService.record(any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());
        when(actorResolver.resolve("qa-lead")).thenReturn(Mono.just("qa-lead"));

        StepVerifier.create(service.updateStatus(noteId, MetricNoteStatusUpdateRequest.builder()
                        .status("resolved")
                        .updatedBy("qa-lead")
                        .build()))
                .assertNext(response -> {
                    assertEquals("resolved", response.status());
                    assertEquals("qa-lead", response.updatedBy());
                })
                .verifyComplete();
    }
}
