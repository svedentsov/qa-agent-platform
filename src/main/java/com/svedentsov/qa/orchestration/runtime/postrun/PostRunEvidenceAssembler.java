package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Описывает вложенный компонент Post Run Evidence Assembler, используемый в контуре post-run анализа agent runtime.
 */
@Service
@RequiredArgsConstructor
public class PostRunEvidenceAssembler {

    private final AgentRuntimeTrajectoryService trajectoryService;
    private final PostRunReviewProperties properties;

    public PostRunEvidencePackage assemble(AgentRuntimeTrajectory trajectory, PostRunReviewRequest request) {
        if (trajectory == null || trajectory.getId() == null) {
            throw new IllegalArgumentException("Нужна сохраненная trajectory для сборки post-run evidence");
        }
        List<Map<String, Object>> trace = trajectoryService.parseTrace(trajectory);
        List<String> traceEvents = trace.stream()
                .map(this::eventName)
                .filter(this::hasText)
                .distinct()
                .limit(80)
                .toList();
        List<String> artifactRefs = artifactRefs(trace);
        List<PostRunReviewSignal> signals = signals(trajectory, trace, request);
        Map<String, Object> summary = summary(trajectory, request, traceEvents, artifactRefs, signals);
        return new PostRunEvidencePackage(
                trajectory.getId(),
                request == null ? trajectory.getTaskId() : firstNonNull(request.sourceTaskId(), trajectory.getTaskId()),
                request == null ? null : trimToNull(request.source()),
                trimToNull(trajectory.getStatus()),
                trajectory.isContainsError(),
                AgentRuntimeRedactor.redactText(trajectory.getFinalEvent()),
                trajectory.getEventCount(),
                trimToNull(trajectory.getInteractionMode()),
                request == null ? null : trimToNull(request.runtimeModeId()),
                request == null ? null : trimToNull(request.runtimeModeFingerprint()),
                traceEvents,
                artifactRefs,
                signals,
                summary
        );
    }

    public String evidenceSummary(PostRunEvidencePackage evidence) {
        if (evidence == null) {
            return "";
        }
        String summary = "trajectory=%s status=%s containsError=%s events=%d runtimeMode=%s runtimeModeFingerprint=%s signals=%s finalEvent=%s"
                .formatted(
                        evidence.trajectoryId(),
                        empty(evidence.status()),
                        evidence.containsError(),
                        evidence.eventCount(),
                        known(evidence.runtimeModeId()),
                        known(evidence.runtimeModeFingerprint()),
                        evidence.signals(),
                        empty(evidence.finalEvent())
                );
        int maxChars = Math.max(256, properties.getMaxEvidenceChars());
        return summary.length() <= maxChars ? summary : summary.substring(0, maxChars);
    }

    private List<PostRunReviewSignal> signals(
            AgentRuntimeTrajectory trajectory,
            List<Map<String, Object>> trace,
            PostRunReviewRequest request
    ) {
        Set<PostRunReviewSignal> signals = new LinkedHashSet<>();
        if (trajectory.isContainsError() || !successful(trajectory.getStatus())) {
            signals.add(PostRunReviewSignal.FAILED_TRAJECTORY);
        }
        String combined = combinedText(trajectory, trace);
        if (combined.contains("DENIED_BY_MODE")) {
            signals.add(PostRunReviewSignal.DENIED_BY_MODE);
        }
        if (containsAny(combined, "TOOL_FAILURE", "CAPABILITY_FAILURE", "AGENT_RUNTIME_FAILED", "WORKFLOW_FAILED")) {
            signals.add(PostRunReviewSignal.TOOL_FAILURE);
        }
        if (containsAny(combined, "APPROVAL_RESUME", "APPROVAL_RESULT_REENTERED", "RUNTIME_CHECKPOINT_RESUMED")) {
            signals.add(PostRunReviewSignal.APPROVAL_RESUME);
        }
        if (combined.contains("MEMORY_PROPOSE")) {
            signals.add(PostRunReviewSignal.MEMORY_PROPOSED);
        }
        if (combined.contains("SKILL_UPDATE_PROPOSE")) {
            signals.add(PostRunReviewSignal.SKILL_UPDATE_PROPOSED);
        }
        if (containsAny(combined, "NEGATIVE_FEEDBACK", "NOT_HELPFUL")) {
            signals.add(PostRunReviewSignal.NEGATIVE_FEEDBACK);
        }
        if (request != null && containsAny(empty(request.source()).toUpperCase(Locale.ROOT), "TASK_BOARD")
                && containsAny(combined, "BLOCKED")) {
            signals.add(PostRunReviewSignal.TASK_BLOCKED);
        }
        return new ArrayList<>(signals);
    }

