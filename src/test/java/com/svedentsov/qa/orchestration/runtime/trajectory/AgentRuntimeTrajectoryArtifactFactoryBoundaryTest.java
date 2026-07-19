package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeTrajectoryArtifactFactoryBoundaryTest {

    private final AgentRuntimeTrajectoryArtifactFactory factory = new AgentRuntimeTrajectoryArtifactFactory();

    @Test
    void scalarStatusErrorPendingAndContainerHelpersCoverEveryBoundary() {
        assertThat(bool("isTrue", new Class<?>[]{Object.class}, true)).isTrue();
        assertThat(bool("isTrue", new Class<?>[]{Object.class}, "TrUe")).isTrue();
        assertThat(bool("isTrue", new Class<?>[]{Object.class}, false)).isFalse();

        for (String failure : List.of("failure", "failed", "error")) {
            assertThat(bool("isFailureStatus", new Class<?>[]{Object.class}, failure)).isTrue();
        }
        assertThat(bool("isFailureStatus", new Class<?>[]{Object.class}, "success")).isFalse();
        assertThat(bool("isPendingApprovalStatus", new Class<?>[]{Object.class}, "pending_approval")).isTrue();
        assertThat(bool("isPendingApprovalStatus", new Class<?>[]{Object.class}, "approval_required")).isTrue();
        assertThat(bool("isPendingApprovalStatus", new Class<?>[]{Object.class}, "success")).isFalse();

        assertThat(bool("hasErrorField", new Class<?>[]{Map.class}, (Object) null)).isFalse();
        assertThat(bool("hasErrorField", new Class<?>[]{Map.class}, Map.of())).isFalse();
        assertThat(bool("hasErrorField", new Class<?>[]{Map.class}, Map.of("errorType", "x"))).isTrue();
        assertThat(bool("hasErrorField", new Class<?>[]{Map.class}, Map.of("errorCode", "x"))).isTrue();
        assertThat(bool("hasErrorField", new Class<?>[]{Map.class}, Map.of("errorMessage", "x"))).isTrue();

        assertThat(bool("containsAny", new Class<?>[]{String.class, String[].class},
                null, (Object) new String[]{"x"})).isFalse();
        assertThat(bool("containsAny", new Class<?>[]{String.class, String[].class},
                " ", (Object) new String[]{"x"})).isFalse();
        assertThat(bool("containsAny", new Class<?>[]{String.class, String[].class},
                "value", (Object) new String[]{null, " ", "alu"})).isTrue();
        assertThat(bool("containsAny", new Class<?>[]{String.class, String[].class},
                "value", (Object) new String[]{"missing"})).isFalse();

        assertThat(this.<String>invoke("normalize", new Class<?>[]{Object.class}, (Object) null)).isEmpty();
        assertThat(this.<Map<String, Object>>invoke("mapValue", new Class<?>[]{Object.class}, "bad")).isEmpty();
        Map<Object, Object> raw = new LinkedHashMap<>();
        raw.put(1, "ignored");
        raw.put("kept", "value");
        assertThat(this.<Map<String, Object>>invoke("mapValue", new Class<?>[]{Object.class}, raw))
                .containsEntry("kept", "value").containsEntry("1", "ignored");
        assertThat(this.<String>invoke("sha256", new Class<?>[]{String.class}, (Object) null)).isNull();
        assertThat(this.<String>invoke("sha256", new Class<?>[]{String.class}, "value")).hasSize(64);
        assertThat(this.<Integer>invoke("length", new Class<?>[]{String.class}, (Object) null)).isZero();
        assertThat(this.<Integer>invoke("length", new Class<?>[]{String.class}, "abc")).isEqualTo(3);
        assertThat(this.<String>invoke("stringValue", new Class<?>[]{UUID.class}, (Object) null)).isNull();
        UUID id = UUID.randomUUID();
        assertThat(this.<String>invoke("stringValue", new Class<?>[]{UUID.class}, id)).isEqualTo(id.toString());
        assertThat(this.<String>invoke(
                "firstNonNull", new Class<?>[]{Object.class, Object.class}, "first", "second"))
                .isEqualTo("first");
        assertThat(this.<String>invoke(
                "firstNonNull", new Class<?>[]{Object.class, Object.class}, null, "second"))
                .isEqualTo("second");
    }

    @Test
    void failureAndPendingSignalsExerciseNamesEveryNestedStatusAndEveryErrorField() {
        assertThat(failure("request_error", Map.of())).isTrue();
        assertThat(failure(null, Map.of("status", "failure"))).isTrue();
        assertThat(failure(null, Map.of("details", Map.of("status", "failed")))).isTrue();
        assertThat(failure(null, Map.of("details", Map.of("details", Map.of("status", "error"))))).isTrue();
        assertThat(failure(null, Map.of("errorType", "x"))).isTrue();
        assertThat(failure(null, Map.of("details", Map.of("errorCode", "x")))).isTrue();
        assertThat(failure(null, Map.of("details", Map.of("details", Map.of("errorMessage", "x"))))).isTrue();
        assertThat(failure(null, Map.of())).isFalse();

        assertThat(pending("pending_approval", Map.of())).isTrue();
        assertThat(pending("approval_required", Map.of())).isTrue();
        assertThat(pending(null, Map.of("status", "pending_approval"))).isTrue();
        assertThat(pending(null, Map.of("details", Map.of("status", "approval_required")))).isTrue();
        assertThat(pending(null, Map.of("details", Map.of("details", Map.of("status", "pending_approval"))))).isTrue();
        assertThat(pending(null, Map.of("details", Map.of("message", Map.of("name", "approval_required"))))).isTrue();
        assertThat(pending(null, Map.of())).isFalse();
    }

    @Test
    void terminalStatusAndSummaryExerciseEveryPrecedenceOutcomeAndRecoveredRepair() {
        assertThat(terminal(null)).isNull();
        assertThat(terminal(Map.of())).isNull();
        assertThat(terminal(Map.of("runtimeStatus", "completed"))).isEqualTo(AgentRuntimeStatus.COMPLETED);
        assertThat(terminal(Map.of("runtimeStatus", "pending_approval"))).isNull();
        assertThat(terminal(Map.of("details", Map.of("runtimeStatus", "timeout"))))
                .isEqualTo(AgentRuntimeStatus.TIMEOUT);
        assertThat(terminal(Map.of("details", Map.of("details", Map.of("runtimeStatus", "failed")))))
                .isEqualTo(AgentRuntimeStatus.FAILED);
        assertThat(terminal(Map.of("runtimeStatus", "unknown"))).isNull();

        assertSummary(List.of(), "COMPLETED", false);
        assertSummary(List.of(Map.of("event", "fallback_used")), "FALLBACK", false);
        assertSummary(List.of(Map.of("event", "approval_required")), "PENDING_APPROVAL", false);
        assertSummary(List.of(Map.of("event", "recoverable_checkpoint")), "RECOVERABLE_FAILURE", false);
        assertSummary(List.of(Map.of("event", "request_failed")), "FAILED", true);
        assertSummary(List.of(Map.of("details", Map.of("runtimeStatus", "TIMEOUT"))), "TIMEOUT", false);
        assertSummary(List.of(
                Map.of("event", "failed", "details", Map.of(
                        "capabilityName", "runtime_planner_repair", "repairable", true)),
                Map.of("event", "final", "runtimeStatus", "COMPLETED")), "COMPLETED", false);
        assertSummary(List.of(
                Map.of("event", "failed"),
                Map.of("runtimeStatus", "COMPLETED")), "FAILED", true);

        assertThat(bool("isRecoverableIntermediateFailure",
                new Class<?>[]{String.class, Map.class}, null, null)).isFalse();
        assertThat(bool("isRecoverableIntermediateFailure",
                new Class<?>[]{String.class, Map.class}, "planner_repair_committed",
                Map.of("details", Map.of("details", Map.of("repairable", "true"))))).isTrue();
    }

    @Test
    void eventNamesCoverPrimaryFallbackBlankAndNullEvents() {
        assertThat(this.<String>invoke("eventName", new Class<?>[]{Map.class}, (Object) null)).isNull();
        assertThat(this.<String>invoke("eventName", new Class<?>[]{Map.class}, Map.of("event", " primary ")))
                .isEqualTo("primary");
        assertThat(this.<String>invoke("eventName", new Class<?>[]{Map.class}, Map.of("eventType", " fallback ")))
                .isEqualTo("fallback");
        assertThat(this.<String>invoke("eventName", new Class<?>[]{Map.class}, Map.of("event", " "))).isNull();
    }

    @Test
    void fixtureFailureAndVerificationEvidenceCoverEveryFallbackAndReferenceShape() {
        Class<?> summaryType = nestedType("TrajectorySummary");
        assertThat(this.<String>invoke("fixtureType", new Class<?>[]{summaryType}, (Object) null))
                .isEqualTo("unknown-turn");
        assertThat(bool("failureFixture", new Class<?>[]{summaryType}, (Object) null)).isFalse();

        assertFixture(summaryType,
                List.of(Map.of("event", "recoverable_checkpoint")), "recoverable-failure-turn");
        assertFixture(summaryType,
                List.of(Map.of("runtimeStatus", "FAILED")), "failed-turn");
        assertFixture(summaryType,
                List.of(Map.of("event", "approval_required")), "pending-approval-turn");
        assertFixture(summaryType,
                List.of(Map.of("event", "fallback_used")), "fallback-turn");
        assertFixture(summaryType, List.of(), "successful-turn");
        assertThat(bool("isTerminalFailureStatus", new Class<?>[]{String.class}, (Object) null)).isFalse();
        assertThat(bool("isTerminalFailureStatus", new Class<?>[]{String.class}, "PENDING_APPROVAL")).isFalse();
        assertThat(bool("isTerminalFailureStatus", new Class<?>[]{String.class}, "COMPLETED")).isFalse();
        assertThat(bool("isTerminalFailureStatus", new Class<?>[]{String.class}, "TIMEOUT")).isTrue();

        AgentContextReferences references = AgentContextReferences.empty();
        assertThat(verification(null, references)).containsEntry("status", "NOT_RUN");
        assertThat(verification(List.of(), references)).containsEntry("status", "NOT_RUN");
        assertThat(verification(List.of(Map.of("details", Map.of())), references))
                .containsEntry("status", "NOT_RUN");
        assertThat(verification(List.of(Map.of("details", Map.of(
                AgentTurnContextBuilder.VERIFICATION_EVIDENCE_KEY,
                Map.of("evidenceId", "e-1", "status", "VERIFIED")))), references))
                .containsEntry("status", "VERIFIED");
        assertThat(verification(List.of(Map.of("details", Map.of(
                "verificationEvidenceId", "e-2",
                "verificationEvidenceStatus", "STALE",
                "verificationEvidenceStaleReason", "old"))), references))
                .containsEntry("status", "STALE");
    }

    private boolean failure(String name, Map<String, Object> event) {
        return invoke("hasFailureSignal", new Class<?>[]{String.class, Map.class}, name, event);
    }

    private boolean pending(String name, Map<String, Object> event) {
        return invoke("hasPendingApprovalSignal", new Class<?>[]{String.class, Map.class}, name, event);
    }

    private AgentRuntimeStatus terminal(Map<String, Object> event) {
        return invoke("terminalRuntimeStatus", new Class<?>[]{Map.class}, event);
    }

    private void assertSummary(List<Map<String, Object>> trace, String status, boolean containsError) {
        Object summary = invoke("summarize", new Class<?>[]{List.class}, trace);
        assertThat(accessor(summary, "status")).isEqualTo(status);
        assertThat(accessor(summary, "containsError")).isEqualTo(containsError);
    }

    private boolean bool(String method, Class<?>[] types, Object... arguments) {
        return invoke(method, types, arguments);
    }

    private Map<String, Object> verification(List<Map<String, Object>> trace,
                                             AgentContextReferences references) {
        return invoke("verificationEvidence",
                new Class<?>[]{List.class, AgentContextReferences.class}, trace, references);
    }

    private void assertFixture(Class<?> summaryType, List<Map<String, Object>> trace,
                               String expectedType) {
        Object summary = invoke("summarize", new Class<?>[]{List.class}, trace);
        assertThat(this.<String>invoke("fixtureType", new Class<?>[]{summaryType}, summary))
                .isEqualTo(expectedType);
        invoke("failureFixture", new Class<?>[]{summaryType}, summary);
    }

    private Class<?> nestedType(String simpleName) {
        try {
            return Class.forName(AgentRuntimeTrajectoryArtifactFactory.class.getName() + "$" + simpleName);
        } catch (ClassNotFoundException exception) {
            throw new AssertionError(exception);
        }
    }

    private Object accessor(Object target, String name) {
        try {
            Method method = target.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            return method.invoke(target);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentRuntimeTrajectoryArtifactFactory.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(factory, arguments);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }
}
