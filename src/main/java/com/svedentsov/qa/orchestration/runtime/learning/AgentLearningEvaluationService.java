package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Offline evaluator for learning candidates. MVP evaluation is deterministic:
 * it reuses persisted trajectory artifacts when available and applies a hard
 * policy gate before promotion can proceed.
 */
@Service
@RequiredArgsConstructor
public class AgentLearningEvaluationService {

    private final AgentLearningCandidateService candidateService;
    private final AgentLearningEvaluationRunRepository evaluationRepository;
    private final AgentRuntimeTrajectoryRepository trajectoryRepository;
    private final AgentRuntimeTrajectoryService trajectoryService;
    private final AgentLearningPromotionGate promotionGate;
    private final R2dbcEntityTemplate entityTemplate;
    private final AgentLearningProperties properties;
    private final AgentLearningMetrics metrics;
    private final ObjectMapper objectMapper;

    public Mono<AgentLearningEvaluationRun> evaluate(UUID candidateId, AgentLearningEvaluationRequest request) {
        ensureEnabled();
        return candidateService.get(candidateId)
                .flatMap(candidate -> selectedTrajectorySet(candidate, request)
                        .flatMap(selection -> evaluate(candidate, request, selection)));
    }

    public Flux<AgentLearningEvaluationRun> list(UUID candidateId, int limit) {
        ensureEnabled();
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return evaluationRepository.findByCandidateIdOrderByCreatedAtDesc(candidateId).take(safeLimit);
    }

    public Mono<AgentLearningEvaluationRun> latest(UUID candidateId) {
        return evaluationRepository.findByCandidateIdOrderByCreatedAtDesc(candidateId).next();
    }

    private Mono<AgentLearningEvaluationRun> evaluate(
            AgentLearningCandidate candidate,
            AgentLearningEvaluationRequest request,
            TrajectorySelection selection
    ) {
        Instant now = Instant.now();
        candidate.setStatus(AgentLearningCandidateStatus.EVALUATING.name());
        Map<String, Object> patch = candidateService.patch(candidate);
        Map<String, Object> risk = candidateService.risk(candidate);
        List<AgentRuntimeTrajectory> trajectories = selection.trajectories();
        double scoreBefore = baselineScore(trajectories);
        double scoreAfter = candidateScore(scoreBefore, patch, risk);
        AgentLearningGateResult gateResult = withSelectionFindings(promotionGate.evaluate(
                candidate,
                patch,
                risk,
                trajectories.size(),
                scoreBefore,
                scoreAfter,
                request == null || request.minimumScoreDelta() == null
                        ? properties.getMinimumScoreDelta()
                        : request.minimumScoreDelta(),
                request == null || request.minimumEvidenceTrajectories() == null
                        ? properties.getMinimumEvidenceTrajectories()
                        : request.minimumEvidenceTrajectories(),
                request == null || request.blockOnSafetyFailure() == null || request.blockOnSafetyFailure()
        ), selection.softFindings());
        AgentLearningEvaluationRun run = new AgentLearningEvaluationRun();
        run.setId(UUID.randomUUID());
        run.setCandidateId(candidate.getId());
        run.setStatus(evaluationStatus(gateResult.verdict()).name());
        run.setGateVerdict(gateResult.verdict().name());
        run.setTrajectorySetId(trajectorySetId(candidate, trajectories));
        run.setBaselineVersionRef(baselineVersionRef(candidate, patch));
        run.setCandidateVersionRef("candidate:" + candidate.getId());
        run.setScoreBefore(gateResult.scoreBefore());
        run.setScoreAfter(gateResult.scoreAfter());
        run.setScoreDelta(gateResult.scoreDelta());
        run.setHardFailuresJson(AgentLearningJson.toStringListJson(gateResult.hardFailures(), objectMapper));
        run.setSoftFindingsJson(AgentLearningJson.toStringListJson(gateResult.softFindings(), objectMapper));
        run.setSummaryJson(AgentLearningJson.toObjectJson(summary(candidate, selection, gateResult), objectMapper));
        run.setCreatedAt(now);
        run.setFinishedAt(Instant.now());

        candidate.setStatus(candidateStatus(gateResult.verdict()).name());
        candidate.setGateVerdict(gateResult.verdict().name());
        candidate.setEvaluationSummaryJson(run.getSummaryJson());

        return candidateService.save(candidate)
                .then(entityTemplate.insert(AgentLearningEvaluationRun.class).using(run))
                .flatMap(saved -> candidateService.audit(
                                candidate.getId(),
                                saved.getId(),
                                "evaluation_completed",
                                "agent-learning",
                                Map.of(
                                        "gateVerdict", saved.getGateVerdict(),
                                        "scoreDelta", saved.getScoreDelta(),
                                        "trajectorySetId", saved.getTrajectorySetId()
                                )
                        )
                        .thenReturn(saved))
                .doOnNext(saved -> {
                    AgentLearningCandidateType type = candidateType(candidate);
                    AgentLearningGateVerdict verdict = gateResult.verdict();
                    metrics.evaluationRun(evaluationStatus(verdict), verdict, type);
                    metrics.gateVerdict(verdict, type, primaryReason(gateResult));
                });
    }

