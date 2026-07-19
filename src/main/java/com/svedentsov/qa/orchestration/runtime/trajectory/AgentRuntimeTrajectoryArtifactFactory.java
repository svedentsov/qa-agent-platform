package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Формирует replay/eval артефакты для сохраненной runtime-траектории.
 */
final class AgentRuntimeTrajectoryArtifactFactory {

    AgentRuntimeTrajectoryArtifacts build(
            UUID sessionId,
            UUID userMessageId,
            UUID assistantMessageId,
            UUID taskId,
            InteractionMode interactionMode,
            String userContent,
            String assistantContent,
            List<Map<String, Object>> trace,
            AgentContextReferences contextReferences
    ) {
        TrajectorySummary summary = summarize(trace);
        Map<String, Object> verificationEvidence = verificationEvidence(trace, contextReferences);
        return new AgentRuntimeTrajectoryArtifacts(
                summary.status(),
                summary.finalEvent(),
                summary.containsError(),
                sha256(userContent),
                sha256(assistantContent),
                replayFixture(
                        sessionId,
                        userMessageId,
                        assistantMessageId,
                        taskId,
                        interactionMode,
                        userContent,
                        assistantContent,
                        trace,
                        summary,
                        contextReferences,
                        verificationEvidence
                ),
                evalSummary(summary, trace, contextReferences, verificationEvidence),
                verificationEvidence
        );
    }

    private TrajectorySummary summarize(List<Map<String, Object>> trace) {
        String finalEvent = null;
        boolean containsFailureSignal = false;
        boolean containsUnrecoverableFailure = false;
        boolean fallback = false;
        boolean pendingApproval = false;
        boolean recoverable = false;
        boolean finalAnswer = false;
        AgentRuntimeStatus explicitTerminalStatus = null;
        AgentRuntimeStatus explicitTerminalFailureStatus = null;
        for (Map<String, Object> event : trace) {
            String name = eventName(event);
            if (name != null) {
                finalEvent = name;
                String normalized = name.toLowerCase(Locale.ROOT);
                fallback = fallback || normalized.contains("fallback");
                recoverable = recoverable || normalized.contains("recoverable_checkpoint");
                finalAnswer = finalAnswer || normalized.contains("final");
            }
            boolean failureSignal = hasFailureSignal(name, event);
            containsFailureSignal = containsFailureSignal || failureSignal;
            containsUnrecoverableFailure = containsUnrecoverableFailure
                    || (failureSignal && !isRecoverableIntermediateFailure(name, event));
            pendingApproval = pendingApproval || hasPendingApprovalSignal(name, event);
            AgentRuntimeStatus eventRuntimeStatus = terminalRuntimeStatus(event);
            if (eventRuntimeStatus != null) {
                explicitTerminalStatus = eventRuntimeStatus;
                if (!eventRuntimeStatus.successful()) {
                    explicitTerminalFailureStatus = eventRuntimeStatus;
                }
            }
        }
        boolean recoveredIntermediateFailures = containsFailureSignal
                && !containsUnrecoverableFailure
                && explicitTerminalStatus == AgentRuntimeStatus.COMPLETED;
        // containsError is the unresolved terminal error flag. Recovered repair history remains
        // available in the redacted trace/native transcript without poisoning the final outcome.
        boolean containsError = containsUnrecoverableFailure
                || (containsFailureSignal && !recoveredIntermediateFailures);
        String status;
        if (explicitTerminalFailureStatus != null) {
            status = explicitTerminalFailureStatus.name();
        } else if (explicitTerminalStatus == AgentRuntimeStatus.COMPLETED && !containsUnrecoverableFailure) {
            status = explicitTerminalStatus.name();
        } else if (recoverable) {
            status = "RECOVERABLE_FAILURE";
        } else if (containsError) {
            status = "FAILED";
        } else if (explicitTerminalStatus != null) {
            status = explicitTerminalStatus.name();
        } else if (pendingApproval) {
            status = "PENDING_APPROVAL";
        } else if (fallback) {
            status = "FALLBACK";
        } else {
            status = "COMPLETED";
        }
        return new TrajectorySummary(status, finalEvent, containsError, fallback, pendingApproval, recoverable, finalAnswer);
    }

    /**
     * A planner repair is an internal retry checkpoint, not the terminal outcome of the turn.
     * It is considered recovered only when the trace later carries the authoritative COMPLETED
     * runtime status; otherwise its FAILURE observation remains an error signal.
     */
    private boolean isRecoverableIntermediateFailure(String eventName, Map<String, Object> event) {
        Map<String, Object> details = mapValue(event == null ? null : event.get("details"));
        Map<String, Object> nestedDetails = mapValue(details.get("details"));
        boolean plannerRepair = "runtime_planner_repair".equals(normalize(details.get("capabilityName")))
                || "planner_repair_committed".equals(normalize(eventName));
        return plannerRepair && (isTrue(details.get("repairable")) || isTrue(nestedDetails.get("repairable")));
    }

    private boolean isTrue(Object value) {
        return Boolean.TRUE.equals(value) || "true".equalsIgnoreCase(String.valueOf(value));
    }

