package com.svedentsov.qa.orchestration.runtime.learning;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Описывает вложенный компонент Agent Learning Diagnostics Service, используемый в контуре обучения agent runtime.
 */
@Service
@RequiredArgsConstructor
public class AgentLearningDiagnosticsService {

    private final AgentLearningCandidateRepository candidateRepository;
    private final AgentLearningEvaluationRunRepository evaluationRepository;
    private final AgentLearningCandidateEventRepository eventRepository;
    private final AgentLearningProperties properties;

    public Mono<AgentLearningDiagnosticsSnapshot> diagnostics() {
        return Mono.zip(
                candidateRepository.findAll().collectList(),
                evaluationRepository.findAll().collectList(),
                eventRepository.findAll().collectList()
        ).map(tuple -> snapshot(tuple.getT1(), tuple.getT2(), tuple.getT3()));
    }

    private AgentLearningDiagnosticsSnapshot snapshot(
            List<AgentLearningCandidate> candidates,
            List<AgentLearningEvaluationRun> evaluations,
            List<AgentLearningCandidateEvent> events
    ) {
        List<AgentLearningCandidate> safeCandidates = candidates == null ? List.of() : candidates;
        List<AgentLearningEvaluationRun> safeEvaluations = evaluations == null ? List.of() : evaluations;
        List<AgentLearningCandidateEvent> safeEvents = events == null ? List.of() : events;
        Map<String, Long> candidatesByStatus = countBy(safeCandidates, AgentLearningCandidate::getStatus);
        Map<String, Long> candidatesByType = countBy(safeCandidates, AgentLearningCandidate::getCandidateType);
        Map<String, Long> gateVerdicts = countBy(safeEvaluations, AgentLearningEvaluationRun::getGateVerdict);
        Map<String, Long> eventsByType = countBy(safeEvents, AgentLearningCandidateEvent::getEventType);
        return new AgentLearningDiagnosticsSnapshot(
                properties.isEnabled(),
                properties.isCandidatesEnabled(),
                properties.isEvaluationRequiredForPromotion(),
                properties.isCanaryEnabled(),
                properties.isAutoPromotionEnabled(),
                rolloutStage(),
                properties.getMaxEvaluationTrajectories(),
                properties.getMinimumEvidenceTrajectories(),
                properties.getMinimumScoreDelta(),
                candidatesByStatus,
                candidatesByType,
                gateVerdicts,
                eventsByType,
                killSwitches(),
                alerts(candidatesByStatus, gateVerdicts, eventsByType),
                Instant.now()
        );
    }

    private <T> Map<String, Long> countBy(List<T> values, java.util.function.Function<T, String> classifier) {
        Map<String, Long> result = new LinkedHashMap<>();
        if (values == null) {
            return result;
        }
        for (T value : values) {
            String key = normalize(classifier.apply(value));
            result.merge(key, 1L, Long::sum);
        }
        return Map.copyOf(result);
    }

    private String rolloutStage() {
        if (!properties.isEnabled()) {
            return "DISABLED";
        }
        if (!properties.isCandidatesEnabled()) {
            return "SHADOW_REVIEW";
        }
        if (properties.isCanaryEnabled()) {
            return "CANARY";
        }
        if (properties.isAutoPromotionEnabled()) {
            return "AUTO_PROMOTION";
        }
        return "MANUAL_PROMOTION";
    }

    private List<String> killSwitches() {
        List<String> switches = new ArrayList<>();
        if (!properties.isEnabled()) {
            switches.add("app.agent-learning.enabled=false");
        }
        if (!properties.isCandidatesEnabled()) {
            switches.add("app.agent-learning.candidates-enabled=false");
        }
        if (!properties.isCanaryEnabled()) {
            switches.add("app.agent-learning.canary-enabled=false");
        }
        if (!properties.isAutoPromotionEnabled()) {
            switches.add("app.agent-learning.auto-promotion-enabled=false");
        }
        return List.copyOf(switches);
    }

    private List<AgentLearningDiagnosticsSnapshot.Alert> alerts(
            Map<String, Long> candidatesByStatus,
            Map<String, Long> gateVerdicts,
            Map<String, Long> eventsByType
    ) {
        List<AgentLearningDiagnosticsSnapshot.Alert> alerts = new ArrayList<>();
        if (properties.isAutoPromotionEnabled()) {
            alerts.add(alert("auto_promotion_enabled", "warning", "Auto-promotion is enabled; production rollout must keep it disabled until separate approval."));
        }
        long blockedCandidates = candidatesByStatus.getOrDefault(AgentLearningCandidateStatus.BLOCKED.name(), 0L)
                + gateVerdicts.getOrDefault(AgentLearningGateVerdict.BLOCKED.name(), 0L);
        if (blockedCandidates > 0) {
            alerts.add(alert("blocked_candidates_present", "warning", "There are blocked candidates or blocked gate verdicts that require triage."));
        }
        if (eventsByType.getOrDefault("CANDIDATE_ROLLED_BACK", 0L) > 0) {
            alerts.add(alert("rollback_events_present", "critical", "Rollback events are present; verify incident notes and regression coverage."));
        }
        long promotedWithoutPassedGate = gateVerdicts.isEmpty()
                ? candidatesByStatus.getOrDefault(AgentLearningCandidateStatus.PROMOTED.name(), 0L)
                : 0L;
        if (promotedWithoutPassedGate > 0) {
            alerts.add(alert("promotion_without_evaluation_signal", "critical", "Promoted candidates exist while evaluation verdict distribution is empty."));
        }
        return List.copyOf(alerts);
    }

    private AgentLearningDiagnosticsSnapshot.Alert alert(String code, String severity, String message) {
        return new AgentLearningDiagnosticsSnapshot.Alert(code, severity, message);
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "UNKNOWN";
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }
}