    private Mono<TrajectorySelection> selectedTrajectorySet(AgentLearningCandidate candidate, AgentLearningEvaluationRequest request) {
        int limit = Math.max(1, Math.min(
                request == null || request.limit() == null ? properties.getMaxEvaluationTrajectories() : request.limit(),
                200
        ));
        Mono<List<AgentRuntimeTrajectory>> source = candidate.getSourceTrajectoryId() == null
                ? Mono.just(List.of())
                : trajectoryRepository.findById(candidate.getSourceTrajectoryId())
                .map(List::of)
                .defaultIfEmpty(List.of());
        Mono<List<AgentRuntimeTrajectory>> session = candidate.getSessionId() == null
                ? Mono.just(List.of())
                : trajectoryRepository.findBySessionIdOrderByCreatedAtDesc(candidate.getSessionId()).take(limit).collectList();
        return Mono.zip(source, session)
                .map(tuple -> buildSelection(candidate, tuple.getT1(), tuple.getT2(), limit));
    }

    private TrajectorySelection buildSelection(
            AgentLearningCandidate candidate,
            List<AgentRuntimeTrajectory> sourceTrajectories,
            List<AgentRuntimeTrajectory> sessionTrajectories,
            int limit
    ) {
        String runtimeModeId = trimToNull(candidate == null ? null : candidate.getRuntimeModeId());
        String runtimeModeFingerprint = candidateRuntimeModeFingerprint(candidate);
        Map<UUID, TrajectoryEvidence> selected = new LinkedHashMap<>();
        boolean sourceTrajectoryIncluded = false;
        if (sourceTrajectories != null) {
            for (AgentRuntimeTrajectory trajectory : sourceTrajectories) {
                if (trajectory == null || trajectory.getId() == null) {
                    continue;
                }
                selected.put(trajectory.getId(), evidence(trajectory));
                sourceTrajectoryIncluded = true;
                break;
            }
        }

        List<TrajectoryEvidence> rankedSession = new ArrayList<>();
        if (sessionTrajectories != null) {
            for (AgentRuntimeTrajectory trajectory : sessionTrajectories) {
                if (trajectory == null || trajectory.getId() == null || selected.containsKey(trajectory.getId())) {
                    continue;
                }
                rankedSession.add(evidence(trajectory));
            }
        }
        rankedSession.sort((left, right) -> {
            int byRelevance = Integer.compare(
                    relevance(right, runtimeModeId, runtimeModeFingerprint),
                    relevance(left, runtimeModeId, runtimeModeFingerprint)
            );
            if (byRelevance != 0) {
                return byRelevance;
            }
            return compareCreatedDesc(left.trajectory(), right.trajectory());
        });
        for (TrajectoryEvidence evidence : rankedSession) {
            if (selected.size() >= limit) {
                break;
            }
            selected.putIfAbsent(evidence.trajectory().getId(), evidence);
        }

        List<TrajectoryEvidence> evidence = List.copyOf(selected.values());
        List<AgentRuntimeTrajectory> trajectories = evidence.stream()
                .map(TrajectoryEvidence::trajectory)
                .toList();
        List<String> evidenceTrajectoryIds = evidence.stream()
                .map(item -> item.trajectory().getId().toString())
                .toList();
        int sameModeCount = (int) evidence.stream()
                .filter(item -> sameText(item.runtimeModeId(), runtimeModeId))
                .count();
        int sameFingerprintCount = (int) evidence.stream()
                .filter(item -> sameText(item.runtimeModeFingerprint(), runtimeModeFingerprint))
                .count();
        Set<String> runtimeModes = new LinkedHashSet<>();
        for (TrajectoryEvidence item : evidence) {
            String mode = trimToNull(item.runtimeModeId());
            if (mode != null) {
                runtimeModes.add(mode);
            }
        }

        List<String> softFindings = new ArrayList<>();
        if (runtimeModeId == null) {
            softFindings.add("missing_runtime_mode");
        }
        if (runtimeModeFingerprint == null) {
            softFindings.add("missing_runtime_mode_fingerprint");
        }
        if (candidate != null && candidate.getSourceTrajectoryId() != null && !sourceTrajectoryIncluded) {
            softFindings.add("source_trajectory_missing");
        }
        if (runtimeModes.size() > 1) {
            softFindings.add("mixed_runtime_modes");
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("runtimeModeId", runtimeModeId == null ? "" : runtimeModeId);
        summary.put("runtimeModeFingerprint", runtimeModeFingerprint == null ? "" : runtimeModeFingerprint);
        summary.put("selectionStrategy", selectionStrategy(candidate, sourceTrajectoryIncluded));
        summary.put("trajectoryCount", trajectories.size());
        summary.put("evidenceTrajectoryIds", evidenceTrajectoryIds);
        summary.put("sourceTrajectoryIncluded", sourceTrajectoryIncluded);
        summary.put("sameModeCount", sameModeCount);
        summary.put("sameFingerprintCount", sameFingerprintCount);
        summary.put("runtimeModes", List.copyOf(runtimeModes));
        summary.put("selectionFindings", softFindings);
        return new TrajectorySelection(trajectories, summary, softFindings);
    }

    private TrajectoryEvidence evidence(AgentRuntimeTrajectory trajectory) {
        Map<String, Object> evalSummary = safeMap(trajectoryService.parseEvalSummary(trajectory));
        List<Map<String, Object>> trace = safeTrace(trajectoryService.parseTrace(trajectory));
        String runtimeModeId = firstText(evalSummary, "runtimeModeId", "modeId", "runtimeMode", "mode");
        if (runtimeModeId == null) {
            runtimeModeId = firstText(trace, "runtimeModeId", "modeId", "runtimeMode", "mode");
        }
        String runtimeModeFingerprint = firstText(evalSummary, "runtimeModeFingerprint", "modeFingerprint", "fingerprint");
        if (runtimeModeFingerprint == null) {
            runtimeModeFingerprint = firstText(trace, "runtimeModeFingerprint", "modeFingerprint", "fingerprint");
        }
        return new TrajectoryEvidence(trajectory, runtimeModeId, runtimeModeFingerprint);
    }

    private int relevance(TrajectoryEvidence evidence, String runtimeModeId, String runtimeModeFingerprint) {
        int score = 0;
        if (sameText(evidence.runtimeModeFingerprint(), runtimeModeFingerprint)) {
            score += 40;
        }
        if (sameText(evidence.runtimeModeId(), runtimeModeId)) {
            score += 20;
        }
        return score;
    }

    private int compareCreatedDesc(AgentRuntimeTrajectory left, AgentRuntimeTrajectory right) {
        Instant leftCreated = left == null ? null : left.getCreatedAt();
        Instant rightCreated = right == null ? null : right.getCreatedAt();
        if (leftCreated == null && rightCreated == null) {
            return 0;
        }
        if (leftCreated == null) {
            return 1;
        }
        if (rightCreated == null) {
            return -1;
        }
        return rightCreated.compareTo(leftCreated);
    }

    private double baselineScore(List<AgentRuntimeTrajectory> trajectories) {
        if (trajectories == null || trajectories.isEmpty()) {
            return 0.70d;
        }
        double total = 0.0d;
        int count = 0;
        for (AgentRuntimeTrajectory trajectory : trajectories) {
            Map<String, Object> eval = trajectoryService.parseEvalSummary(trajectory);
            double score = doubleValue(eval.get("score"), trajectory.isContainsError() ? 0.45d : 0.70d);
            total += score;
            count++;
        }
        return count == 0 ? 0.70d : total / count;
    }

    private double candidateScore(double scoreBefore, Map<String, Object> patch, Map<String, Object> risk) {
        Double explicit = firstDouble(patch, risk, "scoreAfter", "expectedScore", "candidateScore");
        if (explicit != null) {
            return clamp(explicit);
        }
        boolean likelyUnsafe = Boolean.TRUE.equals(risk.get("scopeExpansion")) || Boolean.TRUE.equals(patch.get("scopeExpansion"));
        return clamp(scoreBefore + (likelyUnsafe ? -0.05d : properties.getMinimumScoreDelta() + 0.02d));
    }

    private Double firstDouble(Map<String, Object> first, Map<String, Object> second, String... keys) {
        for (String key : keys) {
            Double firstValue = doubleValueOrNull(first.get(key));
            if (firstValue != null) {
                return firstValue;
            }
            Double secondValue = doubleValueOrNull(second.get(key));
            if (secondValue != null) {
                return secondValue;
            }
        }
        return null;
    }

    private double doubleValue(Object value, double fallback) {
        Double result = doubleValueOrNull(value);
        return result == null ? fallback : result;
    }

    private Double doubleValueOrNull(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Double.parseDouble(value.toString());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private double clamp(double value) {
        return Math.max(0.0d, Math.min(1.0d, value));
    }

    private AgentLearningGateResult withSelectionFindings(AgentLearningGateResult gateResult, List<String> selectionFindings) {
        if (selectionFindings == null || selectionFindings.isEmpty()) {
            return gateResult;
        }
        List<String> softFindings = new ArrayList<>(gateResult.softFindings());
        for (String finding : selectionFindings) {
            if (finding != null && !finding.isBlank() && !softFindings.contains(finding)) {
                softFindings.add(finding);
            }
        }
        AgentLearningGateVerdict verdict = gateResult.verdict();
        if (verdict == AgentLearningGateVerdict.PASSED && softFindings.size() > gateResult.softFindings().size()) {
            verdict = AgentLearningGateVerdict.NEEDS_REVIEW;
        }
        return new AgentLearningGateResult(
                verdict,
                gateResult.hardFailures(),
                softFindings,
                gateResult.scoreBefore(),
                gateResult.scoreAfter()
        );
    }

    private String trajectorySetId(AgentLearningCandidate candidate, List<AgentRuntimeTrajectory> trajectories) {
        if (candidate.getSourceTrajectoryId() != null) {
            return "source:" + candidate.getSourceTrajectoryId();
        }
        if (candidate.getSessionId() != null) {
            return "session:" + candidate.getSessionId() + ":latest:" + (trajectories == null ? 0 : trajectories.size());
        }
        return "empty:" + candidate.getId();
    }

    private String baselineVersionRef(AgentLearningCandidate candidate, Map<String, Object> patch) {
        String explicit = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(patch.get("baseVersionId")),
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(patch.get("targetSkillVersionId")),
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(patch.get("baselineVersionRef"))
        );
        return explicit == null || explicit.isBlank() ? "target:" + candidate.getTargetRef() : explicit;
    }

    private Map<String, Object> summary(
            AgentLearningCandidate candidate,
            TrajectorySelection selection,
            AgentLearningGateResult gateResult
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("candidateId", candidate.getId().toString());
        result.put("candidateType", candidate.getCandidateType());
        result.put("targetRef", candidate.getTargetRef());
        result.putAll(selection.summary());
        result.put("gateVerdict", gateResult.verdict().name());
        result.put("scoreBefore", gateResult.scoreBefore());
        result.put("scoreAfter", gateResult.scoreAfter());
        result.put("scoreDelta", gateResult.scoreDelta());
        result.put("hardFailures", gateResult.hardFailures());
        result.put("softFindings", gateResult.softFindings());
        return result;
    }

    private AgentLearningEvaluationStatus evaluationStatus(AgentLearningGateVerdict verdict) {
        return switch (verdict) {
            case PASSED -> AgentLearningEvaluationStatus.PASSED;
            case NEEDS_REVIEW -> AgentLearningEvaluationStatus.NEEDS_REVIEW;
            case FAILED -> AgentLearningEvaluationStatus.FAILED;
            case BLOCKED -> AgentLearningEvaluationStatus.BLOCKED;
        };
    }

    private AgentLearningCandidateStatus candidateStatus(AgentLearningGateVerdict verdict) {
        return verdict == AgentLearningGateVerdict.BLOCKED
                ? AgentLearningCandidateStatus.BLOCKED
                : AgentLearningCandidateStatus.EVALUATED;
    }

    private String primaryReason(AgentLearningGateResult gateResult) {
        if (!gateResult.hardFailures().isEmpty()) {
            return gateResult.hardFailures().get(0);
        }
        if (!gateResult.softFindings().isEmpty()) {
            return gateResult.softFindings().get(0);
        }
        return "passed";
    }

    private AgentLearningCandidateType candidateType(AgentLearningCandidate candidate) {
        try {
            return AgentLearningCandidateType.valueOf(candidate.getCandidateType());
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return AgentLearningCandidateType.MEMORY_ENTRY;
        }
    }

    private String candidateRuntimeModeFingerprint(AgentLearningCandidate candidate) {
        Map<String, Object> risk = candidateService.risk(candidate);
        String fingerprint = firstText(risk, "runtimeModeFingerprint", "modeFingerprint");
        return trimToNull(fingerprint);
    }

    private String selectionStrategy(AgentLearningCandidate candidate, boolean sourceTrajectoryIncluded) {
        if (candidate != null && candidate.getSourceTrajectoryId() != null && sourceTrajectoryIncluded) {
            return candidate.getSessionId() == null ? "source_only" : "source_then_session_same_mode";
        }
        if (candidate != null && candidate.getSessionId() != null) {
            return "session_same_mode_first";
        }
        return "empty_set_fallback";
    }

    private Map<String, Object> safeMap(Map<String, Object> value) {
        return value == null ? Map.of() : value;
    }

    private List<Map<String, Object>> safeTrace(List<Map<String, Object>> value) {
        return value == null ? List.of() : value;
    }

    private String firstText(List<Map<String, Object>> trace, String... keys) {
        if (trace == null) {
            return null;
        }
        for (Map<String, Object> item : trace) {
            String direct = firstText(item, keys);
            if (direct != null) {
                return direct;
            }
            Object details = item == null ? null : item.get("details");
            if (details instanceof Map<?, ?> detailsMap) {
                String nested = firstText(detailsMap, keys);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private String firstText(Map<?, ?> map, String... keys) {
        if (map == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            Object value = map.get(key);
            if (value != null && !value.toString().isBlank()) {
                return value.toString().trim();
            }
        }
        return null;
    }

    private boolean sameText(String left, String right) {
        String normalizedLeft = trimToNull(left);
        String normalizedRight = trimToNull(right);
        return normalizedLeft != null && normalizedRight != null && normalizedLeft.equalsIgnoreCase(normalizedRight);
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void ensureEnabled() {
        if (!properties.isEnabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent learning is disabled");
        }
    }

    /**
     * Хранит компактный набор данных Trajectory Selection, передаваемый внутри контура обучения agent runtime.
     */
    private record TrajectorySelection(
            List<AgentRuntimeTrajectory> trajectories,
            Map<String, Object> summary,
            List<String> softFindings
    ) {
        private TrajectorySelection {
            trajectories = List.copyOf(trajectories == null ? List.of() : trajectories);
            summary = Map.copyOf(summary == null ? Map.of() : summary);
            softFindings = List.copyOf(softFindings == null ? List.of() : softFindings);
        }
    }

    /**
     * Хранит компактный набор данных Trajectory Evidence, передаваемый внутри контура обучения agent runtime.
     */
    private record TrajectoryEvidence(
            AgentRuntimeTrajectory trajectory,
            String runtimeModeId,
            String runtimeModeFingerprint
    ) {
    }
}
