package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DataScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.FlakinessProfile;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.VerifiedRunReceipt;
import io.r2dbc.spi.Row;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J3FlakinessHistoryAdapterBoundaryTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private final PostgresJ3FlakinessHistoryAdapter adapter =
        new PostgresJ3FlakinessHistoryAdapter(mock(DatabaseClient.class));
    private final DataScope scope = new DataScope("tenant", UUID.randomUUID().toString(), UUID.randomUUID());

    @Test
    void profilesCoverAbsentStableAndTransitioningHistoriesAndVerificationTimeCap() {
        assertThat(profiles(original(List.of(), NOW), List.of())).isEmpty();
        assertThat(profiles(original(List.of("absent"), NOW), List.of())).isEmpty();

        List<Object> history = List.of(
            observation("test", UUID.randomUUID(), "FAILED", NOW.minusSeconds(3), true),
            observation("test", UUID.randomUUID(), "FAILED", NOW.minusSeconds(2), true),
            observation("test", UUID.randomUUID(), "PASSED", NOW.minusSeconds(1), false));
        List<FlakinessProfile> capped = profiles(original(List.of("test"), NOW.minusSeconds(2)), history);
        assertThat(capped).singleElement().satisfies(profile -> {
            assertThat(profile.failedRuns()).isEqualTo(2);
            assertThat(profile.outcomeTransitions()).isEqualTo(1);
            assertThat(profile.evidence().getFirst().observedAt()).isEqualTo(NOW.minusSeconds(2));
        });
        List<FlakinessProfile> uncapped = profiles(original(List.of("test"), NOW), history);
        assertThat(uncapped).singleElement().satisfies(profile ->
            assertThat(profile.evidence().getFirst().observedAt()).isEqualTo(NOW.minusSeconds(1)));
    }

    @Test
    void rowTimeAcceptsInstantOffsetAndTextAndRejectsNull() {
        assertThat(instant(row(NOW), "observed_at")).isEqualTo(NOW);
        assertThat(instant(row(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC)), "observed_at")).isEqualTo(NOW);
        assertThat(instant(row(NOW.toString()), "observed_at")).isEqualTo(NOW);
        assertThatThrownBy(() -> instant(row(null), "observed_at"))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("time missing");
    }

    @Test
    void requiredValueAndStableIdCoverMissingAndEmptyCoordinatePaths() {
        Row present = mock(Row.class);
        when(present.get("status", String.class)).thenReturn("PASSED");
        assertThat(required(present, "status", String.class)).isEqualTo("PASSED");
        Row missing = mock(Row.class);
        assertThatThrownBy(() -> required(missing, "status", String.class))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("status");
        assertThat(stableId("namespace")).isNotEqualTo(stableId("namespace", "coordinate"));
        assertThat(stableId("namespace", "coordinate"))
            .isEqualTo(stableId("namespace", "coordinate"));
    }

    private VerifiedRunReceipt original(List<String> tests, Instant verifiedAt) {
        VerifiedRunReceipt receipt = mock(VerifiedRunReceipt.class);
        when(receipt.executedTestIds()).thenReturn(tests);
        when(receipt.verifiedAt()).thenReturn(verifiedAt);
        return receipt;
    }

    private Row row(Object value) {
        Row row = mock(Row.class);
        when(row.get("observed_at")).thenReturn(value);
        return row;
    }

    private Object observation(String testId, UUID runId, String status, Instant observedAt, boolean failed) {
        try {
            Class<?> type = Class.forName(PostgresJ3FlakinessHistoryAdapter.class.getName() + "$HistoryObservation");
            Constructor<?> constructor = type.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            return constructor.newInstance(testId, runId, status, observedAt, failed);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    @SuppressWarnings("unchecked")
    private List<FlakinessProfile> profiles(VerifiedRunReceipt original, List<?> history) {
        return (List<FlakinessProfile>) invoke("profiles",
            new Class<?>[]{DataScope.class, VerifiedRunReceipt.class, List.class}, scope, original, history);
    }

    private Instant instant(Row row, String field) {
        return (Instant) invoke("instant", new Class<?>[]{Row.class, String.class}, row, field);
    }

    @SuppressWarnings("unchecked")
    private <T> T required(Row row, String field, Class<T> type) {
        return (T) invoke("required", new Class<?>[]{Row.class, String.class, Class.class}, row, field, type);
    }

    private UUID stableId(String namespace, Object... values) {
        return (UUID) invoke("stableId", new Class<?>[]{String.class, Object[].class}, namespace, values);
    }

    private Object invoke(String name, Class<?>[] types, Object... arguments) {
        try {
            Method method = PostgresJ3FlakinessHistoryAdapter.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(adapter, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
