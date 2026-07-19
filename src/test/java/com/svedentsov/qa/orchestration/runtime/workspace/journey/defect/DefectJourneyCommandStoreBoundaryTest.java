package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.R2dbcException;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DefectJourneyCommandStoreBoundaryTest {
    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "b".repeat(64);
    private final PostgresDefectJourneyCommandStore store = new PostgresDefectJourneyCommandStore(
        mock(DatabaseClient.class), new ObjectMapper().findAndRegisterModules());
    private final UUID journeyId = UUID.randomUUID();

    @Test
    void replayBindingRejectsEveryCoordinateMismatchIndependently() {
        DefectJourneyContracts.JourneySnapshot snapshot = snapshot();
        assertMismatch(snapshot, UUID.randomUUID(), "key", stored(HASH_A, "scope", 7, "previous", "command"));
        assertMismatch(snapshot, journeyId, "key", stored(HASH_A, "other", 7, "previous", "command"));
        assertMismatch(snapshot, journeyId, "key", stored(HASH_A, "scope", 8, "previous", "command"));
        assertMismatch(snapshot, journeyId, "key", stored(HASH_A, "scope", 7, "other", "command"));
        assertMismatch(snapshot, journeyId, "other", stored(HASH_A, "scope", 7, "previous", "command"));
        assertMismatch(snapshot, journeyId, "key", stored(HASH_A, "scope", 7, "previous", "other"));
        assertMismatch(snapshot, journeyId, "key", stored(HASH_B, "scope", 7, "previous", "command"));

        try {
            binding(journeyId, "key", stored(HASH_A, "scope", 7, "previous", "command"), snapshot);
        } catch (RuntimeException error) {
            assertThat(error.getMessage()).isNotEqualTo("J3_COMPLETED_REPLAY_BINDING_MISMATCH");
        }
    }

    @Test
    void storeErrorMappingPreservesDomainAndUnknownFailuresAndClassifiesSqlStates() {
        IllegalStateException domain = new IllegalStateException("domain");
        assertThat(map(domain)).isSameAs(domain);
        RuntimeException plain = new RuntimeException("plain");
        assertThat(map(plain)).isSameAs(plain);

        assertThat(map(database("23505"))).isInstanceOf(IllegalStateException.class)
            .hasMessage("J3_IDEMPOTENCY_KEY_CONFLICT");
        assertThat(map(new RuntimeException(database("42501")))).isInstanceOf(IllegalStateException.class)
            .hasMessage("J3_COMMAND_RESERVATION_OWNER_MISMATCH");
        for (String state : new String[]{"23503", "23514", "22023"}) {
            assertThat(map(database(state))).isInstanceOf(IllegalStateException.class)
                .hasMessage("J3_COMMAND_RESERVATION_INTEGRITY_ERROR");
        }
        R2dbcException unknown = database("99999");
        assertThat(map(unknown)).isSameAs(unknown);
        R2dbcException nullState = database(null);
        assertThat(map(nullState)).isSameAs(nullState);
    }

    @Test
    void requiredStoreTextTrimsValuesAndRejectsMissingOnes() {
        assertThat(required(" value ")).isEqualTo("value");
        assertThatThrownBy(() -> required(null))
            .isInstanceOf(IllegalStateException.class).hasMessage("J3_COMMAND_STORE_VALUE_MISSING");
        assertThatThrownBy(() -> required(" "))
            .isInstanceOf(IllegalStateException.class).hasMessage("J3_COMMAND_STORE_VALUE_MISSING");
    }

    private DefectJourneyContracts.JourneySnapshot snapshot() {
        DefectJourneyContracts.JourneySnapshot snapshot = mock(DefectJourneyContracts.JourneySnapshot.class);
        DefectJourneyContracts.DataScope scope = mock(DefectJourneyContracts.DataScope.class);
        when(snapshot.journeyId()).thenReturn(journeyId);
        when(snapshot.scope()).thenReturn(scope);
        when(scope.scopeHash()).thenReturn("scope");
        when(snapshot.sequence()).thenReturn(7L);
        when(snapshot.previousSnapshotHash()).thenReturn("previous");
        when(snapshot.lastIdempotencyKey()).thenReturn("key");
        when(snapshot.lastCommandHash()).thenReturn("command");
        when(snapshot.snapshotHash()).thenReturn(HASH_A);
        return snapshot;
    }

    private void assertMismatch(
        DefectJourneyContracts.JourneySnapshot snapshot, UUID expectedJourney,
        String expectedKey, Object stored
    ) {
        assertThatThrownBy(() -> binding(expectedJourney, expectedKey, stored, snapshot))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("J3_COMPLETED_REPLAY_BINDING_MISMATCH");
    }

    private Object stored(String snapshotHash, String scope, long sequence, String previous, String command) {
        try {
            Class<?> type = Class.forName(PostgresDefectJourneyCommandStore.class.getName() + "$StoredSnapshot");
            Constructor<?> constructor = type.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            return constructor.newInstance(snapshotHash, "{}", scope, sequence, previous, command);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private Object binding(UUID journey, String key, Object stored, DefectJourneyContracts.JourneySnapshot snapshot) {
        return invoke("requireStoredBinding",
            new Class<?>[]{UUID.class, String.class, stored.getClass(), DefectJourneyContracts.JourneySnapshot.class},
            journey, key, stored, snapshot);
    }

    private Throwable map(Throwable error) {
        return (Throwable) invoke("mapStoreError", new Class<?>[]{Throwable.class}, error);
    }

    private R2dbcException database(String state) {
        R2dbcException database = mock(R2dbcException.class);
        when(database.getSqlState()).thenReturn(state);
        return database;
    }

    private String required(String value) {
        return (String) invoke("required", new Class<?>[]{String.class}, value);
    }

    private Object invoke(String name, Class<?>[] types, Object... arguments) {
        try {
            Method method = PostgresDefectJourneyCommandStore.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(store, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
