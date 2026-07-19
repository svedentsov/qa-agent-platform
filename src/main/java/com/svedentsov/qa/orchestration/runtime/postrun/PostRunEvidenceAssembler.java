package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;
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
public class PostRunEvidenceAssembler {

    private final PostRunReviewProperties properties;

    public PostRunEvidenceAssembler(PostRunReviewProperties properties) {
        this.properties = properties == null ? new PostRunReviewProperties() : properties;
    }

    public PostRunEvidencePackage assemble(CompletedRunEvidence trajectory, PostRunReviewRequest request) {
        if (trajectory == null || trajectory.trajectoryId() == null) {
            throw new IllegalArgumentException("Нужна сохраненная trajectory для сборки post-run evidence");
        }
        List<Map<String, Object>> trace = trajectory.trace();
        List<String> traceEvents = trace.stream()
                .map(this::eventName)
                .toList();
        List<String> artifactRefs = artifactRefs(trace);
        List<PostRunReviewSignal> signals = signals(trajectory, trace, request);
        PostRunEvidenceProvenance provenance = provenance(trajectory, trace, request);
        Map<String, Object> summary = summary(trajectory, request, traceEvents, artifactRefs, signals, provenance);
        return new PostRunEvidencePackage(
                trajectory.trajectoryId(),
                request == null ? trajectory.sourceTaskId() : firstNonNull(request.sourceTaskId(), trajectory.sourceTaskId()),
                request == null ? null : trimToNull(request.source()),
                trimToNull(trajectory.status()),
                trajectory.containsError(),
                ImprovementContractValues.safeText(trajectory.finalEvent()),
                trajectory.eventCount(),
                trimToNull(trajectory.interactionMode()),
                request == null ? null : trimToNull(request.runtimeModeId()),
                request == null ? null : trimToNull(request.runtimeModeFingerprint()),
                traceEvents,
                artifactRefs,
                signals,
                summary,
                provenance
        );
    }

    public String evidenceSummary(PostRunEvidencePackage evidence) {
        if (evidence == null) {
            return "";
        }
        String summary = "trajectory=%s status=%s provenance=%s learningEligible=%s containsError=%s events=%d runtimeMode=%s runtimeModeFingerprint=%s signals=%s finalEvent=%s"
                .formatted(
                        evidence.trajectoryId(),
                        empty(evidence.status()),
                        evidence.provenance(),
                        evidence.provenance().productionLearningEligible(),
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
            CompletedRunEvidence trajectory,
            List<Map<String, Object>> trace,
            PostRunReviewRequest request
    ) {
        Set<PostRunReviewSignal> signals = new LinkedHashSet<>();
        if (trajectory.containsError() || !successful(trajectory.status())) {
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
            CompletedRunEvidence trajectory,
            PostRunReviewRequest request,
            List<String> traceEvents,
            List<String> artifactRefs,
            List<PostRunReviewSignal> signals,
            PostRunEvidenceProvenance provenance
    ) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("trajectoryId", trajectory.trajectoryId().toString());
        summary.put("sourceTaskId", firstNonNull(request == null ? null : request.sourceTaskId(), trajectory.sourceTaskId()));
        summary.put("source", request == null ? "" : empty(request.source()));
        summary.put("status", empty(trajectory.status()));
        summary.put("containsError", trajectory.containsError());
        summary.put("eventCount", trajectory.eventCount());
        summary.put("finalEvent", ImprovementContractValues.safeText(trajectory.finalEvent()));
        summary.put("interactionMode", empty(trajectory.interactionMode()));
        String runtimeModeId = request == null ? null : request.runtimeModeId();
        String runtimeModeFingerprint = request == null ? null : request.runtimeModeFingerprint();
        summary.put("runtimeModeId", known(runtimeModeId));
        summary.put("runtimeModeKnown", hasText(runtimeModeId));
        summary.put("runtimeModeFingerprint", known(runtimeModeFingerprint));
        summary.put("runtimeModeFingerprintKnown", hasText(runtimeModeFingerprint));
        summary.put("traceEvents", traceEvents);
        summary.put("artifactRefs", artifactRefs);
        summary.put("signals", signals.stream().map(Enum::name).toList());
        summary.put("provenance", provenance.name());
        summary.put("productionLearningEligible", provenance.productionLearningEligible());
        return ImprovementContractValues.redactedMap(summary);
    }

    private PostRunEvidenceProvenance provenance(
            CompletedRunEvidence trajectory,
            List<Map<String, Object>> trace,
            PostRunReviewRequest request
    ) {
        if (!trajectory.integrityVerified()) {
            return PostRunEvidenceProvenance.INCOMPLETE;
        }
        if (trajectory.eventCount() <= 0
                || trajectory.eventCount() != trace.size()
                || trace.stream().map(this::eventName).anyMatch(event -> !hasText(event))) {
            return PostRunEvidenceProvenance.INCOMPLETE;
        }
        String raw = empty(trajectory.executionProvenance()).trim();
        PostRunEvidenceProvenance parsed;
        try {
            parsed = PostRunEvidenceProvenance.valueOf(raw);
        } catch (IllegalArgumentException ignored) {
            return PostRunEvidenceProvenance.INCOMPLETE;
        }
        if (parsed == PostRunEvidenceProvenance.REAL
                && (!trajectory.productionLearningEligible()
                || !successful(trajectory.status()))) {
            return PostRunEvidenceProvenance.INCOMPLETE;
        }
        return parsed;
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
        String value = ImprovementContractValues.safeText(String.valueOf(raw));
        if (hasText(value)) {
            refs.add(value);
        }
    }

    private String eventName(Map<String, Object> event) {
        if (event == null || event.isEmpty()) {
            return "";
        }
        Object value = firstNonNull(event.get("event"), event.get("type"), event.get("name"));
        return value == null ? "" : ImprovementContractValues.safeText(String.valueOf(value));
    }

    private String combinedText(CompletedRunEvidence trajectory, List<Map<String, Object>> trace) {
        StringBuilder builder = new StringBuilder();
        append(builder, trajectory.status());
        append(builder, trajectory.finalEvent());
        if (trace != null) {
            trace.forEach(event -> append(builder, ImprovementContractValues.redactedMap(event).toString()));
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
