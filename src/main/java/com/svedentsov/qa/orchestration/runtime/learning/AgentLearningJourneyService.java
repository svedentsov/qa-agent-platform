package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.difflib.DiffUtils;
import com.github.difflib.UnifiedDiffUtils;
import com.github.difflib.patch.Patch;
import com.svedentsov.qa.orchestration.memory.AgentExperienceJson;
import com.svedentsov.qa.orchestration.memory.AgentExperienceMemoryService;
import com.svedentsov.qa.orchestration.memory.AgentExperienceRecord;
import com.svedentsov.qa.orchestration.memory.AgentExperienceRecordRepository;
import com.svedentsov.qa.orchestration.memory.ExperienceStatus;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.ActionRequest;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.ActionResponse;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.ArtifactDetails;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.ArtifactPreview;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.ArtifactSource;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.Diagnostics;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.DiffAvailability;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.DiffResponse;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.EventPage;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.JourneyItem;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.Rollback;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.Usage;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoard;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardRequest;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardService;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskRequest;
import com.svedentsov.qa.skills.application.SkillService;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Learning Journey Service, используемый в контуре обучения agent runtime.
 */
@Service
@RequiredArgsConstructor
public class AgentLearningJourneyService {

    private static final String FOLLOW_UP_BOARD_NAME = "Learning Journey follow-up";
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };

    private final AgentLearningCandidateService candidateService;
    private final AgentLearningCandidateRepository candidateRepository;
    private final AgentLearningCandidateEventRepository eventRepository;
    private final AgentLearningEvaluationRunRepository evaluationRunRepository;
    private final AgentLearningPromotionService promotionService;
    private final AgentExperienceMemoryService experienceMemoryService;
    private final AgentExperienceRecordRepository experienceRecordRepository;
    private final AgentTaskBoardService taskBoardService;
    private final SkillService skillService;
    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;

    public Mono<EventPage> events(AgentLearningJourneyQuery query) {
        AgentLearningJourneyQuery safeQuery = query == null
                ? new AgentLearningJourneyQuery(null, null, null, null, null, null, null, null, null, null, null, null, null, null, 100, null)
                : query;
        int limit = safeQuery.safeLimit();
        return candidateService.list(new AgentLearningCandidateQuery(null, null, null, null, null, null, null, null, null, 200))
                .collectList()
                .flatMap(candidates -> Mono.zip(
                        candidateJourneyItems(candidates),
                        skillUsageItems(limit, candidates),
                        memoryUsageItems(limit, candidates)
                ))
                .map(tuple -> {
                    List<JourneyItem> merged = new ArrayList<>();
                    merged.addAll(tuple.getT1());
                    merged.addAll(tuple.getT2());
                    merged.addAll(tuple.getT3());
                    List<JourneyItem> filtered = merged.stream()
                            .filter(item -> matches(item, safeQuery))
                            .sorted(Comparator.comparing(
                                    JourneyItem::eventTime,
                                    Comparator.nullsLast(Comparator.reverseOrder())
                            ))
                            .limit(limit)
                            .toList();
                    return new EventPage(filtered, null);
                });
    }

    public Mono<Diagnostics> diagnostics() {
        return events(new AgentLearningJourneyQuery(null, null, null, null, null, null, null, null, null, null, null, null, null, null, 200, null))
                .map(page -> {
                    List<JourneyItem> items = page.items();
                    long activeArtifacts = items.stream()
                            .filter(item -> "ACTIVE".equalsIgnoreCase(safe(item.artifactStatus())))
                            .map(JourneyItem::artifactRef)
                            .filter(this::hasText)
                            .distinct()
                            .count();
                    long runtimeUsageEvents = items.stream()
                            .filter(item -> "SKILL_LOADED".equals(item.eventType()) || "MEMORY_RETRIEVED".equals(item.eventType()))
                            .count();
                    long warningEvents = items.stream()
                            .filter(item -> !item.warnings().isEmpty())
                            .count();
                    List<String> alerts = new ArrayList<>();
                    if (items.isEmpty()) {
                        alerts.add("Событий Learning Journey пока нет.");
                    }
                    if (warningEvents > 0) {
                        alerts.add("Есть события с предупреждениями: " + warningEvents + ".");
                    }
                    return new Diagnostics(
                            items.size(),
                            activeArtifacts,
                            runtimeUsageEvents,
                            warningEvents,
                            Instant.now(),
                            countBy(items, JourneyItem::eventType),
                            countBy(items, JourneyItem::artifactType),
                            alerts
                    );
                });
    }

    public Mono<ArtifactDetails> details(String artifactRef) {
        String normalizedRef = requireArtifactRef(artifactRef);
        return findCandidateByArtifactRef(normalizedRef)
                .map(Optional::of)
                .switchIfEmpty(Mono.just(Optional.empty()))
                .flatMap(candidate -> {
                    if (isExperienceRef(normalizedRef)) {
                        return memoryDetails(normalizedRef, candidate);
                    }
                    if (isSkillRef(normalizedRef)) {
                        return skillDetails(normalizedRef, candidate);
                    }
                    if (candidate.isPresent()) {
                        return candidateDetails(normalizedRef, candidate.get());
                    }
                    return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Learning artifact not found: " + normalizedRef));
                });
    }

    public Mono<DiffResponse> diff(String artifactRef) {
        String normalizedRef = requireArtifactRef(artifactRef);
        return findCandidateByArtifactRef(normalizedRef)
                .map(Optional::of)
                .switchIfEmpty(Mono.just(Optional.empty()))
                .flatMap(candidate -> {
                    if (candidate.isPresent()) {
                        Map<String, Object> patch = candidateService.patch(candidate.get());
                        String oldText = firstText(patch, "baselineSkillMd", "baseSkillMd", "currentSkillMd", "oldSkillMd");
                        String newText = firstText(patch, "proposedSkillMd", "skillMd", "content", "markdown", "newSkillMd");
                        Mono<String> oldMono = hasText(oldText)
                                ? Mono.just(oldText)
                                : skillMdByRef(candidate.get().getRollbackRef()).defaultIfEmpty("");
                        Mono<String> newMono = hasText(newText)
                                ? Mono.just(newText)
                                : skillMdByRef(firstNonBlank(candidate.get().getPromotedRef(), normalizedRef)).defaultIfEmpty("");
                        return Mono.zip(oldMono, newMono)
                                .map(tuple -> diffResponse(normalizedRef, tuple.getT1(), tuple.getT2()));
                    }
                    return skillMdByRef(normalizedRef)
                            .flatMap(newText -> Mono.just(diffResponse(normalizedRef, "", newText)))
                            .switchIfEmpty(Mono.just(new DiffResponse(
                                    normalizedRef,
                                    "UNIFIED",
                                    true,
                                    "",
                                    List.of("Для этого artifact нет diff.")
                            )));
                });
    }

    public Mono<ActionResponse> archive(String artifactRef, ActionRequest request) {
        String normalizedRef = requireArtifactRef(artifactRef);
        ActionRequest safeRequest = requireReason(request, false);
        if (isExperienceRef(normalizedRef)) {
            UUID recordId = refUuid(normalizedRef, "experience:");
            return experienceMemoryService.archive(recordId, safeRequest.actor(), safeRequest.reason())
                    .map(record -> actionResponse(normalizedRef, "ARCHIVE", record.getStatus(), "Запись памяти архивирована.", null, null));
        }
        if (isSkillRef(normalizedRef)) {
            return skillIdForRef(normalizedRef)
                    .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Skill artifact not found: " + normalizedRef)))
                    .flatMap(skillId -> skillService.archive(skillId)
                            .thenReturn(actionResponse(normalizedRef, "ARCHIVE", "ARCHIVED", "Скилл архивирован через существующий skill service.", null, null)));
        }
        return findCandidateByArtifactRef(normalizedRef)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Learning artifact not found: " + normalizedRef)))
                .flatMap(candidate -> candidateService.audit(
                                candidate.getId(),
                                null,
                                "journey_artifact_archived",
                                safeRequest.actor(),
                                Map.of(
                                        "artifactRef", normalizedRef,
                                        "reason", safeRequest.reason()
                                )
                        )
                        .map(event -> actionResponse(normalizedRef, "ARCHIVE", "ARCHIVED", "Artifact скрыт в journey-аудите.", null, event.getId())));
    }

    public Mono<ActionResponse> rollback(String artifactRef, ActionRequest request) {
        String normalizedRef = requireArtifactRef(artifactRef);
        ActionRequest safeRequest = requireReason(request, false);
        return findCandidateByArtifactRef(normalizedRef)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Rollback candidate not found for: " + normalizedRef)))
                .flatMap(candidate -> promotionService.rollback(
                                candidate.getId(),
                                new AgentLearningPromotionRequest(safeRequest.actor(), safeRequest.reason(), AgentLearningPromotionMode.PROMOTE)
                        )
                        .map(result -> new ActionResponse(
                                normalizedRef,
                                "ROLLBACK",
                                result.status().name(),
                                "Откат выполнен через существующий learning rollback path.",
                                null,
                                result.auditEventId(),
                                result.createdAt()
                        )));
    }

    public Mono<ActionResponse> followUp(String artifactRef, ActionRequest request) {
        String normalizedRef = requireArtifactRef(artifactRef);
        ActionRequest safeRequest = requireReason(request, true);
        return findCandidateByArtifactRef(normalizedRef)
                .map(Optional::of)
                .switchIfEmpty(Mono.just(Optional.empty()))
                .flatMap(candidate -> findOrCreateFollowUpBoard(candidate)
                        .flatMap(board -> taskBoardService.enqueueTask(new AgentTaskRequest(
                                board.getId(),
                                null,
                                "knowledge-consistency-guardian",
                                CapabilityProfile.AGENT,
                                followUpInput(normalizedRef, safeRequest, candidate),
                                "learning-journey:" + normalizedRef
                        ))
                        .flatMap(task -> {
                            Mono<UUID> audit = candidate
                                    .map(value -> candidateService.audit(
                                                    value.getId(),
                                                    null,
                                                    "journey_follow_up_created",
                                                    safeRequest.actor(),
                                                    Map.of(
                                                            "artifactRef", normalizedRef,
                                                            "taskId", task.getId().toString(),
                                                            "boardId", board.getId().toString(),
                                                            "reason", safeRequest.reason()
                                                    )
                                            )
                                            .map(AgentLearningCandidateEvent::getId))
                                    .orElse(Mono.just(task.getId()));
                            return audit.map(auditId -> new ActionResponse(
                                    normalizedRef,
                                    "CREATE_FOLLOW_UP",
                                    "QUEUED",
                                    "Follow-up задача создана в доске задач агентского режима.",
                                    "task-board:" + board.getId() + "/task:" + task.getId(),
                                    auditId,
                                    Instant.now()
                            ));
                        })));
    }

    private Mono<List<JourneyItem>> candidateJourneyItems(List<AgentLearningCandidate> candidates) {
        return Flux.fromIterable(candidates)
                .flatMap(candidate -> Mono.zip(
                                evaluationRunRepository.findByCandidateIdOrderByCreatedAtDesc(candidate.getId()).collectList(),
                                eventRepository.findByCandidateIdOrderByCreatedAtDesc(candidate.getId()).collectList()
                        )
                        .map(tuple -> candidateItems(candidate, tuple.getT1(), tuple.getT2())))
                .flatMapIterable(items -> items)
                .collectList();
    }

    private List<JourneyItem> candidateItems(
            AgentLearningCandidate candidate,
            List<AgentLearningEvaluationRun> evaluations,
            List<AgentLearningCandidateEvent> events
    ) {
        List<JourneyItem> items = new ArrayList<>();
        if (events.stream().noneMatch(event -> "candidate_created".equals(event.getEventType()))) {
            items.add(candidateItem(candidate, "CANDIDATE_CREATED", candidate.getCreatedAt(), null, null, Map.of(), evaluations));
        }
        for (AgentLearningEvaluationRun evaluation : evaluations) {
            items.add(evaluationItem(candidate, evaluation, evaluations));
        }
        for (AgentLearningCandidateEvent event : events) {
            Map<String, Object> details = parseMap(event.getDetailsJson());
            items.add(candidateItem(
                    candidate,
                    normalizeEventType(event.getEventType()),
                    event.getCreatedAt(),
                    event,
                    details,
                    details,
                    evaluations
            ));
        }
        return items;
    }

    private JourneyItem evaluationItem(
            AgentLearningCandidate candidate,
            AgentLearningEvaluationRun evaluation,
            List<AgentLearningEvaluationRun> evaluations
    ) {
        String summary = "Evaluation завершена: gate " + safeLabel(evaluation.getGateVerdict());
        return baseItem(
                "journey:evaluation:" + evaluation.getId(),
                "EVALUATION_COMPLETED",
                firstInstant(evaluation.getFinishedAt(), evaluation.getCreatedAt(), candidate.getUpdatedAt()),
                candidate,
                evaluation.getId(),
                artifactType(candidate),
                artifactRef(candidate),
                artifactStatus(candidate),
                evaluation.getGateVerdict(),
                "agent-learning",
                null,
                summary,
                evidenceRefs(candidate, Map.of()),
                warnings(candidate, evaluations),
                actions(candidate)
        );
    }

    private JourneyItem candidateItem(
            AgentLearningCandidate candidate,
            String eventType,
            Instant eventTime,
            AgentLearningCandidateEvent event,
            Map<String, Object> eventDetails,
            Map<String, Object> detailSource,
            List<AgentLearningEvaluationRun> evaluations
    ) {
        String artifactRef = firstNonBlank(text(eventDetails, "promotedRef"), candidate.getPromotedRef(), artifactRef(candidate));
        String reason = firstNonBlank(text(eventDetails, "reason"), candidate.getDecisionReason());
        String actor = event == null ? firstNonBlank(candidate.getDecidedBy(), "agent-learning") : firstNonBlank(event.getActor(), "agent-learning");
        return baseItem(
                event == null ? "journey:candidate:" + candidate.getId() : "journey:event:" + event.getId(),
                eventType,
                firstInstant(eventTime, candidate.getUpdatedAt(), candidate.getCreatedAt()),
                candidate,
                event == null ? null : event.getEvaluationRunId(),
                artifactType(candidate),
                artifactRef,
                artifactStatus(candidate),
                firstNonBlank(text(eventDetails, "gateVerdict"), candidate.getGateVerdict()),
                actor,
                reason,
                summary(eventType, candidate, eventDetails),
                evidenceRefs(candidate, detailSource),
                warnings(candidate, evaluations),
                actions(candidate)
        );
    }

    private JourneyItem baseItem(
            String id,
            String eventType,
            Instant eventTime,
            AgentLearningCandidate candidate,
            UUID evaluationRunId,
            String artifactType,
            String artifactRef,
            String artifactStatus,
            String gateVerdict,
            String actor,
            String reason,
            String summary,
            List<String> evidenceRefs,
            List<String> warnings,
            List<String> actions
    ) {
        Map<String, Object> risk = candidate == null ? Map.of() : candidateService.risk(candidate);
        return new JourneyItem(
                id,
                eventType,
                eventTime,
                candidate == null ? null : safe(candidate.getRuntimeModeId()),
                text(risk, "runtimeModeFingerprint"),
                candidate == null ? null : safe(candidate.getTenantId()),
                candidate == null ? null : candidate.getProjectId(),
                candidate == null ? null : safe(candidate.getWorkspaceId()),
                candidate == null ? null : safe(candidate.getSourceAgent()),
                candidate == null ? null : candidate.getSourceTrajectoryId(),
                candidate == null ? null : candidate.getId(),
                evaluationRunId,
                artifactType,
                artifactRef,
                artifactStatus,
                candidate == null ? null : safe(candidate.getTargetRef()),
                safe(gateVerdict),
                safe(actor),
                safe(reason),
                safe(summary),
                evidenceRefs,
                warnings,
                actions
        );
    }

    private Mono<List<JourneyItem>> skillUsageItems(int limit, List<AgentLearningCandidate> candidates) {
        Map<String, AgentLearningCandidate> byPromotedRef = candidateByPromotedRef(candidates);
        return databaseClient.sql("""
                        SELECT
                            snap.id,
                            snap.run_id,
                            snap.custom_agent_id,
                            snap.skill_id,
                            snap.skill_version_id,
                            snap.applied_at,
                            s.name,
                            s.status
                        FROM agent_skill_run_snapshots snap
                        JOIN skills s ON s.id = snap.skill_id
                        ORDER BY snap.applied_at DESC
                        LIMIT :limit
                        """)
                .bind("limit", limit)
                .map((row, metadata) -> skillUsageItem(row, byPromotedRef))
                .all()
                .collectList();
    }

    private JourneyItem skillUsageItem(Row row, Map<String, AgentLearningCandidate> byPromotedRef) {
        UUID versionId = row.get("skill_version_id", UUID.class);
        String artifactRef = versionId == null ? "skill:" + row.get("skill_id", UUID.class) : "skillVersion:" + versionId;
        AgentLearningCandidate candidate = byPromotedRef.get(artifactRef);
        Instant appliedAt = instant(row.get("applied_at", OffsetDateTime.class));
        return baseItem(
                "journey:skill-usage:" + row.get("id", UUID.class),
                "SKILL_LOADED",
                appliedAt,
                candidate,
                null,
                "SKILL_VERSION",
                artifactRef,
                safe(row.get("status", String.class)).toUpperCase(Locale.ROOT),
                candidate == null ? null : candidate.getGateVerdict(),
                firstNonBlank(row.get("custom_agent_id", String.class), "agent-runtime"),
                null,
                "Скилл загружен в runtime: " + safe(row.get("name", String.class)),
                candidate == null ? List.of("run:" + row.get("run_id", UUID.class)) : evidenceRefs(candidate, Map.of()),
                List.of(),
                List.of("OPEN_EVIDENCE", "CREATE_FOLLOW_UP")
        );
    }

    private Mono<List<JourneyItem>> memoryUsageItems(int limit, List<AgentLearningCandidate> candidates) {
        Map<String, AgentLearningCandidate> byPromotedRef = candidateByPromotedRef(candidates);
        return databaseClient.sql("""
                        SELECT
                            event.id,
                            event.record_id,
                            event.actor,
                            event.details_json,
                            event.created_at,
                            record.title,
                            record.status
                        FROM agent_experience_audit_events event
                        JOIN agent_experience_records record ON record.id = event.record_id
                        WHERE event.event_type = 'record_retrieved_in_runtime'
                        ORDER BY event.created_at DESC
                        LIMIT :limit
                        """)
                .bind("limit", limit)
                .map((row, metadata) -> memoryUsageItem(row, byPromotedRef))
                .all()
                .collectList();
    }

    private JourneyItem memoryUsageItem(Row row, Map<String, AgentLearningCandidate> byPromotedRef) {
        UUID recordId = row.get("record_id", UUID.class);
        String artifactRef = "experience:" + recordId;
        AgentLearningCandidate candidate = byPromotedRef.get(artifactRef);
        return baseItem(
                "journey:memory-usage:" + row.get("id", UUID.class),
                "MEMORY_RETRIEVED",
                instant(row.get("created_at", OffsetDateTime.class)),
                candidate,
                null,
                "MEMORY_RECORD",
                artifactRef,
                safe(row.get("status", String.class)),
                candidate == null ? null : candidate.getGateVerdict(),
                firstNonBlank(row.get("actor", String.class), "agent-runtime"),
                null,
                "Память извлечена в runtime: " + safe(row.get("title", String.class)),
                candidate == null ? List.of(artifactRef) : evidenceRefs(candidate, parseMap(row.get("details_json"))),
                List.of(),
                List.of("OPEN_EVIDENCE", "CREATE_FOLLOW_UP")
        );
    }

    private Mono<ArtifactDetails> candidateDetails(String artifactRef, AgentLearningCandidate candidate) {
        return Mono.zip(
                        evaluationRunRepository.findByCandidateIdOrderByCreatedAtDesc(candidate.getId()).collectList(),
                        events(new AgentLearningJourneyQuery(null, null, null, null, null, null, null, artifactRef, null, null, null, null, null, null, 50, null))
                )
                .map(tuple -> {
                    List<AgentLearningEvaluationRun> evaluations = tuple.getT1();
                    Map<String, Object> patch = candidateService.patch(candidate);
                    Map<String, Object> risk = candidateService.risk(candidate);
                    return new ArtifactDetails(
                            artifactRef,
                            artifactType(candidate),
                            artifactStatus(candidate),
                            candidate.getRuntimeModeId(),
                            allowedRuntimeModes(candidate, patch, risk),
                            scope(candidate, patch, risk),
                            new ArtifactSource(candidate.getSourceTrajectoryId(), candidate.getId(), latestEvaluationId(evaluations)),
                            new ArtifactPreview(true, previewText(candidate, patch), Map.of("targetRef", safe(candidate.getTargetRef()))),
                            new DiffAvailability(AgentLearningCandidateType.SKILL_PATCH.name().equals(candidate.getCandidateType()), true, "UNIFIED"),
                            new Usage(0, null),
                            new Rollback(hasText(candidate.getRollbackRef()), candidate.getRollbackRef()),
                            warnings(candidate, evaluations),
                            explanation(candidate, evaluations, artifactRef, new Usage(0, null)),
                            tuple.getT2().items()
                    );
                });
    }

    private Mono<ArtifactDetails> memoryDetails(String artifactRef, Optional<AgentLearningCandidate> candidate) {
        UUID recordId = refUuid(artifactRef, "experience:");
        return Mono.zip(
                        experienceMemoryService.get(recordId),
                        memoryUsage(recordId),
                        candidate.map(value -> evaluationRunRepository.findByCandidateIdOrderByCreatedAtDesc(value.getId()).collectList())
                                .orElse(Mono.just(List.of()))
                )
                .flatMap(tuple -> events(new AgentLearningJourneyQuery(null, null, null, "MEMORY_RECORD", null, null, null, artifactRef, null, null, null, null, null, null, 50, null))
                        .map(page -> {
                            AgentExperienceRecord record = tuple.getT1();
                            Usage usage = tuple.getT2();
                            AgentLearningCandidate sourceCandidate = candidate.orElse(null);
                            List<AgentLearningEvaluationRun> evaluations = tuple.getT3();
                            Map<String, Object> scope = parseMap(record.getScopeJson());
                            Map<String, Object> evidence = parseMap(record.getEvidenceJson());
                            return new ArtifactDetails(
                                    artifactRef,
                                    "MEMORY_RECORD",
                                    record.getStatus(),
                                    sourceCandidate == null ? null : sourceCandidate.getRuntimeModeId(),
                                    stringList(scope.get("runtimeModes")),
                                    AgentRuntimeRedactor.redactNullableMap(scope),
                                    new ArtifactSource(sourceCandidate == null ? uuidText(evidence, "sourceTrajectoryId") : sourceCandidate.getSourceTrajectoryId(),
                                            sourceCandidate == null ? null : sourceCandidate.getId(),
                                            latestEvaluationId(evaluations)),
                                    new ArtifactPreview(true, trimPreview(record.getTitle() + "\n" + record.getSummary() + "\n" + record.getLesson()), Map.of(
                                            "type", safe(record.getType()),
                                            "confidence", record.getConfidenceOverall()
                                    )),
                                    new DiffAvailability(false, true, "UNIFIED"),
                                    usage,
                                    new Rollback(sourceCandidate != null && hasText(sourceCandidate.getRollbackRef()), sourceCandidate == null ? null : sourceCandidate.getRollbackRef()),
                                    memoryWarnings(record, sourceCandidate, evaluations, usage),
                                    explanation(sourceCandidate, evaluations, artifactRef, usage),
                                    page.items()
                            );
                        }));
    }

    private Mono<ArtifactDetails> skillDetails(String artifactRef, Optional<AgentLearningCandidate> candidate) {
        return skillInfo(artifactRef)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Skill artifact not found: " + artifactRef)))
                .flatMap(skill -> Mono.zip(
                                skillUsage(artifactRef),
                                candidate.map(value -> evaluationRunRepository.findByCandidateIdOrderByCreatedAtDesc(value.getId()).collectList())
                                        .orElse(Mono.just(List.of())),
                                events(new AgentLearningJourneyQuery(null, null, null, "SKILL_VERSION", null, null, null, artifactRef, null, null, null, null, null, null, 50, null))
                        )
                        .map(tuple -> {
                            AgentLearningCandidate sourceCandidate = candidate.orElse(null);
                            List<AgentLearningEvaluationRun> evaluations = tuple.getT2();
                            Usage usage = tuple.getT1();
                            return new ArtifactDetails(
                                    artifactRef,
                                    "SKILL_VERSION",
                                    safe(skill.get("status")).toUpperCase(Locale.ROOT),
                                    sourceCandidate == null ? null : sourceCandidate.getRuntimeModeId(),
                                    sourceCandidate == null ? List.of() : allowedRuntimeModes(sourceCandidate, candidateService.patch(sourceCandidate), candidateService.risk(sourceCandidate)),
                                    sourceCandidate == null ? Map.of() : scope(sourceCandidate, candidateService.patch(sourceCandidate), candidateService.risk(sourceCandidate)),
                                    new ArtifactSource(sourceCandidate == null ? null : sourceCandidate.getSourceTrajectoryId(),
                                            sourceCandidate == null ? null : sourceCandidate.getId(),
                                            latestEvaluationId(evaluations)),
                                    new ArtifactPreview(true, trimPreview(skill.get("name") + "\n" + skill.get("description")), Map.of(
                                            "skillId", skill.get("skillId"),
                                            "versionId", skill.get("versionId"),
                                            "versionNumber", skill.get("versionNumber"),
                                            "validationStatus", skill.get("validationStatus")
                                    )),
                                    new DiffAvailability(true, true, "UNIFIED"),
                                    usage,
                                    new Rollback(sourceCandidate != null && hasText(sourceCandidate.getRollbackRef()), sourceCandidate == null ? null : sourceCandidate.getRollbackRef()),
                                    sourceCandidate == null ? List.of() : warnings(sourceCandidate, evaluations),
                                    explanation(sourceCandidate, evaluations, artifactRef, usage),
                                    tuple.getT3().items()
                            );
                        }));
    }

    private Mono<Usage> skillUsage(String artifactRef) {
        UUID versionId = refUuid(artifactRef, "skillVersion:");
        UUID skillId = refUuid(artifactRef, "skill:");
        String where = versionId != null ? "skill_version_id = :id" : "skill_id = :id";
        UUID id = versionId != null ? versionId : skillId;
        if (id == null) {
            return Mono.just(new Usage(0, null));
        }
        return databaseClient.sql("""
                        SELECT COUNT(*) AS total_uses, MAX(applied_at) AS last_used_at
                        FROM agent_skill_run_snapshots
                        WHERE %s
                        """.formatted(where))
                .bind("id", id)
                .map((row, metadata) -> new Usage(longValue(row.get("total_uses")), instant(row.get("last_used_at", OffsetDateTime.class))))
                .one()
                .defaultIfEmpty(new Usage(0, null));
    }

    private Mono<Usage> memoryUsage(UUID recordId) {
        return databaseClient.sql("""
                        SELECT COUNT(*) AS total_uses, MAX(created_at) AS last_used_at
                        FROM agent_experience_audit_events
                        WHERE record_id = :recordId AND event_type = 'record_retrieved_in_runtime'
                        """)
                .bind("recordId", recordId)
                .map((row, metadata) -> new Usage(longValue(row.get("total_uses")), instant(row.get("last_used_at", OffsetDateTime.class))))
                .one()
                .defaultIfEmpty(new Usage(0, null));
    }

    private Mono<Map<String, String>> skillInfo(String artifactRef) {
        UUID versionId = refUuid(artifactRef, "skillVersion:");
        UUID skillId = refUuid(artifactRef, "skill:");
        DatabaseClient.GenericExecuteSpec spec;
        if (versionId != null) {
            spec = databaseClient.sql("""
                            SELECT s.id AS skill_id, s.name, s.description, s.status,
                                   v.id AS version_id, v.version_number, v.validation_status
                            FROM skill_versions v
                            JOIN skills s ON s.id = v.skill_id
                            WHERE v.id = :id
                            """)
                    .bind("id", versionId);
        } else if (skillId != null) {
            spec = databaseClient.sql("""
                            SELECT s.id AS skill_id, s.name, s.description, s.status,
                                   v.id AS version_id, v.version_number, v.validation_status
                            FROM skills s
                            LEFT JOIN skill_versions v ON v.id = s.current_version_id
                            WHERE s.id = :id
                            """)
                    .bind("id", skillId);
        } else {
            return Mono.empty();
        }
        return spec.map((row, metadata) -> Map.of(
                        "skillId", stringValue(row.get("skill_id", UUID.class)),
                        "name", safe(row.get("name", String.class)),
                        "description", safe(row.get("description", String.class)),
                        "status", safe(row.get("status", String.class)),
                        "versionId", stringValue(row.get("version_id", UUID.class)),
                        "versionNumber", String.valueOf(row.get("version_number", Integer.class)),
                        "validationStatus", safe(row.get("validation_status", String.class))
                ))
                .one();
    }

    private Mono<UUID> skillIdForRef(String artifactRef) {
        UUID skillId = refUuid(artifactRef, "skill:");
        if (skillId != null) {
            return Mono.just(skillId);
        }
        UUID versionId = refUuid(artifactRef, "skillVersion:");
        if (versionId == null) {
            return Mono.empty();
        }
        return databaseClient.sql("SELECT skill_id FROM skill_versions WHERE id = :id")
                .bind("id", versionId)
                .map((row, metadata) -> row.get("skill_id", UUID.class))
                .one();
    }

    private Mono<String> skillMdByRef(String artifactRef) {
        UUID versionId = refUuid(artifactRef, "skillVersion:");
        UUID skillId = refUuid(artifactRef, "skill:");
        DatabaseClient.GenericExecuteSpec spec;
        if (versionId != null) {
            spec = databaseClient.sql("SELECT skill_md FROM skill_versions WHERE id = :id").bind("id", versionId);
        } else if (skillId != null) {
            spec = databaseClient.sql("""
                            SELECT v.skill_md
                            FROM skills s
                            JOIN skill_versions v ON v.id = s.current_version_id
                            WHERE s.id = :id
                            """)
                    .bind("id", skillId);
        } else {
            return Mono.empty();
        }
        return spec.map((row, metadata) -> row.get("skill_md", String.class)).one();
    }

    private DiffResponse diffResponse(String artifactRef, String oldText, String newText) {
        if (!hasText(oldText) && !hasText(newText)) {
            return new DiffResponse(artifactRef, "UNIFIED", true, "", List.of("Для этого artifact нет diff."));
        }
        List<String> oldLines = safeLines(oldText);
        List<String> newLines = safeLines(newText);
        Patch<String> patch = DiffUtils.diff(oldLines, newLines);
        List<String> diff = UnifiedDiffUtils.generateUnifiedDiff("old", "new", oldLines, patch, 3);
        String text = String.join("\n", diff);
        return new DiffResponse(
                artifactRef,
                "UNIFIED",
                true,
                text.length() > 12000 ? text.substring(0, 12000) + "\n... diff truncated ..." : text,
                List.of()
        );
    }

    private List<String> safeLines(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return text.lines()
                .map(AgentRuntimeRedactor::redactText)
                .limit(500)
                .toList();
    }

    private Mono<AgentLearningCandidate> findCandidateByArtifactRef(String artifactRef) {
        UUID candidateId = refUuid(artifactRef, "candidate:");
        if (candidateId != null) {
            return candidateService.get(candidateId);
        }
        return candidateRepository.findAllByOrderByCreatedAtDesc()
                .filter(candidate -> artifactRefMatches(candidate, artifactRef))
                .next();
    }

    private boolean artifactRefMatches(AgentLearningCandidate candidate, String artifactRef) {
        if (candidate == null || artifactRef == null) {
            return false;
        }
        Set<String> refs = new LinkedHashSet<>();
        refs.add("candidate:" + candidate.getId());
        refs.add(candidate.getPromotedRef());
        refs.add(candidate.getRollbackRef());
        refs.add(candidate.getTargetRef());
        if (hasText(candidate.getTargetRef())) {
            refs.add("skill:" + candidate.getTargetRef());
            refs.add("experience:" + candidate.getTargetRef());
        }
        return refs.stream().filter(Objects::nonNull).anyMatch(artifactRef::equals);
    }

    private Mono<AgentTaskBoard> findOrCreateFollowUpBoard(Optional<AgentLearningCandidate> candidate) {
        String tenantId = candidate.map(AgentLearningCandidate::getTenantId).orElse(null);
        UUID projectId = candidate.map(AgentLearningCandidate::getProjectId).orElse(null);
        String workspaceId = candidate.map(AgentLearningCandidate::getWorkspaceId).orElse(null);
        UUID sessionId = candidate.map(AgentLearningCandidate::getSessionId).orElse(null);
        return taskBoardService.listBoards(tenantId, projectId)
                .filter(board -> FOLLOW_UP_BOARD_NAME.equals(board.getName()))
                .next()
                .switchIfEmpty(taskBoardService.createBoard(new AgentTaskBoardRequest(
                        FOLLOW_UP_BOARD_NAME,
                        tenantId,
                        projectId,
                        workspaceId,
                        sessionId
                )));
    }

    private Map<String, Object> followUpInput(
            String artifactRef,
            ActionRequest request,
            Optional<AgentLearningCandidate> candidate
    ) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("title", request.title());
        input.put("reason", request.reason());
        input.put("artifactRef", artifactRef);
        input.put("source", "learning-journey");
        input.put("actor", request.actor());
        candidate.ifPresent(value -> {
            input.put("candidateId", stringValue(value.getId()));
            input.put("candidateType", value.getCandidateType());
            input.put("runtimeModeId", value.getRuntimeModeId());
            input.put("targetRef", value.getTargetRef());
            input.put("sourceTrajectoryId", stringValue(value.getSourceTrajectoryId()));
        });
        return AgentRuntimeRedactor.redactNullableMap(input);
    }

    private boolean matches(JourneyItem item, AgentLearningJourneyQuery query) {
        if (item == null) {
            return false;
        }
        return matchesTime(item.eventTime(), query.from(), query.to())
                && matchesText(item.runtimeModeId(), query.runtimeModeId())
                && matchesText(item.artifactType(), query.artifactType())
                && matchesText(item.artifactStatus(), query.artifactStatus())
                && matchesText(item.gateVerdict(), query.gateVerdict())
                && matchesContains(item.sourceAgent(), query.sourceAgent())
                && matchesTargetRef(item, query.targetRef())
                && matchesContains(item.actor(), query.actor())
                && matchesText(stringValue(item.projectId()), query.projectId())
                && matchesContains(item.workspaceId(), query.workspaceId())
                && (query.hasRollback() == null || hasRollback(item) == query.hasRollback())
                && (query.hasWarnings() == null || item.warnings().isEmpty() != query.hasWarnings())
                && matchesSearch(item, query.q());
    }

    private boolean matchesTime(Instant value, Instant from, Instant to) {
        if (value == null) {
            return from == null && to == null;
        }
        if (from != null && value.isBefore(from)) {
            return false;
        }
        return to == null || !value.isAfter(to);
    }

    private boolean matchesText(String actual, String expected) {
        return !hasText(expected) || (hasText(actual) && actual.equalsIgnoreCase(expected.trim()));
    }

    private boolean matchesContains(String actual, String expected) {
        return !hasText(expected) || (hasText(actual) && actual.toLowerCase(Locale.ROOT).contains(expected.trim().toLowerCase(Locale.ROOT)));
    }

    private boolean matchesTargetRef(JourneyItem item, String expected) {
        return !hasText(expected)
                || matchesContains(item.targetRef(), expected)
                || matchesContains(item.artifactRef(), expected);
    }

    private boolean hasRollback(JourneyItem item) {
        return item.actions().stream().anyMatch(action -> "ROLLBACK".equalsIgnoreCase(action))
                || item.warnings().stream().anyMatch(warning -> "rollback_history".equalsIgnoreCase(warning))
                || "ARTIFACT_ROLLED_BACK".equalsIgnoreCase(safe(item.eventType()));
    }

    private boolean matchesSearch(JourneyItem item, String expected) {
        if (!hasText(expected)) {
            return true;
        }
        return containsAny(expected,
                item.targetRef(),
                item.artifactRef(),
                item.summary(),
                item.reason(),
                item.actor(),
                item.sourceAgent(),
                item.runtimeModeId()
        ) || item.evidenceRefs().stream().anyMatch(ref -> matchesContains(ref, expected));
    }

    private boolean containsAny(String expected, String... values) {
        for (String value : values) {
            if (matchesContains(value, expected)) {
                return true;
            }
        }
        return false;
    }

    private Map<String, Long> countBy(List<JourneyItem> items, java.util.function.Function<JourneyItem, String> classifier) {
        Map<String, Long> result = new LinkedHashMap<>();
        for (JourneyItem item : items) {
            String key = safe(classifier.apply(item));
            result.merge(hasText(key) ? key : "UNKNOWN", 1L, Long::sum);
        }
        return result;
    }

    private Map<String, AgentLearningCandidate> candidateByPromotedRef(List<AgentLearningCandidate> candidates) {
        Map<String, AgentLearningCandidate> result = new LinkedHashMap<>();
        for (AgentLearningCandidate candidate : candidates) {
            if (hasText(candidate.getPromotedRef())) {
                result.put(candidate.getPromotedRef(), candidate);
            }
        }
        return result;
    }

    private String artifactType(AgentLearningCandidate candidate) {
        if (candidate == null || candidate.getCandidateType() == null) {
            return "LEARNING_ARTIFACT";
        }
        return switch (candidate.getCandidateType()) {
            case "MEMORY_ENTRY" -> "MEMORY_RECORD";
            case "SKILL_PATCH" -> "SKILL_VERSION";
            case "PROMPT_PATCH" -> "PROMPT_PATCH";
            case "TEST_MATRIX_UPDATE" -> "TEST_MATRIX_UPDATE";
            case "MODE_POLICY_TUNING" -> "MODE_POLICY";
            default -> "LEARNING_ARTIFACT";
        };
    }

    private String artifactRef(AgentLearningCandidate candidate) {
        return firstNonBlank(
                candidate.getPromotedRef(),
                candidate.getTargetRef(),
                "candidate:" + candidate.getId()
        );
    }

    private String artifactStatus(AgentLearningCandidate candidate) {
        if (candidate == null) {
            return "UNKNOWN";
        }
        return switch (safe(candidate.getStatus())) {
            case "PROMOTED", "CANARY" -> "ACTIVE";
            case "ROLLED_BACK" -> "ROLLED_BACK";
            case "REJECTED" -> "REJECTED";
            case "BLOCKED" -> "NEEDS_REVIEW";
            default -> candidate.getStatus();
        };
    }

    private List<String> evidenceRefs(AgentLearningCandidate candidate, Map<String, Object> extra) {
        LinkedHashSet<String> refs = new LinkedHashSet<>();
        Map<String, Object> patch = candidateService.patch(candidate);
        refs.addAll(stringList(patch.get("evidenceRefs")));
        refs.addAll(stringList(extra.get("evidenceRefs")));
        if (candidate.getSourceTrajectoryId() != null) {
            refs.add("trajectory:" + candidate.getSourceTrajectoryId());
        }
        if (candidate.getSourceProposalId() != null) {
            refs.add("proposal:" + candidate.getSourceProposalId());
        }
        if (candidate.getSourceExecutionId() != null) {
            refs.add("execution:" + candidate.getSourceExecutionId());
        }
        return refs.stream().filter(this::hasText).map(AgentRuntimeRedactor::redactText).toList();
    }

    private List<String> warnings(AgentLearningCandidate candidate, List<AgentLearningEvaluationRun> evaluations) {
        List<String> warnings = new ArrayList<>();
        if (!hasText(candidate.getRuntimeModeId())) {
            warnings.add("missing_runtime_mode");
        }
        if (candidate.getGateVerdict() != null && List.of("NEEDS_REVIEW", "FAILED", "BLOCKED").contains(candidate.getGateVerdict())) {
            warnings.add("gate_requires_attention");
        }
        if (evaluations == null || evaluations.isEmpty()) {
            warnings.add("missing_evaluation");
        }
        if (hasText(candidate.getRollbackRef()) || "ROLLED_BACK".equals(candidate.getStatus())) {
            warnings.add("rollback_history");
        }
        Map<String, Object> risk = candidateService.risk(candidate);
        if (truthy(risk.get("scopeExpansion"))) {
            warnings.add("scope_expansion_requires_review");
        }
        return warnings.stream().distinct().toList();
    }

    private List<String> memoryWarnings(
            AgentExperienceRecord record,
            AgentLearningCandidate candidate,
            List<AgentLearningEvaluationRun> evaluations,
            Usage usage
    ) {
        List<String> warnings = new ArrayList<>();
        if (candidate != null) {
            warnings.addAll(warnings(candidate, evaluations));
        }
        if (record.getStatus() != null && !ExperienceStatus.ACTIVE.name().equals(record.getStatus())) {
            warnings.add("artifact_not_active");
        }
        if (usage.totalUses() == 0) {
            warnings.add("low_usage");
        }
        if (record.getExpiresAt() != null && record.getExpiresAt().isBefore(Instant.now())) {
            warnings.add("stale_usage");
        }
        return warnings.stream().distinct().toList();
    }

    private List<String> actions(AgentLearningCandidate candidate) {
        List<String> actions = new ArrayList<>(List.of("OPEN_EVIDENCE", "CREATE_FOLLOW_UP"));
        if (AgentLearningCandidateType.SKILL_PATCH.name().equals(candidate.getCandidateType())) {
            actions.add("VIEW_DIFF");
        }
        if (hasText(candidate.getPromotedRef())) {
            actions.add("ARCHIVE");
        }
        if (hasText(candidate.getRollbackRef()) && ("PROMOTED".equals(candidate.getStatus()) || "CANARY".equals(candidate.getStatus()))) {
            actions.add("ROLLBACK");
        }
        return actions;
    }

    private List<String> allowedRuntimeModes(AgentLearningCandidate candidate, Map<String, Object> patch, Map<String, Object> risk) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        values.addAll(stringList(nestedValue(patch, "proposedScope", "allowedRuntimeModes")));
        values.addAll(stringList(nestedValue(risk, "proposedScope", "allowedRuntimeModes")));
        values.addAll(stringList(patch.get("allowedRuntimeModes")));
        values.addAll(stringList(risk.get("allowedRuntimeModes")));
        if (hasText(candidate.getRuntimeModeId())) {
            values.add(candidate.getRuntimeModeId());
        }
        return List.copyOf(values);
    }

    private Map<String, Object> scope(AgentLearningCandidate candidate, Map<String, Object> patch, Map<String, Object> risk) {
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("tenantId", safe(candidate.getTenantId()));
        scope.put("projectId", stringValue(candidate.getProjectId()));
        scope.put("workspaceId", safe(candidate.getWorkspaceId()));
        scope.put("runtimeModeId", safe(candidate.getRuntimeModeId()));
        scope.put("allowedRuntimeModes", allowedRuntimeModes(candidate, patch, risk));
        return AgentRuntimeRedactor.redactNullableMap(scope);
    }

    private List<String> explanation(
            AgentLearningCandidate candidate,
            List<AgentLearningEvaluationRun> evaluations,
            String artifactRef,
            Usage usage
    ) {
        List<String> result = new ArrayList<>();
        if (candidate == null) {
            result.add("Artifact найден в runtime usage или библиотеке, но source candidate не найден в текущем окне read model.");
            result.add("Детали ограничены безопасными metadata и usage-событиями.");
            return result;
        }
        if ("PROMOTED".equals(candidate.getStatus()) || "CANARY".equals(candidate.getStatus())) {
            result.add("Знание активно, потому что candidate имеет статус " + candidate.getStatus() + ".");
        } else {
            result.add("Знание не считается активным: текущий статус candidate " + candidate.getStatus() + ".");
        }
        if (hasText(candidate.getRuntimeModeId())) {
            result.add("Знание ограничено runtime mode " + candidate.getRuntimeModeId() + ".");
        } else {
            result.add("Runtime mode не указан, поэтому нужен ручной контроль области применения.");
        }
        if (evaluations != null && !evaluations.isEmpty()) {
            AgentLearningEvaluationRun latest = evaluations.get(0);
            result.add("Последняя evaluation дала gate " + safeLabel(latest.getGateVerdict()) + ".");
        } else {
            result.add("Evaluation evidence не найдено в текущем read model.");
        }
        if (hasText(candidate.getDecidedBy())) {
            result.add("Решение принял actor " + candidate.getDecidedBy() + ".");
        }
        if (usage.totalUses() > 0) {
            result.add("Artifact уже использовался в runtime: " + usage.totalUses() + " раз.");
        } else {
            result.add("Runtime usage для " + artifactRef + " пока не зафиксирован.");
        }
        return result;
    }

    private String summary(String eventType, AgentLearningCandidate candidate, Map<String, Object> details) {
        return switch (eventType) {
            case "CANDIDATE_CREATED" -> "Создан learning candidate: " + candidate.getSummary();
            case "EVALUATION_COMPLETED" -> "Evaluation завершена для " + candidate.getSummary();
            case "ARTIFACT_PROMOTED" -> "Artifact продвинут после проверки: " + candidate.getSummary();
            case "CANARY_STARTED" -> "Artifact запущен в canary: " + candidate.getSummary();
            case "ARTIFACT_ROLLED_BACK" -> "Artifact откатан: " + candidate.getSummary();
            case "CANDIDATE_REJECTED" -> "Candidate отклонен: " + candidate.getSummary();
            case "DRY_RUN_RECORDED" -> "Dry-run promotion записан: " + candidate.getSummary();
            case "FOLLOW_UP_CREATED" -> "Follow-up создан: " + candidate.getSummary();
            default -> firstNonBlank(text(details, "summary"), candidate.getSummary());
        };
    }

    private String normalizeEventType(String value) {
        if (value == null) {
            return "LEARNING_EVENT";
        }
        return switch (value) {
            case "candidate_created" -> "CANDIDATE_CREATED";
            case "evaluation_completed" -> "EVALUATION_COMPLETED";
            case "candidate_promoted" -> "ARTIFACT_PROMOTED";
            case "candidate_canary_started" -> "CANARY_STARTED";
            case "candidate_rolled_back" -> "ARTIFACT_ROLLED_BACK";
            case "candidate_rejected" -> "CANDIDATE_REJECTED";
            case "candidate_dry_run" -> "DRY_RUN_RECORDED";
            case "journey_follow_up_created" -> "FOLLOW_UP_CREATED";
            case "journey_artifact_archived" -> "ARTIFACT_ARCHIVED";
            default -> value.toUpperCase(Locale.ROOT);
        };
    }

    private UUID latestEvaluationId(List<AgentLearningEvaluationRun> evaluations) {
        return evaluations == null || evaluations.isEmpty() ? null : evaluations.get(0).getId();
    }

    private String previewText(AgentLearningCandidate candidate, Map<String, Object> patch) {
        return trimPreview(firstNonBlank(
                firstText(patch, "redactedPreview", "redactedExcerpt", "summary"),
                candidate.getRationale(),
                candidate.getSummary()
        ));
    }

    private String trimPreview(String value) {
        String redacted = AgentRuntimeRedactor.redactText(value == null ? "" : value.trim());
        return redacted.length() <= 900 ? redacted : redacted.substring(0, 900).trim() + "...";
    }

    private ActionResponse actionResponse(
            String artifactRef,
            String action,
            String status,
            String message,
            String followUpRef,
            UUID auditEventId
    ) {
        return new ActionResponse(artifactRef, action, status, message, followUpRef, auditEventId, Instant.now());
    }

    private ActionRequest requireReason(ActionRequest request, boolean requireTitle) {
        String actor = trimToNull(request == null ? null : request.actor());
        String reason = trimToNull(request == null ? null : request.reason());
        String title = trimToNull(request == null ? null : request.title());
        if (actor == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "actor is required");
        }
        if (reason == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "reason is required");
        }
        if (requireTitle && title == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title is required");
        }
        return new ActionRequest(safe(actor), safe(reason), safe(title));
    }

    private String requireArtifactRef(String artifactRef) {
        String normalized = trimToNull(artifactRef);
        if (normalized == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "artifactRef is required");
        }
        return normalized;
    }

    private boolean isExperienceRef(String artifactRef) {
        return refUuid(artifactRef, "experience:") != null;
    }

    private boolean isSkillRef(String artifactRef) {
        return refUuid(artifactRef, "skillVersion:") != null || refUuid(artifactRef, "skill:") != null;
    }

    private UUID refUuid(String ref, String prefix) {
        if (!hasText(ref) || !ref.startsWith(prefix)) {
            return null;
        }
        try {
            return UUID.fromString(ref.substring(prefix.length()).trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private UUID uuidText(Map<String, Object> source, String key) {
        try {
            String value = text(source, key);
            return hasText(value) ? UUID.fromString(value) : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private Object nestedValue(Map<String, Object> source, String parent, String child) {
        Object value = source.get(parent);
        if (value instanceof Map<?, ?> map) {
            return map.get(child);
        }
        return null;
    }

    private String firstText(Map<String, Object> source, String... keys) {
        for (String key : keys) {
            String value = text(source, key);
            if (hasText(value)) {
                return value;
            }
        }
        return null;
    }

    private String text(Map<String, Object> source, String key) {
        return source == null ? null : AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(source.get(key));
    }

    private List<String> stringList(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof Iterable<?> iterable) {
            List<String> result = new ArrayList<>();
            for (Object item : iterable) {
                String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(item);
                if (hasText(text)) {
                    result.add(AgentRuntimeRedactor.redactText(text.trim()));
                }
            }
            return result;
        }
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        if (!hasText(text)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(text, STRING_LIST_TYPE)
                    .stream()
                    .filter(this::hasText)
                    .map(AgentRuntimeRedactor::redactText)
                    .toList();
        } catch (JsonProcessingException ignored) {
            return List.of(AgentRuntimeRedactor.redactText(text.trim()));
        }
    }

    private Map<String, Object> parseMap(Object value) {
        if (value == null) {
            return Map.of();
        }
        if (value instanceof Json json) {
            return parseMap(json.asString());
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, item) -> {
                if (key != null) {
                    result.put(key.toString(), item);
                }
            });
            return AgentRuntimeRedactor.redactNullableMap(result);
        }
        return parseMap(String.valueOf(value));
    }

    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) {
            return Map.of();
        }
        try {
            return AgentRuntimeRedactor.redactNullableMap(objectMapper.readValue(json, MAP_TYPE));
        } catch (JsonProcessingException ignored) {
            return Map.of();
        }
    }

    private boolean truthy(Object value) {
        return value instanceof Boolean bool && bool
                || value instanceof String text && Boolean.parseBoolean(text.trim());
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (hasText(value)) {
                return AgentRuntimeRedactor.redactText(value.trim());
            }
        }
        return "";
    }

    private Instant firstInstant(Instant... values) {
        if (values == null) {
            return Instant.EPOCH;
        }
        for (Instant value : values) {
            if (value != null) {
                return value;
            }
        }
        return Instant.EPOCH;
    }

    private Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private long longValue(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private String safe(String value) {
        return value == null ? "" : AgentRuntimeRedactor.redactText(value);
    }

    private String safeLabel(String value) {
        return hasText(value) ? value : "NO_GATE";
    }

    private String stringValue(UUID value) {
        return value == null ? "" : value.toString();
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
