package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.MetricNoteRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricNoteStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.MetricNoteResponse;
import com.svedentsov.qa.agentops.domain.metricnote.entity.AgentOpsMetricNote;
import com.svedentsov.qa.agentops.domain.metricnote.repository.AgentOpsMetricNoteRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsMetricNoteService {

    private final AgentOpsMetricNoteRepository noteRepository;
    private final AgentOpsAuditService auditService;
    private final AgentOpsActorResolver actorResolver;

    public Flux<MetricNoteResponse> listNotes(UUID projectId, String metricCode, UUID runId, String status, int limit) {
        return noteRepository.findNotes(
                        projectId,
                        normalizedMetricCode(metricCode),
                        runId,
                        normalizedStatusOrNull(status),
                        Math.max(limit, 1)
                )
                .map(this::mapNote);
    }

    public Mono<MetricNoteResponse> createNote(MetricNoteRequest request) {
        if (request.metricCode() == null || request.metricCode().isBlank()) {
            return Mono.error(new IllegalArgumentException("metricCode is required"));
        }
        if (request.body() == null || request.body().isBlank()) {
            return Mono.error(new IllegalArgumentException("body is required"));
        }
        return actorResolver.resolve(request.createdBy())
                .flatMap(actor -> {
                    AgentOpsMetricNote note = AgentOpsMetricNote.builder()
                            .projectId(request.projectId())
                            .metricCode(normalizedMetricCode(request.metricCode()))
                            .runId(request.runId())
                            .scorecardId(request.scorecardId())
                            .noteType(defaultValue(request.noteType(), "operator_note"))
                            .body(request.body().trim())
                            .status(defaultValue(request.status(), "open"))
                            .createdBy(actor)
                            .updatedBy(actor)
                            .build();
                    return noteRepository.save(note)
                            .flatMap(saved -> auditService.record(
                                            saved.getProjectId(),
                                            "metric_note",
                                            saved.getId(),
                                            "create",
                                            actor,
                                            Map.of("metricCode", saved.getMetricCode(), "status", saved.getStatus())
                                    )
                                    .thenReturn(saved));
                })
                .map(this::mapNote);
    }

    public Mono<MetricNoteResponse> updateStatus(UUID noteId, MetricNoteStatusUpdateRequest request) {
        if (request.status() == null || request.status().isBlank()) {
            return Mono.error(new IllegalArgumentException("status is required"));
        }
        String status = normalizedStatus(request.status());
        return actorResolver.resolve(request.updatedBy())
                .flatMap(actor -> noteRepository.findById(noteId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric note not found: " + noteId)))
                .flatMap(note -> {
                    note.setStatus(status);
                    note.setUpdatedBy(actor);
                    return noteRepository.save(note)
                            .flatMap(saved -> auditService.record(
                                            saved.getProjectId(),
                                            "metric_note",
                                            saved.getId(),
                                            "status_change",
                                            actor,
                                            Map.of("metricCode", saved.getMetricCode(), "status", status)
                                    )
                                    .thenReturn(saved));
                }))
                .map(this::mapNote);
    }

    private MetricNoteResponse mapNote(AgentOpsMetricNote note) {
        return MetricNoteResponse.builder()
                .id(note.getId())
                .projectId(note.getProjectId())
                .metricCode(note.getMetricCode())
                .runId(note.getRunId())
                .scorecardId(note.getScorecardId())
                .noteType(note.getNoteType())
                .body(note.getBody())
                .status(note.getStatus())
                .createdBy(note.getCreatedBy())
                .updatedBy(note.getUpdatedBy())
                .createdAt(note.getCreatedAt())
                .updatedAt(note.getUpdatedAt())
                .build();
    }

    private String normalizedMetricCode(String value) {
        return value == null || value.isBlank() ? null : value.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private String normalizedStatusOrNull(String value) {
        return value == null || value.isBlank() ? null : normalizedStatus(value);
    }

    private String normalizedStatus(String value) {
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "open", "resolved", "archived" -> normalized;
            default -> throw new IllegalArgumentException("Unsupported metric note status: " + value);
        };
    }

    private String defaultValue(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

}
