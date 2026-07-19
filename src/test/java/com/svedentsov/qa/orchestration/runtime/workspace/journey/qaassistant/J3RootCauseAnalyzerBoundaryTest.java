package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.CauseKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ClusterKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.FailureCluster;
import io.r2dbc.spi.Row;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J3RootCauseAnalyzerBoundaryTest {
    private final PostgresJ3RootCauseAnalyzer analyzer = new PostgresJ3RootCauseAnalyzer(
        mock(DatabaseClient.class), () -> Instant.parse("2026-07-14T10:00:00Z"));

    @Test
    void constructorRequiresDatabaseAndTimeBoundaries() {
        assertThatThrownBy(() -> new PostgresJ3RootCauseAnalyzer(null, Instant::now))
            .isInstanceOf(NullPointerException.class).hasMessage("database");
        assertThatThrownBy(() -> new PostgresJ3RootCauseAnalyzer(mock(DatabaseClient.class), null))
            .isInstanceOf(NullPointerException.class).hasMessage("timeSource");
    }

    @Test
    void classifiesTestDataEnvironmentExternalDependencyTestCodeAndUnknownText() {
        assertThat(classify("unique constraint violation", "stack")).isEqualTo(CauseKind.TEST_DATA);
        assertThat(classify("invalid test input", "stack")).isEqualTo(CauseKind.TEST_DATA);
        assertThat(classify("connection refused", "stack")).isEqualTo(CauseKind.ENVIRONMENT);
        assertThat(classify("environment unavailable", "stack")).isEqualTo(CauseKind.ENVIRONMENT);
        assertThat(classify("upstream returned http 502", "stack")).isEqualTo(CauseKind.EXTERNAL_DEPENDENCY);
        assertThat(classify("third party returned http 504", "stack")).isEqualTo(CauseKind.EXTERNAL_DEPENDENCY);
        assertThat(classify("assertion", "src/test/java/OrderTest.java")).isEqualTo(CauseKind.TEST_CODE);
        assertThat(classify("wiremock mismatch", "stack")).isEqualTo(CauseKind.TEST_CODE);
        assertThat(classify("unexpected value", "application stack")).isEqualTo(CauseKind.UNKNOWN);
    }

    @Test
    void aggregateClassificationHandlesFlakyEmptyAmbiguousAndUniformSignals() {
        FailureCluster flaky = mock(FailureCluster.class);
        when(flaky.kind()).thenReturn(ClusterKind.FLAKY);
        assertThat(decision(List.of(flaky), List.of()).toString())
            .contains("established=true", "INTERMITTENT_BEHAVIOR", "FLAKY_HISTORY_CONFIRMED");

        assertThat(decision(List.of(), List.of()).toString())
            .contains("established=false", "ROOT_CAUSE_TEXT_NOT_VERIFIED");

        Object testDataOne = failure("test data missing", "stack", 1);
        Object testDataTwo = failure("fixture invalid", "stack", 2);
        assertThat(decision(List.of(), List.of(testDataOne, testDataTwo)).toString())
            .contains("established=true", "TEST_DATA", "ROOT_CAUSE_SIGNAL_CONFIRMED");

        Object unknown = failure("unexpected", "stack", 3);
        assertThat(decision(List.of(), List.of(unknown)).toString())
            .contains("established=false", "ROOT_CAUSE_SIGNALS_AMBIGUOUS");
        Object environment = failure("connection reset", "stack", 4);
        assertThat(decision(List.of(), List.of(testDataOne, environment)).toString())
            .contains("established=false", "ROOT_CAUSE_SIGNALS_AMBIGUOUS");
    }

    @Test
    void containsAnyStopsAtMatchAndReturnsFalseWhenNoNeedleMatches() {
        assertThat(invoke("containsAny", new Class<?>[]{String.class, String[].class},
            "abcdef", new String[]{"abc", "zzz"})).isEqualTo(true);
        assertThat(invoke("containsAny", new Class<?>[]{String.class, String[].class},
            "abcdef", new String[]{"zzz", "def"})).isEqualTo(true);
        assertThat(invoke("containsAny", new Class<?>[]{String.class, String[].class},
            "abcdef", new String[]{"xxx", "yyy"})).isEqualTo(false);
        assertThat(invoke("containsAny", new Class<?>[]{String.class, String[].class},
            "abcdef", new String[]{})).isEqualTo(false);
    }

    @Test
    void databaseRowMappingRequiresEveryValueAndHashesFrozenText() {
        Row row = mock(Row.class);
        UUID id = UUID.randomUUID();
        UUID testId = UUID.randomUUID();
        when(row.get("id", UUID.class)).thenReturn(id);
        when(row.get("test_case_id", UUID.class)).thenReturn(testId);
        when(row.get("actual_result", String.class)).thenReturn("actual");
        when(row.get("stack_trace", String.class)).thenReturn("stack");
        when(row.get("source_digest", String.class)).thenReturn("digest");
        Object mapped = invoke("failure", new Class<?>[]{Row.class}, row);
        assertThat(mapped.toString()).contains(id.toString(), testId.toString(), "actual", "stack", "digest");

        when(row.get("stack_trace", String.class)).thenReturn(null);
        assertThatThrownBy(() -> invoke("failure", new Class<?>[]{Row.class}, row))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("J3 root cause value missing: stack_trace");
    }

    @Test
    void stableIdsAreDeterministicAndCoordinateSensitive() {
        UUID first = (UUID) invokeStatic("stableId",
            new Class<?>[]{String.class, Object[].class}, "namespace", new Object[]{"a", 1});
        UUID repeated = (UUID) invokeStatic("stableId",
            new Class<?>[]{String.class, Object[].class}, "namespace", new Object[]{"a", 1});
        UUID changed = (UUID) invokeStatic("stableId",
            new Class<?>[]{String.class, Object[].class}, "namespace", new Object[]{"a", 2});
        assertThat(first).isEqualTo(repeated).isNotEqualTo(changed);
    }

    private CauseKind classify(String actual, String stack) {
        Object failure = failure(actual, stack, 10);
        return (CauseKind) invoke("classify", new Class<?>[]{failure.getClass()}, failure);
    }

    private Object decision(List<FailureCluster> clusters, List<?> failures) {
        Class<?> failureType = nested("FailureText");
        return invoke("classify", new Class<?>[]{List.class, List.class}, clusters, failures);
    }

    private Object failure(String actual, String stack, long id) {
        try {
            Class<?> type = nested("FailureText");
            Constructor<?> constructor = type.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            return constructor.newInstance(
                new UUID(0, id), "test-" + id, actual, stack,
                "a".repeat(64), "b".repeat(64), "digest");
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private Class<?> nested(String name) {
        return java.util.Arrays.stream(PostgresJ3RootCauseAnalyzer.class.getDeclaredClasses())
            .filter(type -> type.getSimpleName().equals(name))
            .findFirst().orElseThrow();
    }

    private Object invoke(String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = PostgresJ3RootCauseAnalyzer.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method.invoke(analyzer, arguments);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(cause);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private Object invokeStatic(String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = PostgresJ3RootCauseAnalyzer.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method.invoke(null, arguments);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