    private Map<String, Object> summary(
            AgentRuntimeTrajectory trajectory,
            PostRunReviewRequest request,
            List<String> traceEvents,
            List<String> artifactRefs,
            List<PostRunReviewSignal> signals
    ) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("trajectoryId", trajectory.getId().toString());
        summary.put("sourceTaskId", firstNonNull(request == null ? null : request.sourceTaskId(), trajectory.getTaskId()));
        summary.put("source", request == null ? "" : empty(request.source()));
        summary.put("status", empty(trajectory.getStatus()));
        summary.put("containsError", trajectory.isContainsError());
        summary.put("eventCount", trajectory.getEventCount());
        summary.put("finalEvent", AgentRuntimeRedactor.redactText(trajectory.getFinalEvent()));
        summary.put("interactionMode", empty(trajectory.getInteractionMode()));
        String runtimeModeId = request == null ? null : request.runtimeModeId();
        String runtimeModeFingerprint = request == null ? null : request.runtimeModeFingerprint();
        summary.put("runtimeModeId", known(runtimeModeId));
        summary.put("runtimeModeKnown", hasText(runtimeModeId));
        summary.put("runtimeModeFingerprint", known(runtimeModeFingerprint));
        summary.put("runtimeModeFingerprintKnown", hasText(runtimeModeFingerprint));
        summary.put("traceEvents", traceEvents);
        summary.put("artifactRefs", artifactRefs);
        summary.put("signals", signals.stream().map(Enum::name).toList());
        return AgentRuntimeRedactor.redactMap(summary);
    }

    private List<String> artifactRefs(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return List.of();
        }
        Set<String> refs = new LinkedHashSet<>();
        for (Map<String, Object> event : trace) {
            collectArtifactRefs(refs, event == null ? null : event.get("artifactId"));
            collectArtifactRefs(refs, event == null ? null : event.get("artifactIds"));
            collectArtifactRefs(refs, event == null ? null : event.get("artifactRef"));
            collectArtifactRefs(refs, event == null ? null : event.get("artifactRefs"));
            collectArtifactRefs(refs, event == null ? null : event.get("evidenceArtifactIds"));
            collectArtifactRefs(refs, event == null ? null : event.get("artifacts"));
        }
        return refs.stream().limit(50).toList();
    }

    @SuppressWarnings("unchecked")
    private void collectArtifactRefs(Set<String> refs, Object raw) {
        if (raw == null || refs == null) {
            return;
        }
        if (raw instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                collectArtifactRefs(refs, item);
            }
            return;
        }
        if (raw instanceof Map<?, ?> map) {
            Object id = map.get("id");
            Object ref = map.get("ref");
            collectArtifactRefs(refs, id == null ? ref : id);
            return;
        }
        String value = AgentRuntimeRedactor.redactText(String.valueOf(raw));
        if (hasText(value)) {
            refs.add(value);
        }
    }

    private String eventName(Map<String, Object> event) {
        if (event == null || event.isEmpty()) {
            return "";
        }
        Object value = firstNonNull(event.get("event"), event.get("type"), event.get("name"));
        return value == null ? "" : AgentRuntimeRedactor.redactText(String.valueOf(value));
    }

    private String combinedText(AgentRuntimeTrajectory trajectory, List<Map<String, Object>> trace) {
        StringBuilder builder = new StringBuilder();
        append(builder, trajectory.getStatus());
        append(builder, trajectory.getFinalEvent());
        if (trace != null) {
            trace.forEach(event -> append(builder, AgentRuntimeRedactor.redactMap(event).toString()));
        }
        return builder.toString().toUpperCase(Locale.ROOT);
    }

    private boolean successful(String status) {
        if (!hasText(status)) {
            return true;
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        return normalized.equals("COMPLETED") || normalized.equals("SUCCESS") || normalized.equals("SUCCEEDED");
    }

    private boolean containsAny(String text, String... needles) {
        if (text == null || text.isBlank() || needles == null) {
            return false;
        }
        for (String needle : needles) {
            if (needle != null && !needle.isBlank() && text.contains(needle.toUpperCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private void append(StringBuilder builder, String value) {
        if (hasText(value)) {
            builder.append(' ').append(value);
        }
    }

    @SafeVarargs
    private final <T> T firstNonNull(T... values) {
        if (values == null) {
            return null;
        }
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String trimToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private String empty(String value) {
        return value == null ? "" : value;
    }

    private String known(String value) {
        return hasText(value) ? value.trim() : "UNKNOWN";
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
