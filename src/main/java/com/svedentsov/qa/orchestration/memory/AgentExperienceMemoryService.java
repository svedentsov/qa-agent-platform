package com.svedentsov.qa.orchestration.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Experience Memory Service, используемый в контуре памяти опыта агентов.
 */
@Service
@RequiredArgsConstructor
public class AgentExperienceMemoryService {

    private static final int MAX_RETRIEVAL_SCAN = 500;

    private final AgentExperienceRecordRepository recordRepository;
    private final AgentExperienceAuditEventRepository auditRepository;
    private final AgentExperienceFeedbackRepository feedbackRepository;
    private final AgentRuntimeTrajectoryRepository trajectoryRepository;
    private final AgentRuntimeTrajectoryService trajectoryService;
    private final AgentExperienceSafetyChecker safetyChecker;
    private final AgentExperienceConfidenceScorer confidenceScorer;
    private final R2dbcEntityTemplate entityTemplate;
    private final AgentExperienceMemoryProperties properties;
    private final AgentExperienceMemoryMetrics metrics;
    private final ObjectMapper objectMapper;

    public Mono<AgentExperienceMemoryDiagnostics> diagnostics() {
        Map<String, Mono<Long>> counts = new LinkedHashMap<>();
        for (ExperienceStatus status : ExperienceStatus.values()) {
            counts.put(status.name(), recordRepository.countByStatus(status.name()).defaultIfEmpty(0L));
        }
        return Flux.fromIterable(counts.entrySet())
                .flatMap(entry -> entry.getValue().map(count -> Map.entry(entry.getKey(), count)))
                .collectMap(Map.Entry::getKey, Map.Entry::getValue)
                .zipWith(recordRepository.count().defaultIfEmpty(0L))
                .map(tuple -> new AgentExperienceMemoryDiagnostics(
                        properties.isEnabled(),
                        properties.isExtractionEnabled(),
                        properties.isRetrievalEnabled(),
                        properties.isCuratorEnabled(),
                        tuple.getT1(),
                        tuple.getT2(),
                        Instant.now()
                ));
    }

    public Flux<AgentExperienceRecord> list(ExperienceStatus status, int limit) {
        ensureEnabled();
        int safeLimit = Math.max(1, Math.min(limit, 200));
        Flux<AgentExperienceRecord> records = status == null
                ? recordRepository.findAllByOrderByUpdatedAtDesc()
                : recordRepository.findByStatusOrderByUpdatedAtDesc(status.name());
        return records.take(safeLimit);
    }

