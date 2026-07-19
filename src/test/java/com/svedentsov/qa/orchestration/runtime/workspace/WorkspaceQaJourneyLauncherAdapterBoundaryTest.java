package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Availability;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.spi.Row;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkspaceQaJourneyLauncherAdapterBoundaryTest {

    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "b".repeat(64);
    private static final String HASH_C = "c".repeat(64);
    private static final Instant NOW = Instant.parse("2026-07-14T10:00:00Z");

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final WorkspaceQaJourneyLauncherAdapter adapter = new WorkspaceQaJourneyLauncherAdapter(
            mock(AgentTaskWorkspaceService.class),
            mock(DatabaseClient.class),
            objectMapper,
            mock(Availability.class),
            mock(SecurityContextAccessor.class)
    );

    @Test
    void actorAndJourneyMappingsCoverEverySupportedIntent() {
        assertThat((String) invoke("actor", new Class<?>[]{RequestIdentity.class},
                new RequestIdentity(" user ", " id ", null, null))).isEqualTo("id");
        RequestIdentity usernameFallback = mock(RequestIdentity.class);
        when(usernameFallback.userId()).thenReturn(" ");
        when(usernameFallback.username()).thenReturn(" fallback ");
        assertThat((String) invoke("actor", new Class<?>[]{RequestIdentity.class}, usernameFallback))
                .isEqualTo("fallback");
        RequestIdentity missing = mock(RequestIdentity.class);
        when(missing.userId()).thenReturn(null);
        when(missing.username()).thenReturn(null);
        assertThat((String) invoke("actor", new Class<?>[]{RequestIdentity.class}, missing)).isEmpty();

        Map<QaIntent, WorkspaceJourney> expected = Map.of(
                QaIntent.J1_REQUIREMENTS_TO_TESTS, WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS,
                QaIntent.J2_CHANGE_TO_REGRESSION, WorkspaceJourney.J2_IMPACT_REGRESSION,
                QaIntent.J3_FAILURE_TO_DEFECT, WorkspaceJourney.J3_FAILURE_TRIAGE,
                QaIntent.J4_EXPLORATORY_UI, WorkspaceJourney.J4_EXPLORATORY_UI,
                QaIntent.J5_API_ACCESS_SECURITY, WorkspaceJourney.J5_SECURITY_REVIEW,
                QaIntent.J6_SAFE_TEST_DATA, WorkspaceJourney.J6_TEST_DATA,
                QaIntent.J7_RELEASE_READINESS, WorkspaceJourney.J7_RELEASE_GATE
        );
        expected.forEach((intent, journey) -> {
            assertThat((WorkspaceJourney) invoke("workspaceJourney", new Class<?>[]{QaIntent.class}, intent))
                    .isEqualTo(journey);
            assertThat((String) invoke("expectedJourney", new Class<?>[]{QaIntent.class}, intent))
                    .isEqualTo(journey.name());
        });
    }

    @Test
    void progressStatusTerminalStatusAndTerminalMessagesCoverAllStates() {
        assertThat(progressStatus("SUCCEEDED")).isEqualTo(ProgressStatus.COMPLETED);
        assertThat(progressStatus("FAILED")).isEqualTo(ProgressStatus.FAILED);
        for (String status : List.of("CANCELLED", "TIMED_OUT", "SKIPPED")) {
            assertThat(progressStatus(status)).isEqualTo(ProgressStatus.NOT_EVALUATED);
        }
        for (String status : List.of("BLOCKED", "QUEUED", "CLAIMED", "RUNNING", "WAITING_APPROVAL")) {
            assertThat(progressStatus(status)).isEqualTo(ProgressStatus.STARTED);
        }
        assertThatThrownBy(() -> progressStatus(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("QA_ASSISTANT_WORKSPACE_STEP_STATUS_MISSING");
        assertThatThrownBy(() -> progressStatus("UNKNOWN"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("QA_ASSISTANT_WORKSPACE_STEP_STATUS_UNKNOWN");

        assertThat(terminalStatus(null)).isFalse();
        assertThat(terminalStatus("RUNNING")).isFalse();
        for (String status : List.of("SUCCEEDED", "FAILED", "CANCELLED", "TIMED_OUT", "SKIPPED")) {
            assertThat(terminalStatus(status)).isTrue();
        }
        for (String status : List.of("FAILED", "CANCELLED", "TIMED_OUT", "SKIPPED", "SUCCEEDED")) {
            assertThat((String) invoke("terminalMessage", new Class<?>[]{String.class}, status)).isNotBlank();
        }
    }

    @Test
    void notEvaluatedMessagesAcceptOnlySanitizedFailureCodes() {
        assertThat(notEvaluated(null)).doesNotContain(":");
        assertThat(notEvaluated(" ")).doesNotContain(":");
        assertThat(notEvaluated("not-json")).doesNotContain(":");
        assertThat(notEvaluated("{}" )).doesNotContain(":");
        assertThat(notEvaluated("{\"failureCode\":\"lower case\"}")).doesNotContain(":");
        assertThat(notEvaluated("{\"failureCode\":\"J2_CI_APPROVAL_REJECTED\"}"))
                .contains("J2_CI_APPROVAL_REJECTED");
        assertThat(notEvaluated("{\"failureCode\":\"AFFECTED_TESTS_MISSING\"}"))
                .contains("AFFECTED_TESTS_MISSING");
        assertThat(notEvaluated("{\"failureCode\":\"PLAN_NOT_EVALUATED\"}"))
                .contains("PLAN_NOT_EVALUATED");
        assertThat(notEvaluated("{\"failureCode\":\"CUSTOM.REASON\"}"))
                .endsWith("CUSTOM.REASON");
    }

    @Test
    void planAndStepCodeJsonBoundariesRejectMalformedOrAmbiguousValues() throws Exception {
        assertThat(actualSteps("{\"steps\":[{\"stepKey\":\" one \"},{\"stepKey\":\"two\"}]}"))
                .containsExactly("one", "two");
        assertThatThrownBy(() -> actualSteps("{}"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("QA_ASSISTANT_WORKSPACE_PLAN_STEPS_MISSING");
        assertThatThrownBy(() -> actualSteps("{\"steps\":[]}"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("QA_ASSISTANT_WORKSPACE_PLAN_STEPS_MISSING");
        assertThatThrownBy(() -> actualSteps("{\"steps\":{}}"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("QA_ASSISTANT_WORKSPACE_PLAN_STEPS_MISSING");
        assertThatThrownBy(() -> actualSteps("{\"steps\":[{}]}"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("QA_ASSISTANT_WORKSPACE_PLAN_STEP_INVALID");
        assertThatThrownBy(() -> actualSteps("not-json"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("QA_ASSISTANT_WORKSPACE_PLAN_INVALID");

        assertThat(readSteps("[\"one\",\"two\"]")).containsExactly("one", "two");
        for (String json : List.of("null", "[]", "[\"\"]", "[\"one\",\"one\"]", "not-json")) {
            assertThatThrownBy(() -> readSteps(json))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("QA_ASSISTANT_STORED_STEP_CODES_INVALID");
        }
        List<String> tooMany = new ArrayList<>();
        for (int index = 0; index < 65; index++) {
            tooMany.add("step-" + index);
        }
        assertThatThrownBy(() -> readSteps(objectMapper.writeValueAsString(tooMany)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("QA_ASSISTANT_STORED_STEP_CODES_INVALID");

        assertThat((String) invoke("writeSteps", new Class<?>[]{List.class}, List.of("one", "two")))
                .isEqualTo("[\"one\",\"two\"]");
    }

    @Test
    void progressAggregationSelectsFirstIncompleteAndExpectedOutcome() {
        List<String> steps = List.of("one", "two");
        ProgressEvent oneCompleted = event(1, "one", ProgressStatus.COMPLETED);
        ProgressEvent twoCompleted = event(2, "two", ProgressStatus.COMPLETED);
        ProgressEvent twoFailed = event(3, "two", ProgressStatus.FAILED);

        assertThat((String) invoke("firstIncomplete", new Class<?>[]{List.class, List.class}, steps, List.of()))
                .isEqualTo("one");
        assertThat((String) invoke("firstIncomplete", new Class<?>[]{List.class, List.class}, steps,
                List.of(oneCompleted))).isEqualTo("two");
        assertThat((String) invoke("firstIncomplete", new Class<?>[]{List.class, List.class}, steps,
                List.of(oneCompleted, twoCompleted))).isEqualTo("two");

        assertThat((RunOutcome) invoke("expectedOutcome", new Class<?>[]{List.class, List.class}, steps,
                List.of(oneCompleted, twoFailed))).isEqualTo(RunOutcome.FAILED);
        assertThat((RunOutcome) invoke("expectedOutcome", new Class<?>[]{List.class, List.class}, steps,
                List.of(oneCompleted, twoCompleted))).isEqualTo(RunOutcome.PASSED);
        assertThat((RunOutcome) invoke("expectedOutcome", new Class<?>[]{List.class, List.class}, steps,
                List.of(oneCompleted))).isEqualTo(RunOutcome.NOT_EVALUATED);
    }

    @Test
    void progressMessagesAndHashesCoverEveryDurableState() {
        Object j2Binding = binding(WorkspaceJourney.J2_IMPACT_REGRESSION.name());
        Object j7Binding = binding(WorkspaceJourney.J7_RELEASE_GATE.name());
        Object plainEvent = durable("RUNNING", null, null, null);

        for (String status : List.of(
                "SUCCEEDED", "FAILED", "CANCELLED", "TIMED_OUT", "BLOCKED",
                "QUEUED", "CLAIMED", "RUNNING", "UNKNOWN"
        )) {
            assertThat(progressMessage(status, plainEvent, j7Binding)).isNotBlank();
        }
        assertThat(progressMessage("WAITING_APPROVAL", plainEvent, j2Binding))
                .isNotEqualTo(progressMessage("WAITING_APPROVAL", plainEvent, j7Binding));
        assertThat(progressMessage("SKIPPED", durable("SKIPPED", null, null,
                "{\"failureCode\":\"CUSTOM\"}"), j7Binding)).contains("CUSTOM");

        Object completeEvent = durable("SUCCEEDED", "SUCCEEDED", UUID.randomUUID(), "{}");
        String withoutReceipt = (String) invoke(
                "durableEventHash",
                new Class<?>[]{nested("BindingRow"), nested("DurableEvent")},
                j7Binding,
                plainEvent
        );
        String withReceipt = (String) invoke(
                "durableEventHash",
                new Class<?>[]{nested("BindingRow"), nested("DurableEvent")},
                j7Binding,
                completeEvent
        );
        assertThat(withoutReceipt).hasSize(64).isNotEqualTo(withReceipt);

        assertThat((String) invoke("nullToEmpty", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat((String) invoke("nullToEmpty", new Class<?>[]{String.class}, "value")).isEqualTo("value");
        UUID id = UUID.randomUUID();
        assertThat((UUID) invoke("stableId", new Class<?>[]{String.class, UUID.class}, "kind", id))
                .isEqualTo(invoke("stableId", new Class<?>[]{String.class, UUID.class}, "kind", id));
    }

    @Test
    void requiredDatabaseValueRejectsNullAndReturnsTypedValue() {
        Row row = mock(Row.class);
        UUID value = UUID.randomUUID();
        when(row.get("id", UUID.class)).thenReturn(value);
        assertThat((UUID) invoke("required", new Class<?>[]{Row.class, String.class, Class.class},
                row, "id", UUID.class)).isEqualTo(value);
        when(row.get("missing", String.class)).thenReturn(null);
        assertThatThrownBy(() -> invoke("required", new Class<?>[]{Row.class, String.class, Class.class},
                row, "missing", String.class))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("QA_ASSISTANT_DATABASE_VALUE_MISSING:missing");
    }

    private ProgressStatus progressStatus(String status) {
        return invoke("progressStatus", new Class<?>[]{String.class}, status);
    }

    private boolean terminalStatus(String status) {
        return invoke("terminalStatus", new Class<?>[]{String.class}, status);
    }

    private String notEvaluated(String json) {
        return invoke("notEvaluatedMessage", new Class<?>[]{String.class}, json);
    }

    private List<String> actualSteps(String json) {
        return invoke("actualStepCodes", new Class<?>[]{String.class}, json);
    }

    private List<String> readSteps(String json) {
        return invoke("readSteps", new Class<?>[]{String.class}, json);
    }

    private String progressMessage(String status, Object event, Object binding) {
        return invoke(
                "progressMessage",
                new Class<?>[]{String.class, nested("DurableEvent"), nested("BindingRow")},
                status,
                event,
                binding
        );
    }

    private ProgressEvent event(long sequence, String step, ProgressStatus status) {
        EvidenceRef evidence = new EvidenceRef(
                UUID.randomUUID(), HASH_A, EvidenceKind.RUN_EVENT, HASH_B,
                EvidenceIntegrity.VERIFIED, "test", step, NOW
        );
        return new ProgressEvent(sequence, step, status, "message", HASH_B, evidence, NOW, HASH_C);
    }

    private Object durable(String runStatus, String stepStatus, UUID receiptId, String resultPayload) {
        return nestedInstance("DurableEvent",
                1L,
                UUID.randomUUID(),
                null,
                "step",
                "STEP_STATE_CHANGED",
                runStatus,
                stepStatus,
                receiptId,
                HASH_A,
                resultPayload,
                "{}",
                NOW);
    }

    private Object binding(String routeJourney) {
        UUID workspaceRunId = UUID.randomUUID();
        return nestedInstance("BindingRow",
                UUID.randomUUID(),
                workspaceRunId,
                UUID.randomUUID(),
                "tenant",
                UUID.randomUUID(),
                UUID.randomUUID(),
                "idempotency",
                HASH_A,
                QaIntent.J7_RELEASE_READINESS,
                HASH_A,
                HASH_A,
                HASH_A,
                HASH_A,
                List.of("step"),
                List.of(),
                HASH_A,
                HASH_A,
                NOW,
                NOW,
                routeJourney,
                HASH_A,
                "{\"steps\":[{\"stepKey\":\"step\"}]}",
                NOW);
    }

    private Class<?> nested(String name) {
        for (Class<?> candidate : WorkspaceQaJourneyLauncherAdapter.class.getDeclaredClasses()) {
            if (candidate.getSimpleName().equals(name)) {
                return candidate;
            }
        }
        throw new AssertionError("Missing nested class " + name);
    }

    private Object nestedInstance(String name, Object... arguments) {
        try {
            Constructor<?> constructor = nested(name).getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            return constructor.newInstance(arguments);
        } catch (InvocationTargetException exception) {
            throw rethrow(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = WorkspaceQaJourneyLauncherAdapter.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(adapter, arguments);
        } catch (InvocationTargetException exception) {
            throw rethrow(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private RuntimeException rethrow(Throwable error) {
        if (error instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        return new IllegalStateException(error);
    }
}