    private AgentRuntimeStatus terminalRuntimeStatus(Map<String, Object> event) {
        if (event == null || event.isEmpty()) {
            return null;
        }
        Map<String, Object> details = mapValue(event.get("details"));
        Map<String, Object> nestedDetails = mapValue(details.get("details"));
        AgentRuntimeStatus status = runtimeStatus(event.get("runtimeStatus"));
        if (status == null) {
            status = runtimeStatus(details.get("runtimeStatus"));
        }
        if (status == null) {
            status = runtimeStatus(nestedDetails.get("runtimeStatus"));
        }
        return status != null && status.terminal() ? status : null;
    }

    private AgentRuntimeStatus runtimeStatus(Object value) {
        String normalized = stringValue(value);
        if (normalized == null || normalized.isBlank()) {
            return null;
        }
        try {
            return AgentRuntimeStatus.valueOf(normalized.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private boolean hasFailureSignal(String eventName, Map<String, Object> event) {
        String normalizedName = normalize(eventName);
        if (containsAny(normalizedName, "error", "failed", "failure")) {
            return true;
        }
        Map<String, Object> details = mapValue(event == null ? null : event.get("details"));
        Map<String, Object> nestedDetails = mapValue(details.get("details"));
        return isFailureStatus(event == null ? null : event.get("status"))
                || isFailureStatus(details.get("status"))
                || isFailureStatus(nestedDetails.get("status"))
                || hasErrorField(event)
                || hasErrorField(details)
                || hasErrorField(nestedDetails);
    }

    private boolean hasPendingApprovalSignal(String eventName, Map<String, Object> event) {
        String normalizedName = normalize(eventName);
        if (containsAny(normalizedName, "pending_approval", "approval_required")) {
            return true;
        }
        Map<String, Object> details = mapValue(event == null ? null : event.get("details"));
        Map<String, Object> nestedDetails = mapValue(details.get("details"));
        Map<String, Object> message = mapValue(details.get("message"));
        return isPendingApprovalStatus(event == null ? null : event.get("status"))
                || isPendingApprovalStatus(details.get("status"))
                || isPendingApprovalStatus(nestedDetails.get("status"))
                || "approval_required".equals(normalize(message.get("name")));
    }

    private boolean isFailureStatus(Object value) {
        String normalized = normalize(value);
        return "failure".equals(normalized) || "failed".equals(normalized) || "error".equals(normalized);
    }

    private boolean isPendingApprovalStatus(Object value) {
        String normalized = normalize(value);
        return "pending_approval".equals(normalized) || "approval_required".equals(normalized);
    }

    private boolean hasErrorField(Map<String, Object> values) {
        if (values == null || values.isEmpty()) {
            return false;
        }
        return values.containsKey("errorType") || values.containsKey("errorCode") || values.containsKey("errorMessage");
    }

    private boolean containsAny(String value, String... candidates) {
        if (value == null || value.isBlank()) {
            return false;
        }
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank() && value.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private String normalize(Object value) {
        String text = stringValue(value);
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
    }

    private AgentRuntimeTrajectoryReplayFixture replayFixture(
            UUID sessionId,
            UUID userMessageId,
            UUID assistantMessageId,
            UUID taskId,
            InteractionMode interactionMode,
            String userContent,
            String assistantContent,
            List<Map<String, Object>> trace,
            TrajectorySummary summary,
            AgentContextReferences contextReferences,
            Map<String, Object> verificationEvidence
    ) {
        return new AgentRuntimeTrajectoryReplayFixture(
                fixtureType(summary),
                true,
                stringValue(sessionId),
                stringValue(userMessageId),
                stringValue(assistantMessageId),
                stringValue(taskId),
                interactionMode == null ? null : interactionMode.name(),
                summary.status(),
                summary.status(),
                trace.stream().map(this::eventName).filter(eventName -> eventName != null).toList(),
                summary.finalEvent(),
                summary.finalEvent(),
                trace.size(),
                failureSignals(summary),
                regressionAssertions(summary, trace.size()),
                sha256(userContent),
                sha256(assistantContent),
                length(userContent),
                length(assistantContent),
                false,
                contextReferences.toTraceDetails(),
                contextReferences.referenceSetHash(),
                contextReferences.referenceCount(),
                false,
                verificationEvidence,
                "сырые промпты, контент, ответы, токены и секреты скрыты"
        );
    }

    private AgentRuntimeTrajectoryEvalSummary evalSummary(
            TrajectorySummary summary,
            List<Map<String, Object>> trace,
            AgentContextReferences contextReferences,
            Map<String, Object> verificationEvidence
    ) {
        return new AgentRuntimeTrajectoryEvalSummary(
                summary.status(),
                trace.size(),
                summary.finalEvent(),
                summary.containsError(),
                summary.fallback(),
                summary.pendingApproval(),
                summary.recoverable(),
                fixtureType(summary),
                true,
                failureFixture(summary),
                summary.finalAnswer(),
                contextReferences.referenceSetHash(),
                contextReferences.referenceCount(),
                false,
                verificationEvidence,
                stringValue(verificationEvidence.get("status")),
                stringValue(verificationEvidence.get("staleReason")),
                true
        );
    }

    private String fixtureType(TrajectorySummary summary) {
        if (summary == null) {
            return "unknown-turn";
        }
        if (summary.recoverable()) {
            return "recoverable-failure-turn";
        }
        if (isTerminalFailureStatus(summary.status())) {
            return "failed-turn";
        }
        if (summary.pendingApproval()) {
            return "pending-approval-turn";
        }
        if (summary.fallback()) {
            return "fallback-turn";
        }
        return "successful-turn";
    }

    private boolean failureFixture(TrajectorySummary summary) {
        return summary != null && (summary.recoverable() || isTerminalFailureStatus(summary.status()) || summary.containsError());
    }

    private boolean isTerminalFailureStatus(String status) {
        AgentRuntimeStatus runtimeStatus = runtimeStatus(status);
        return runtimeStatus != null && runtimeStatus.terminal() && !runtimeStatus.successful();
    }

    private Map<String, Object> failureSignals(TrajectorySummary summary) {
        return new AgentRuntimeTrajectoryFailureSignals(
                summary.containsError(),
                summary.fallback(),
                summary.pendingApproval(),
                summary.recoverable(),
                summary.finalAnswer()
        ).toMap();
    }

    private List<Map<String, Object>> regressionAssertions(TrajectorySummary summary, int eventCount) {
        return List.of(
                new AgentRuntimeTrajectoryRegressionAssertion("status", summary.status()).toMap(),
                new AgentRuntimeTrajectoryRegressionAssertion("finalEvent", summary.finalEvent()).toMap(),
                new AgentRuntimeTrajectoryRegressionAssertion("eventCount", eventCount).toMap(),
                new AgentRuntimeTrajectoryRegressionAssertion("contentStored", false).toMap(),
                new AgentRuntimeTrajectoryRegressionAssertion("redacted", true).toMap(),
                new AgentRuntimeTrajectoryRegressionAssertion("fixtureType", fixtureType(summary)).toMap()
        );
    }

    private String eventName(Map<String, Object> event) {
        Object value = event == null ? null : firstNonNull(event.get("event"), event.get("eventType"));
        String name = stringValue(value);
        name = name == null ? null : name.trim();
        return name == null || name.isBlank() ? null : name;
    }

    private Map<String, Object> verificationEvidence(
            List<Map<String, Object>> trace,
            AgentContextReferences contextReferences
    ) {
        Map<String, Object> fallback = AgentRuntimeTrajectoryVerificationEvidenceDetails
                .notRun(contextReferences)
                .toMap();
        if (trace == null || trace.isEmpty()) {
            return fallback;
        }
        for (Map<String, Object> event : trace) {
            Map<String, Object> details = mapValue(event.get("details"));
            Map<String, Object> nestedEvidence = mapValue(details.get(AgentTurnContextBuilder.VERIFICATION_EVIDENCE_KEY));
            if (!nestedEvidence.isEmpty()) {
                return safeEvidence(nestedEvidence, contextReferences);
            }
            if (details.containsKey("verificationEvidenceStatus")
                    || details.containsKey("verificationEvidenceId")
                    || details.containsKey("verificationEvidenceStaleReason")) {
                return AgentRuntimeTrajectoryVerificationEvidenceDetails
                        .fromReferenceFields(details, contextReferences)
                        .toMap();
            }
        }
        return fallback;
    }

    private Map<String, Object> safeEvidence(Map<String, Object> evidence, AgentContextReferences contextReferences) {
        return AgentRuntimeTrajectoryVerificationEvidenceDetails
                .fromEvidence(evidence, contextReferences)
                .toMap();
    }

    private Map<String, Object> mapValue(Object value) {
        if (!(value instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        return AgentRuntimeImmutableMaps.copyStringKeys(raw);
    }

    private String sha256(String value) {
        if (value == null) {
            return null;
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(digest.length * 2);
            for (byte item : digest) {
                builder.append(String.format("%02x", item));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }

    private int length(String value) {
        return value == null ? 0 : value.length();
    }

    private String stringValue(UUID value) {
        return value == null ? null : value.toString();
    }

    private String stringValue(Object value) {
        return AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
    }

    private Object firstNonNull(Object first, Object second) {
        return first != null ? first : second;
    }

    /**
     * Хранит компактный набор данных Agent Runtime Trajectory Artifacts, передаваемый внутри контура сохранения траекторий agent runtime.
     */
    record AgentRuntimeTrajectoryArtifacts(
            String status,
            String finalEvent,
            boolean containsError,
            String userContentHash,
            String assistantContentHash,
            AgentRuntimeTrajectoryReplayFixture replayFixture,
            AgentRuntimeTrajectoryEvalSummary evalSummary,
            Map<String, Object> verificationEvidence
    ) {
    }

    /**
     * Хранит компактный набор данных Trajectory Summary, передаваемый внутри контура сохранения траекторий agent runtime.
     */
    private record TrajectorySummary(
            String status,
            String finalEvent,
            boolean containsError,
            boolean fallback,
            boolean pendingApproval,
            boolean recoverable,
            boolean finalAnswer
    ) {
    }
}