    public Mono<AgentExperienceRecord> get(UUID recordId) {
        ensureEnabled();
        if (recordId == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "recordId is required"));
        }
        return recordRepository.findById(recordId)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Experience record not found: " + recordId)));
    }

    public Mono<AgentExperienceRecord> create(AgentExperienceCreateRequest request) {
        ensureEnabled();
        AgentExperienceCreateRequest validated = validate(request);
        AgentExperienceSafetyChecker.SafetyResult safety = safetyChecker.check(validated);
        AgentExperienceConfidenceScorer.Confidence confidence = confidenceScorer.score(validated, safety);
        ExperienceStatus status = effectiveStatus(validated, safety, confidence);
        Instant now = Instant.now();
        AgentExperienceRecord record = new AgentExperienceRecord();
        record.setId(UUID.randomUUID());
        record.setType(validated.type().name());
        record.setStatus(status.name());
        record.setTitle(redact(validated.title()));
        record.setSummary(redact(validated.summary()));
        record.setLesson(redact(validated.lesson()));
        record.setApplicabilityJson(AgentExperienceJson.toStringListJson(validated.applicability(), objectMapper));
        record.setConstraintsJson(AgentExperienceJson.toStringListJson(validated.constraints(), objectMapper));
        record.setScopeJson(AgentExperienceJson.toObjectJson(scope(validated), objectMapper));
        record.setEvidenceJson(AgentExperienceJson.toObjectJson(evidence(validated), objectMapper));
        record.setConfidenceJson(AgentExperienceJson.toObjectJson(confidence.toMap(), objectMapper));
        record.setTagsJson(AgentExperienceJson.toStringListJson(validated.tags(), objectMapper));
        Map<String, Object> metadata = new LinkedHashMap<>(validated.metadata());
        metadata.put("safety", Map.of(
                "safe", safety.safe(),
                "blockers", safety.blockers(),
                "warnings", safety.warnings()
        ));
        record.setMetadataJson(AgentExperienceJson.toObjectJson(metadata, objectMapper));
        record.setTenantId(trimToNull(validated.tenantId()));
        record.setProjectId(trimToNull(validated.projectId()));
        record.setRepository(trimToNull(validated.repository()));
        record.setDomain(trimToNull(validated.domain()));
        record.setGlobalScope(validated.globalScope());
        record.setConfidenceOverall(confidence.overall());
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        record.setExpiresAt(validated.expiresAt() == null
                ? now.plus(properties.getDefaultTtlDays(), ChronoUnit.DAYS)
                : validated.expiresAt());
        return entityTemplate.insert(AgentExperienceRecord.class).using(record)
                .flatMap(saved -> audit(saved.getId(), "record_created", "agent-experience-memory", "", Map.of(
                                "status", saved.getStatus(),
                                "confidence", saved.getConfidenceOverall()
                        ))
                        .thenReturn(saved))
                .doOnNext(saved -> {
                    metrics.recordCreated(type(saved), status(saved));
                    if (!safety.safe()) {
                        metrics.safetyBlocked(safety.blockers().isEmpty() ? "unknown" : safety.blockers().get(0));
                    }
                });
    }

    public Mono<AgentExperienceRecord> extractFromTrajectory(UUID trajectoryId) {
        ensureEnabled();
        if (!properties.isExtractionEnabled()) {
            return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Experience extraction is disabled"));
        }
        if (trajectoryId == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "trajectoryId is required"));
        }
        return trajectoryRepository.findById(trajectoryId)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Trajectory not found: " + trajectoryId)))
                .flatMap(trajectory -> create(fromTrajectory(trajectory)));
    }

    public Mono<AgentExperienceRecord> activate(UUID recordId, String actor, String reason) {
        return transition(recordId, ExperienceStatus.ACTIVE, actor, reason);
    }

    public Mono<AgentExperienceRecord> reject(UUID recordId, String actor, String reason) {
        return transition(recordId, ExperienceStatus.REJECTED, actor, reason);
    }

    public Mono<AgentExperienceRecord> archive(UUID recordId, String actor, String reason) {
        return transition(recordId, ExperienceStatus.ARCHIVED, actor, reason);
    }

    public Mono<AgentExperienceRecord> markStale(UUID recordId, String actor, String reason) {
        return transition(recordId, ExperienceStatus.STALE, actor, reason);
    }

    public Mono<AgentExperienceRetrieveResponse> retrieve(AgentExperienceRetrieveRequest request) {
        ensureEnabled();
        if (!properties.isRetrievalEnabled()) {
            return Mono.just(new AgentExperienceRetrieveResponse(List.of(), 0, List.of(Map.of("reason", "retrieval_disabled"))));
        }
        AgentExperienceRetrieveRequest safeRequest = request == null
                ? new AgentExperienceRetrieveRequest(null, null, null, null, null, null, "", null, null, false)
                : request;
        int limit = Math.max(1, Math.min(
                safeRequest.limit() == null ? properties.getMaxRetrievalRecords() : safeRequest.limit(),
                20
        ));
        double minConfidence = safeRequest.minConfidence() == null
                ? properties.getActiveConfidenceThreshold()
                : safeRequest.minConfidence();
        Flux<AgentExperienceRecord> source = Boolean.TRUE.equals(safeRequest.includeDraft())
                ? recordRepository.findAllByOrderByUpdatedAtDesc()
                : recordRepository.findByStatusOrderByUpdatedAtDesc(ExperienceStatus.ACTIVE.name());
        return source.take(MAX_RETRIEVAL_SCAN)
                .collectList()
                .map(records -> retrieveFrom(records, safeRequest, limit, minConfidence))
                .flatMap(response -> recordRuntimeUsage(response, safeRequest)
                        .thenReturn(response))
                .doOnNext(response -> metrics.retrieval(response.records().size()));
    }

    public Mono<AgentExperienceFeedback> feedback(UUID recordId, UUID taskId, ExperienceFeedbackRating rating, String comment, String actor) {
        ensureEnabled();
        if (recordId == null || rating == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "recordId and rating are required"));
        }
        return get(recordId).flatMap(record -> {
            AgentExperienceFeedback feedback = new AgentExperienceFeedback();
            feedback.setId(UUID.randomUUID());
            feedback.setRecordId(recordId);
            feedback.setTaskId(taskId);
            feedback.setRating(rating.name());
            feedback.setComment(redact(comment));
            feedback.setActor(redact(actor));
            feedback.setCreatedAt(Instant.now());
            return entityTemplate.insert(AgentExperienceFeedback.class).using(feedback)
                    .flatMap(saved -> audit(recordId, "feedback_recorded", actor, comment, Map.of("rating", rating.name()))
                            .thenReturn(saved))
                    .doOnNext(saved -> metrics.feedback(rating));
        });
    }

    public Flux<AgentExperienceAuditEvent> events(UUID recordId, int limit) {
        ensureEnabled();
        return auditRepository.findByRecordIdOrderByCreatedAtDesc(recordId)
                .take(Math.max(1, Math.min(limit, 200)));
    }

    public Mono<Map<String, Object>> runCurator(String actor) {
        ensureEnabled();
        if (!properties.isCuratorEnabled()) {
            return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Experience memory curator is disabled"));
        }
        Instant now = Instant.now();
        return recordRepository.findAllByOrderByUpdatedAtDesc()
                .collectList()
                .flatMap(records -> {
                    CuratorPlan plan = curatorPlan(records, now);
                    return Flux.fromIterable(plan.mutations())
                            .concatMap(mutation -> applyCuratorMutation(mutation, actor, now))
                            .then(Mono.just(Map.of(
                                    "markedStale", plan.markedStale(),
                                    "markedDuplicates", plan.markedDuplicates(),
                                    "markedContradicted", plan.markedContradicted(),
                                    "skillPromotionCandidates", plan.skillPromotionCandidates(),
                                    "checkedAt", now.toString()
                            )));
                });
    }

    private Mono<AgentExperienceRecord> applyCuratorMutation(CuratorMutation mutation, String actor, Instant now) {
        AgentExperienceRecord record = mutation.record();
        if (mutation.nextStatus() != null) {
            record.setStatus(mutation.nextStatus().name());
        }
        if (!mutation.metadataPatch().isEmpty()) {
            Map<String, Object> metadata = new LinkedHashMap<>(AgentExperienceJson.parseObject(record.getMetadataJson(), objectMapper));
            Map<String, Object> curator = new LinkedHashMap<>();
            Object existing = metadata.get("curator");
            if (existing instanceof Map<?, ?> map) {
                map.forEach((key, value) -> curator.put(String.valueOf(key), value));
            }
            curator.putAll(mutation.metadataPatch());
            metadata.put("curator", curator);
            record.setMetadataJson(AgentExperienceJson.toObjectJson(metadata, objectMapper));
        }
        record.setUpdatedAt(now);
        return recordRepository.save(record)
                .flatMap(saved -> audit(saved.getId(), mutation.eventType(), actor, mutation.reason(), mutation.details())
                        .thenReturn(saved));
    }

    private CuratorPlan curatorPlan(List<AgentExperienceRecord> records, Instant now) {
        Map<UUID, CuratorMutation> mutations = new LinkedHashMap<>();
        long markedStale = 0;
        long markedDuplicates = 0;
        long markedContradicted = 0;
        long skillPromotionCandidates = 0;
        Set<UUID> contradictionParticipants = new LinkedHashSet<>();

        List<AgentExperienceRecord> reviewable = records.stream()
                .filter(record -> record != null && record.getId() != null)
                .filter(record -> !terminalStatus(record))
                .toList();

        for (AgentExperienceRecord record : reviewable) {
            if (ExperienceStatus.ACTIVE.name().equals(record.getStatus())
                    && record.getExpiresAt() != null
                    && record.getExpiresAt().isBefore(now)) {
                mutations.putIfAbsent(record.getId(), new CuratorMutation(
                        record,
                        ExperienceStatus.STALE,
                        "record_marked_stale_by_curator",
                        "expired",
                        Map.of("expiresAt", record.getExpiresAt().toString()),
                        Map.of("staleReason", "expired")
                ));
                markedStale++;
            }
        }

        for (int leftIndex = 0; leftIndex < reviewable.size(); leftIndex++) {
            AgentExperienceRecord left = reviewable.get(leftIndex);
            if (mutations.containsKey(left.getId()) && mutations.get(left.getId()).nextStatus() == ExperienceStatus.CONTRADICTED) {
                continue;
            }
            for (int rightIndex = leftIndex + 1; rightIndex < reviewable.size(); rightIndex++) {
                AgentExperienceRecord right = reviewable.get(rightIndex);
                if (!sameScope(left, right)) {
                    continue;
                }
                double similarity = similarity(left, right);
                boolean artifactOverlap = artifactRefs(left).stream().anyMatch(artifactRefs(right)::contains);
                if (contradicts(left, right, similarity, artifactOverlap)) {
                    contradictionParticipants.add(left.getId());
                    contradictionParticipants.add(right.getId());
                    AgentExperienceRecord target = weaker(left, right);
                    if (!mutations.containsKey(target.getId())
                            || mutations.get(target.getId()).nextStatus() != ExperienceStatus.CONTRADICTED) {
                        mutations.put(target.getId(), new CuratorMutation(
                                target,
                                ExperienceStatus.CONTRADICTED,
                                "record_contradiction_detected_by_curator",
                                "contradiction_detected",
                                Map.of(
                                        "conflictingRecordId", stronger(left, right).getId().toString(),
                                        "similarity", similarity,
                                        "artifactOverlap", artifactOverlap
                                ),
                                Map.of("contradictionRecordId", stronger(left, right).getId().toString())
                        ));
                        markedContradicted++;
                    }
                    continue;
                }
                if (duplicates(left, right, similarity, artifactOverlap)) {
                    AgentExperienceRecord target = weaker(left, right);
                    if (!mutations.containsKey(target.getId())) {
                        mutations.put(target.getId(), new CuratorMutation(
                                target,
                                ExperienceStatus.STALE,
                                "record_duplicate_detected_by_curator",
                                "duplicate_detected",
                                Map.of(
                                        "canonicalRecordId", stronger(left, right).getId().toString(),
                                        "similarity", similarity,
                                        "artifactOverlap", artifactOverlap
                                ),
                                Map.of("duplicateOf", stronger(left, right).getId().toString())
                        ));
                        markedDuplicates++;
                    }
                }
            }
        }

        for (AgentExperienceRecord record : reviewable) {
            if (mutations.containsKey(record.getId())) {
                continue;
            }
            if (contradictionParticipants.contains(record.getId())) {
                continue;
            }
            if (skillPromotionCandidate(record)) {
                mutations.put(record.getId(), new CuratorMutation(
                        record,
                        null,
                        "skill_promotion_candidate_detected_by_curator",
                        "skill_promotion_candidate",
                        Map.of(
                                "type", nullToValue(record.getType(), ""),
                                "confidence", record.getConfidenceOverall()
                        ),
                        Map.of("skillPromotionCandidate", true)
                ));
                skillPromotionCandidates++;
            }
        }

        return new CuratorPlan(List.copyOf(mutations.values()), markedStale, markedDuplicates, markedContradicted, skillPromotionCandidates);
    }

    private boolean terminalStatus(AgentExperienceRecord record) {
        String status = nullToValue(record.getStatus(), "");
        return ExperienceStatus.ARCHIVED.name().equals(status)
                || ExperienceStatus.REJECTED.name().equals(status)
                || ExperienceStatus.STALE.name().equals(status)
                || ExperienceStatus.CONTRADICTED.name().equals(status);
    }

    private boolean sameScope(AgentExperienceRecord left, AgentExperienceRecord right) {
        if (hasText(left.getProjectId()) && hasText(right.getProjectId())
                && !left.getProjectId().equalsIgnoreCase(right.getProjectId())) {
            return false;
        }
        if (hasText(left.getRepository()) && hasText(right.getRepository())
                && !left.getRepository().equalsIgnoreCase(right.getRepository())) {
            return false;
        }
        if (hasText(left.getDomain()) && hasText(right.getDomain())
                && !left.getDomain().equalsIgnoreCase(right.getDomain())) {
            return false;
        }
        return hasText(left.getProjectId()) && hasText(right.getProjectId())
                || hasText(left.getRepository()) && hasText(right.getRepository())
                || hasText(left.getDomain()) && hasText(right.getDomain())
                || left.isGlobalScope()
                || right.isGlobalScope();
    }

    private boolean duplicates(AgentExperienceRecord left, AgentExperienceRecord right, double similarity, boolean artifactOverlap) {
        if (!nullToValue(left.getType(), "").equals(nullToValue(right.getType(), ""))) {
            return false;
        }
        return similarity >= 0.72d || artifactOverlap && similarity >= 0.55d;
    }

    private boolean contradicts(AgentExperienceRecord left, AgentExperienceRecord right, double similarity, boolean artifactOverlap) {
        if (!incompatibleTypes(left, right)) {
            return false;
        }
        return similarity >= 0.42d || artifactOverlap;
    }

    private boolean incompatibleTypes(AgentExperienceRecord left, AgentExperienceRecord right) {
        String leftType = nullToValue(left.getType(), "");
        String rightType = nullToValue(right.getType(), "");
        return ExperienceType.SUCCESS_PATTERN.name().equals(leftType)
                && (ExperienceType.FAILURE_LESSON.name().equals(rightType) || ExperienceType.RISK_OBSERVATION.name().equals(rightType))
                || ExperienceType.SUCCESS_PATTERN.name().equals(rightType)
                && (ExperienceType.FAILURE_LESSON.name().equals(leftType) || ExperienceType.RISK_OBSERVATION.name().equals(leftType));
    }

    private boolean skillPromotionCandidate(AgentExperienceRecord record) {
        if (!ExperienceStatus.ACTIVE.name().equals(record.getStatus())) {
            return false;
        }
        if (record.getConfidenceOverall() < properties.getActiveConfidenceThreshold()) {
            return false;
        }
        Map<String, Object> metadata = AgentExperienceJson.parseObject(record.getMetadataJson(), objectMapper);
        Object curator = metadata.get("curator");
        if (curator instanceof Map<?, ?> map && Boolean.TRUE.equals(map.get("skillPromotionCandidate"))) {
            return false;
        }
        String type = nullToValue(record.getType(), "");
        if (!ExperienceType.SUCCESS_PATTERN.name().equals(type)
                && !ExperienceType.TESTING_HEURISTIC.name().equals(type)
                && !ExperienceType.DEBUGGING_CLUE.name().equals(type)) {
            return false;
        }
        String text = normalize(textFor(record));
        return containsAny(text, "step", "check", "verify", "workflow", "procedure", "reuse", "heuristic", "test");
    }

    private double similarity(AgentExperienceRecord left, AgentExperienceRecord right) {
        Set<String> leftTerms = terms(normalize(textFor(left)));
        Set<String> rightTerms = terms(normalize(textFor(right)));
        if (leftTerms.isEmpty() || rightTerms.isEmpty()) {
            return 0.0d;
        }
        Set<String> intersection = new LinkedHashSet<>(leftTerms);
        intersection.retainAll(rightTerms);
        Set<String> union = new LinkedHashSet<>(leftTerms);
        union.addAll(rightTerms);
        return union.isEmpty() ? 0.0d : (double) intersection.size() / union.size();
    }

    private AgentExperienceRecord weaker(AgentExperienceRecord left, AgentExperienceRecord right) {
        if (left.getConfidenceOverall() == right.getConfidenceOverall()) {
            Instant leftUpdated = left.getUpdatedAt() == null ? Instant.EPOCH : left.getUpdatedAt();
            Instant rightUpdated = right.getUpdatedAt() == null ? Instant.EPOCH : right.getUpdatedAt();
            return leftUpdated.isBefore(rightUpdated) ? left : right;
        }
        return left.getConfidenceOverall() < right.getConfidenceOverall() ? left : right;
    }

    private AgentExperienceRecord stronger(AgentExperienceRecord left, AgentExperienceRecord right) {
        AgentExperienceRecord weaker = weaker(left, right);
        return weaker.getId().equals(left.getId()) ? right : left;
    }

    private List<String> artifactRefs(AgentExperienceRecord record) {
        Map<String, Object> evidence = AgentExperienceJson.parseObject(record.getEvidenceJson(), objectMapper);
        return stringList(evidence.get("artifactRefs"));
    }

    private String textFor(AgentExperienceRecord record) {
        return String.join(" ",
                nullToValue(record.getTitle(), ""),
                nullToValue(record.getSummary(), ""),
                nullToValue(record.getLesson(), ""),
                nullToValue(record.getApplicabilityJson(), ""),
                nullToValue(record.getTagsJson(), "")
        );
    }

    private Mono<AgentExperienceRecord> transition(UUID recordId, ExperienceStatus target, String actor, String reason) {
        ensureEnabled();
        return get(recordId).flatMap(record -> {
            if (target == ExperienceStatus.ACTIVE) {
                validateActivation(record);
            }
            record.setStatus(target.name());
            record.setUpdatedAt(Instant.now());
            return recordRepository.save(record)
                    .flatMap(saved -> audit(
                                    saved.getId(),
                                    "record_" + target.name().toLowerCase(Locale.ROOT),
                                    actor,
                                    reason,
                                    Map.of("status", target.name())
                            )
                            .thenReturn(saved));
        });
    }

    private void validateActivation(AgentExperienceRecord record) {
        if (record.getConfidenceOverall() < properties.getActiveConfidenceThreshold()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Confidence is below activation threshold");
        }
        Map<String, Object> evidence = AgentExperienceJson.parseObject(record.getEvidenceJson(), objectMapper);
        Object refs = evidence.get("artifactRefs");
        if (!(refs instanceof List<?> list) || list.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Active record requires evidence refs");
        }
        Map<String, Object> metadata = AgentExperienceJson.parseObject(record.getMetadataJson(), objectMapper);
        Object safety = metadata.get("safety");
        if (safety instanceof Map<?, ?> safetyMap && Boolean.FALSE.equals(safetyMap.get("safe"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Activation blocked by safety gate");
        }
    }

    private AgentExperienceRetrieveResponse retrieveFrom(
            List<AgentExperienceRecord> records,
            AgentExperienceRetrieveRequest request,
            int limit,
            double minConfidence
    ) {
        List<Map<String, Object>> omitted = new ArrayList<>();
        List<AgentExperienceRetrievedRecord> selected = records.stream()
                .filter(record -> scopeMatches(record, request))
                .map(record -> score(record, request))
                .peek(scored -> {
                    if (scored.record().getConfidenceOverall() < minConfidence) {
                        omitted.add(Map.of("recordId", scored.record().getId().toString(), "reason", "low_confidence"));
                    }
                })
                .filter(scored -> scored.record().getConfidenceOverall() >= minConfidence)
                .filter(scored -> scored.relevance() > 0.05d)
                .sorted(Comparator.comparingDouble(ScoredRecord::combinedScore).reversed())
                .limit(limit)
                .map(ScoredRecord::toRetrieved)
                .toList();
        int tokenEstimate = selected.stream()
                .mapToInt(record -> (record.summary().length() + record.lesson().length()) / 4 + 24)
                .sum();
        return new AgentExperienceRetrieveResponse(selected, tokenEstimate, omitted);
    }

    private Mono<Void> recordRuntimeUsage(AgentExperienceRetrieveResponse response, AgentExperienceRetrieveRequest request) {
        if (response == null || response.records().isEmpty()) {
            return Mono.empty();
        }
        AgentExperienceRetrieveRequest safeRequest = request == null
                ? new AgentExperienceRetrieveRequest(null, null, null, null, null, null, "", null, null, false)
                : request;
        return Flux.fromIterable(response.records())
                .concatMap(record -> audit(
                        record.recordId(),
                        "record_retrieved_in_runtime",
                        "agent-runtime",
                        "",
                        Map.of(
                                "runtimeModeId", nullToValue(safeRequest.runtimeMode(), ""),
                                "tenantId", nullToValue(safeRequest.tenantId(), ""),
                                "projectId", nullToValue(safeRequest.projectId(), ""),
                                "domain", nullToValue(safeRequest.domain(), ""),
                                "relevance", record.relevance(),
                                "confidence", record.confidence(),
                                "reasons", record.reasons(),
                                "citations", record.citations()
                        )
                ))
                .then();
    }

    private ScoredRecord score(AgentExperienceRecord record, AgentExperienceRetrieveRequest request) {
        List<String> reasons = new ArrayList<>();
        double relevance = 0.10d;
        String query = normalize(request.query());
        Set<String> queryTerms = terms(query);
        String haystack = normalize(String.join(" ",
                record.getTitle(),
                record.getSummary(),
                record.getLesson(),
                record.getDomain(),
                record.getTagsJson()
        ));
        if (!queryTerms.isEmpty()) {
            long matches = queryTerms.stream().filter(haystack::contains).count();
            relevance += Math.min(0.45d, matches * 0.08d);
            if (matches > 0) {
                reasons.add("query_overlap");
            }
        }
        if (hasText(request.domain()) && request.domain().equalsIgnoreCase(record.getDomain())) {
            relevance += 0.20d;
            reasons.add("same_domain");
        }
        if (hasText(request.projectId()) && request.projectId().equalsIgnoreCase(record.getProjectId())) {
            relevance += 0.15d;
            reasons.add("same_project");
        }
        Map<String, Object> scope = AgentExperienceJson.parseObject(record.getScopeJson(), objectMapper);
        List<String> runtimeModes = stringList(scope.get("runtimeModes"));
        if (hasText(request.runtimeMode()) && runtimeModes.stream().anyMatch(mode -> mode.equalsIgnoreCase(request.runtimeMode()))) {
            relevance += 0.10d;
            reasons.add("same_runtime_mode");
        }
        return new ScoredRecord(record, Math.min(1.0d, relevance), reasons);
    }

    private boolean scopeMatches(AgentExperienceRecord record, AgentExperienceRetrieveRequest request) {
        if (record == null) {
            return false;
        }
        if (record.isGlobalScope()) {
            return true;
        }
        if (hasText(record.getTenantId()) && hasText(request.tenantId()) && !record.getTenantId().equalsIgnoreCase(request.tenantId())) {
            return false;
        }
        if (hasText(record.getProjectId()) && hasText(request.projectId()) && !record.getProjectId().equalsIgnoreCase(request.projectId())) {
            return false;
        }
        return true;
    }

    private AgentExperienceCreateRequest fromTrajectory(AgentRuntimeTrajectory trajectory) {
        Map<String, Object> eval = trajectoryService.parseEvalSummary(trajectory);
        List<Map<String, Object>> trace = trajectoryService.parseTrace(trajectory);
        String finalEvent = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                trajectory.getFinalEvent(),
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(eval.get("status")),
                trajectory.getStatus()
        );
        ExperienceType type = trajectory.isContainsError() ? ExperienceType.FAILURE_LESSON : ExperienceType.SUCCESS_PATTERN;
        String title = trajectory.isContainsError()
                ? "Failure lesson from trajectory " + shortId(trajectory.getId())
                : "Success pattern from trajectory " + shortId(trajectory.getId());
        String excerpt = AgentRuntimeRedactor.redactText("status=%s final=%s events=%s".formatted(
                trajectory.getStatus(),
                finalEvent,
                trajectory.getEventCount()
        ));
        return new AgentExperienceCreateRequest(
                type,
                trajectory.isContainsError() ? ExperienceStatus.REVIEW_REQUIRED : ExperienceStatus.DRAFT,
                title,
                trajectory.isContainsError()
                        ? "Runtime trajectory ended with an error signal and should be reviewed before reuse."
                        : "Runtime trajectory completed with reusable execution evidence.",
                trajectory.isContainsError()
                        ? "Check this failure pattern before repeating a similar workflow."
                        : "Reuse this approach only within the same scope and with supporting evidence.",
                List.of(nullToValue(trajectory.getInteractionMode(), "agent-runtime")),
                List.of("Use as evidence context only", "Does not change permissions or policy"),
                null,
                null,
                "qa-agent-platform",
                "agent-runtime",
                List.of(),
                List.of(nullToValue(trajectory.getInteractionMode(), "AGENT")),
                false,
                trajectory.getId(),
                trajectory.getTaskId(),
                trajectory.getSessionId(),
                List.of("trajectory:" + trajectory.getId()),
                List.of(),
                List.of(),
                excerpt,
                List.of("runtime", trajectory.isContainsError() ? "failure" : "success"),
                Map.of(
                        "eventCount", trajectory.getEventCount(),
                        "containsError", trajectory.isContainsError(),
                        "traceEvents", trace.size()
                ),
                trajectory.getCreatedAt() == null ? Instant.now() : trajectory.getCreatedAt(),
                null
        );
    }

    private AgentExperienceCreateRequest validate(AgentExperienceCreateRequest request) {
        if (request == null || request.type() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "type is required");
        }
        if (!hasText(request.title()) || !hasText(request.summary()) || !hasText(request.lesson())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title, summary and lesson are required");
        }
        if (request.globalScope() && properties.isReviewRequiredForGlobal() && request.status() == ExperienceStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Global memory requires review before activation");
        }
        return request;
    }

    private ExperienceStatus effectiveStatus(
            AgentExperienceCreateRequest request,
            AgentExperienceSafetyChecker.SafetyResult safety,
            AgentExperienceConfidenceScorer.Confidence confidence
    ) {
        if (!safety.safe()) {
            return ExperienceStatus.REVIEW_REQUIRED;
        }
        if (request.globalScope() && properties.isReviewRequiredForGlobal()) {
            return ExperienceStatus.REVIEW_REQUIRED;
        }
        if (confidence.overall() < properties.getActiveConfidenceThreshold() && request.status() == ExperienceStatus.ACTIVE) {
            return ExperienceStatus.REVIEW_REQUIRED;
        }
        return request.status() == null ? ExperienceStatus.DRAFT : request.status();
    }

    private Map<String, Object> scope(AgentExperienceCreateRequest request) {
        return Map.of(
                "tenantId", nullToValue(request.tenantId(), ""),
                "projectId", nullToValue(request.projectId(), ""),
                "repository", nullToValue(request.repository(), ""),
                "domain", nullToValue(request.domain(), ""),
                "agentIds", request.agentIds(),
                "runtimeModes", request.runtimeModes(),
                "global", request.globalScope()
        );
    }

    private Map<String, Object> evidence(AgentExperienceCreateRequest request) {
        return Map.of(
                "sourceTrajectoryId", request.sourceTrajectoryId() == null ? "" : request.sourceTrajectoryId().toString(),
                "sourceTaskId", request.sourceTaskId() == null ? "" : request.sourceTaskId().toString(),
                "sourceSessionId", request.sourceSessionId() == null ? "" : request.sourceSessionId().toString(),
                "artifactRefs", request.artifactRefs(),
                "codeRefs", request.codeRefs(),
                "testRefs", request.testRefs(),
                "redactedExcerpt", redact(request.redactedExcerpt()),
                "observedAt", (request.observedAt() == null ? Instant.now() : request.observedAt()).toString()
        );
    }

    private Mono<AgentExperienceAuditEvent> audit(UUID recordId, String eventType, String actor, String reason, Map<String, Object> details) {
        AgentExperienceAuditEvent event = new AgentExperienceAuditEvent();
        event.setId(UUID.randomUUID());
        event.setRecordId(recordId);
        event.setEventType(eventType);
        event.setActor(redact(actor));
        event.setReason(redact(reason));
        event.setDetailsJson(AgentExperienceJson.toObjectJson(details, objectMapper));
        event.setCreatedAt(Instant.now());
        return entityTemplate.insert(AgentExperienceAuditEvent.class).using(event);
    }

    private ExperienceType type(AgentExperienceRecord record) {
        try {
            return ExperienceType.valueOf(record.getType());
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return ExperienceType.PROJECT_FACT;
        }
    }

    private ExperienceStatus status(AgentExperienceRecord record) {
        try {
            return ExperienceStatus.valueOf(record.getStatus());
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return ExperienceStatus.DRAFT;
        }
    }

    private String shortId(UUID id) {
        return id == null ? "unknown" : id.toString().substring(0, 8);
    }

    private List<String> stringList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }

    private Set<String> terms(String text) {
        if (!hasText(text)) {
            return Set.of();
        }
        String[] parts = text.split("[^a-zа-я0-9_-]+");
        Set<String> result = new LinkedHashSet<>();
        for (String part : parts) {
            if (part.length() >= 3) {
                result.add(part);
            }
        }
        return result;
    }

    private String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String redact(String value) {
        String normalized = trimToNull(value);
        return normalized == null ? "" : AgentRuntimeRedactor.redactText(normalized);
    }

    private String nullToValue(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private boolean containsAny(String text, String... needles) {
        if (!hasText(text)) {
            return false;
        }
        for (String needle : needles) {
            if (text.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private void ensureEnabled() {
        if (!properties.isEnabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Experience memory is disabled");
        }
    }

    /**
     * Хранит компактный набор данных Curator Plan, передаваемый внутри контура памяти опыта агентов.
     */
    private record CuratorPlan(
            List<CuratorMutation> mutations,
            long markedStale,
            long markedDuplicates,
            long markedContradicted,
            long skillPromotionCandidates
    ) {
    }

    /**
     * Хранит компактный набор данных Curator Mutation, передаваемый внутри контура памяти опыта агентов.
     */
    private record CuratorMutation(
            AgentExperienceRecord record,
            ExperienceStatus nextStatus,
            String eventType,
            String reason,
            Map<String, Object> details,
            Map<String, Object> metadataPatch
    ) {
    }

    /**
     * Хранит компактный набор данных Scored Record, передаваемый внутри контура памяти опыта агентов.
     */
    private record ScoredRecord(AgentExperienceRecord record, double relevance, List<String> reasons) {
        double combinedScore() {
            return relevance * 0.55d + record.getConfidenceOverall() * 0.45d;
        }

        AgentExperienceRetrievedRecord toRetrieved() {
            return new AgentExperienceRetrievedRecord(
                    record.getId(),
                    record.getTitle(),
                    record.getSummary(),
                    record.getLesson(),
                    record.getConfidenceOverall(),
                    relevance,
                    citations(record),
                    reasons
            );
        }

        private List<String> citations(AgentExperienceRecord record) {
            List<String> result = new ArrayList<>();
            Map<String, Object> evidence = AgentExperienceJson.parseObject(record.getEvidenceJson(), new ObjectMapper());
            Object refs = evidence.get("artifactRefs");
            if (refs instanceof List<?> list) {
                list.stream().map(String::valueOf).forEach(result::add);
            }
            if (result.isEmpty()) {
                result.add("experience:" + record.getId());
            }
            return result;
        }
    }
}
