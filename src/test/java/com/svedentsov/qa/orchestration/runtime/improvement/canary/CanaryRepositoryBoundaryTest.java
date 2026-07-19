package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.R2dbcException;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CanaryRepositoryBoundaryTest {
    private final PostgresCanaryRepository repository =
        new PostgresCanaryRepository(mock(DatabaseClient.class), new ObjectMapper().findAndRegisterModules());

    @Test
    void constructorRequiresDatabaseAndMapper() {
        assertThatThrownBy(() -> new PostgresCanaryRepository(null, new ObjectMapper()))
            .isInstanceOf(NullPointerException.class).hasMessage("databaseClient");
        assertThatThrownBy(() -> new PostgresCanaryRepository(mock(DatabaseClient.class), null))
            .isInstanceOf(NullPointerException.class).hasMessage("mapper");
    }

    @Test
    void rollbackClaimParametersRejectEveryUnsafeBoundaryBeforeDatabaseAccess() {
        assertInvalidClaim(null, 1, Duration.ofSeconds(5));
        assertInvalidClaim(" ", 1, Duration.ofSeconds(5));
        assertInvalidClaim("x".repeat(161), 1, Duration.ofSeconds(5));
        assertInvalidClaim("owner", 0, Duration.ofSeconds(5));
        assertInvalidClaim("owner", 201, Duration.ofSeconds(5));
        assertInvalidClaim("owner", 1, null);
        assertInvalidClaim("owner", 1, Duration.ofSeconds(4));
        assertInvalidClaim("owner", 1, Duration.ofHours(1).plusSeconds(1));
    }

    @Test
    void nullableBindingUsesExactDatabaseOperation() {
        DatabaseClient.GenericExecuteSpec spec = mock(DatabaseClient.GenericExecuteSpec.class);
        when(spec.bindNull("tenant", String.class)).thenReturn(spec);
        when(spec.bind("tenant", "value")).thenReturn(spec);
        assertThat(bindNullable(spec, "tenant", null, String.class)).isSameAs(spec);
        verify(spec).bindNull("tenant", String.class);
        assertThat(bindNullable(spec, "tenant", "value", String.class)).isSameAs(spec);
        verify(spec).bind("tenant", "value");
    }

    @Test
    void scalarStorageValuesAreNormalizedAndStrict() {
        assertThat(invoke("trim", new Class<?>[]{String.class}, (Object) null)).isEqualTo("");
        assertThat(invoke("trim", new Class<?>[]{String.class}, " value ")).isEqualTo("value");
        assertThat(invoke("requiredLong", new Class<?>[]{Long.class}, 1L)).isEqualTo(1L);
        assertThatThrownBy(() -> invoke("requiredLong", new Class<?>[]{Long.class}, (Object) null))
            .isInstanceOf(CanaryException.class)
            .satisfies(error -> assertThat(((CanaryException) error).code())
                .isEqualTo(CanaryFailureCode.STORAGE_REJECTED));
        assertThatThrownBy(() -> invoke("requiredLong", new Class<?>[]{Long.class}, 0L))
            .isInstanceOf(CanaryException.class);
        assertThatThrownBy(() -> invoke("requiredLong", new Class<?>[]{Long.class}, -1L))
            .isInstanceOf(CanaryException.class);
    }

    @Test
    void malformedStoredDocumentsMapToTypedStorageFailures() {
        assertThatThrownBy(() -> invoke("readPlan", new Class<?>[]{String.class}, "{"))
            .isInstanceOf(CanaryException.class)
            .satisfies(error -> assertThat(((CanaryException) error).code())
                .isEqualTo(CanaryFailureCode.STORAGE_REJECTED));
        assertThatThrownBy(() -> invoke("readRollbackCommand", new Class<?>[]{String.class}, "{"))
            .isInstanceOf(CanaryException.class)
            .satisfies(error -> assertThat(((CanaryException) error).code())
                .isEqualTo(CanaryFailureCode.STORAGE_REJECTED));
    }

    @Test
    void databaseFailureMappingPreservesTypedErrorsAndFindsNestedConflicts() {
        CanaryException original = new CanaryException(
            CanaryFailureCode.INTEGRITY_MISMATCH, "original");
        assertThat(mapFailure(original)).isSameAs(original);

        R2dbcException conflict = databaseError("23505");
        Throwable mappedConflict = mapFailure(new IllegalStateException("outer", conflict));
        assertThat(mappedConflict).isInstanceOf(CanaryException.class);
        assertThat(((CanaryException) mappedConflict).code())
            .isEqualTo(CanaryFailureCode.IDEMPOTENCY_CONFLICT);

        Throwable mappedOther = mapFailure(databaseError("42501"));
        assertThat(((CanaryException) mappedOther).code()).isEqualTo(CanaryFailureCode.STORAGE_REJECTED);
        assertThat(((CanaryException) mapFailure(new IllegalStateException("plain"))).code())
            .isEqualTo(CanaryFailureCode.STORAGE_REJECTED);
        assertThat(findDatabaseError(null)).isNull();
        assertThat(findDatabaseError(new IllegalStateException("outer", conflict))).isSameAs(conflict);
    }

    @Test
    void storageErrorPublisherAlwaysFailsWithStorageRejected() {
        @SuppressWarnings("unchecked")
        reactor.core.publisher.Mono<Object> error = (reactor.core.publisher.Mono<Object>) invoke(
            "storageError", new Class<?>[]{String.class}, "failed");
        assertThatThrownBy(error::block)
            .isInstanceOf(CanaryException.class)
            .satisfies(value -> assertThat(((CanaryException) value).code())
                .isEqualTo(CanaryFailureCode.STORAGE_REJECTED));
    }

    private void assertInvalidClaim(String owner, int limit, Duration lease) {
        assertThatThrownBy(() -> repository.claimPendingRollbacks(owner, limit, lease).blockLast())
            .isInstanceOf(IllegalArgumentException.class);
    }

    private DatabaseClient.GenericExecuteSpec bindNullable(
        DatabaseClient.GenericExecuteSpec spec,
        String name,
        Object value,
        Class<?> type
    ) {
        return (DatabaseClient.GenericExecuteSpec) invoke("bindNullable",
            new Class<?>[]{DatabaseClient.GenericExecuteSpec.class, String.class, Object.class, Class.class},
            spec, name, value, type);
    }

    private Throwable mapFailure(Throwable error) {
        return (Throwable) invoke("mapFailure", new Class<?>[]{Throwable.class}, error);
    }

    private R2dbcException findDatabaseError(Throwable error) {
        return (R2dbcException) invoke("findDatabaseError", new Class<?>[]{Throwable.class}, error);
    }

    private R2dbcException databaseError(String state) {
        R2dbcException error = mock(R2dbcException.class);
        when(error.getSqlState()).thenReturn(state);
        return error;
    }

    private Object invoke(String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = PostgresCanaryRepository.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method.invoke(repository, arguments);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(cause);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
