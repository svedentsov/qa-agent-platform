package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.domain.Artifact;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactCitation;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidationResult;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunInspectorDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunStageTraceDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunTraceSummaryDto;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactCitationRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunEventRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidationResultRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ArtifactRunInspectorService {

    private static final String GOLDEN_EVALUATION_STAGE = "GOLDEN_EVALUATION";

    private final ArtifactRunRepository runRepository;
    private final ArtifactRepository artifactRepository;
    private final ArtifactValidationResultRepository validationResultRepository;
    private final ArtifactCitationRepository citationRepository;
    private final ArtifactRunEventRepository eventRepository;
    private final ArtifactJsonMapper jsonMapper;
    private final ArtifactDtoMapper dtoMapper;

    public Mono<ArtifactRunInspectorDto> inspect(UUID runId) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId is required."));
        }
        return runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Artifact run not found: " + runId)))
                .flatMap(run -> artifactRepository.findFirstByRunIdOrderByCreatedAtDesc(runId)
                        .map(Optional::of)
                        .defaultIfEmpty(Optional.empty())
                        .flatMap(artifact -> loadInspector(run, artifact)));
    }

    private Mono<ArtifactRunInspectorDto> loadInspector(ArtifactRun run, Optional<Artifact> artifact) {
        Mono<List<ArtifactValidationResult>> validationResults = validationResultRepository
                .findByRunIdOrderByCreatedAtAsc(run.getId())
                .collectList();
        Mono<List<ArtifactRunEvent>> events = eventRepository
                .findByRunIdOrderByCreatedAtAsc(run.getId())
                .collectList();
        Mono<List<ArtifactCitation>> citations = artifact
                .map(value -> citationRepository.findByArtifactIdOrderByArtifactFieldPathAsc(value.getId()).collectList())
                .orElseGet(() -> Mono.just(List.of()));

        return Mono.zip(validationResults, citations, events)
                .map(tuple -> new ArtifactRunInspectorDto(
                        dtoMapper.toDto(run),
                        artifact.map(dtoMapper::toDto).orElse(null),
                        tuple.getT1().stream().map(dtoMapper::toDto).toList(),
                        tuple.getT2().stream().map(dtoMapper::toDto).toList(),
                        tuple.getT3().stream().map(dtoMapper::toDto).toList(),
                        traceSummary(run, tuple.getT3()),
                        stageTimeline(tuple.getT3())
                ));
    }

    private ArtifactRunTraceSummaryDto traceSummary(ArtifactRun run, List<ArtifactRunEvent> events) {
        Map<String, Object> contractSnapshot = jsonMapper.toMap(run.getContractSnapshotJson());
        Map<String, Object> jsonSchema = ArtifactSchemaCoverage.mapValue(contractSnapshot.get("jsonSchema"));
        int contractFieldCount = ArtifactSchemaCoverage.propertyCount(jsonSchema);
        List<Map<String, Object>> skills = jsonMaps(run.getSkillSnapshotJson());
        List<Map<String, Object>> validators = jsonMaps(run.getValidatorSnapshotJson());
        int skillOutputContractCount = (int) skills.stream()
                .filter(skill -> ArtifactSchemaCoverage.hasOutputContractPayloadSchema(
                        parseJsonObject(ArtifactSchemaCoverage.valueAsString(skill.get("outputContract"), ""))))
                .count();
        int blockingValidatorCount = (int) validators.stream()
                .filter(validator -> Boolean.TRUE.equals(validator.get("blocking")))
                .count();
        ArtifactRunEvent goldenEvent = lastEvent(events, GOLDEN_EVALUATION_STAGE);
        Map<String, Object> goldenPayload = goldenEvent == null ? Map.of() : jsonMapper.toMap(goldenEvent.getPayloadJson());
        ArtifactRunEvent lastEvent = events == null || events.isEmpty() ? null : events.get(events.size() - 1);
        return new ArtifactRunTraceSummaryDto(
                contractFieldCount > 0 ? "json_schema" : "json_object_risk",
                contractFieldCount,
                skills.size(),
                skillOutputContractCount,
                validators.size(),
                blockingValidatorCount,
                events == null ? 0 : events.size(),
                lastEvent == null ? null : lastEvent.getStage(),
                ArtifactSchemaCoverage.valueAsString(goldenPayload.get("verdict"), null),
                doubleValue(goldenPayload.get("score")),
                totalDurationMs(run, events)
        );
    }

    private List<ArtifactRunStageTraceDto> stageTimeline(List<ArtifactRunEvent> events) {
        if (events == null || events.isEmpty()) {
            return List.of();
        }
        return events.stream()
                .map(event -> {
                    int index = events.indexOf(event);
                    ArtifactRunEvent previous = index > 0 ? events.get(index - 1) : null;
                    ArtifactRunEvent next = index + 1 < events.size() ? events.get(index + 1) : null;
                    return new ArtifactRunStageTraceDto(
                            event.getStage(),
                            event.getStatus(),
                            event.getMessage(),
                            event.getCreatedAt(),
                            durationMs(previous == null ? null : previous.getCreatedAt(), event.getCreatedAt()),
                            durationMs(event.getCreatedAt(), next == null ? null : next.getCreatedAt()),
                            jsonMapper.toMap(event.getPayloadJson())
                    );
                })
                .toList();
    }

    private ArtifactRunEvent lastEvent(List<ArtifactRunEvent> events, String stage) {
        if (events == null || events.isEmpty()) {
            return null;
        }
        for (int index = events.size() - 1; index >= 0; index--) {
            ArtifactRunEvent event = events.get(index);
            if (stage.equals(event.getStage())) {
                return event;
            }
        }
        return null;
    }

    private Long totalDurationMs(ArtifactRun run, List<ArtifactRunEvent> events) {
        Long runDuration = durationMs(run.getStartedAt(), run.getCompletedAt());
        if (runDuration != null) {
            return runDuration;
        }
        if (events == null || events.size() < 2) {
            return null;
        }
        return durationMs(events.get(0).getCreatedAt(), events.get(events.size() - 1).getCreatedAt());
    }

    private Long durationMs(OffsetDateTime from, OffsetDateTime to) {
        if (from == null || to == null || to.isBefore(from)) {
            return null;
        }
        return Duration.between(from, to).toMillis();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> jsonMaps(Json json) {
        return jsonMapper.toList(json).stream()
                .filter(item -> item instanceof Map<?, ?>)
                .map(item -> {
                    Map<String, Object> map = new LinkedHashMap<>();
                    ((Map<?, ?>) item).forEach((key, value) -> map.put(String.valueOf(key), value));
                    return map;
                })
                .toList();
    }

    private Map<String, Object> parseJsonObject(String value) {
        if (value == null || value.isBlank()) {
            return Map.of();
        }
        return jsonMapper.toMap(Json.of(value));
    }

    private Double doubleValue(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
