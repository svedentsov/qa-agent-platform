package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import io.r2dbc.spi.R2dbcException;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RequirementJourneyRepositoryBoundaryTest {
    private final PostgresRequirementJourneyRepository repository =
        new PostgresRequirementJourneyRepository(mock(DatabaseClient.class), null);

    @Test
    void constructorRequiresDatabaseAndAcceptsDefaultMapper() {
        assertThatThrownBy(() -> new PostgresRequirementJourneyRepository(null, null))
            .isInstanceOf(NullPointerException.class).hasMessage("databaseClient");
        assertThat(repository).isNotNull();
    }

    @Test
    void preparationErrorsMapEverySqlStateAndPreserveTypedFailures() {
        assertCode("mapPreparationFailure", "22023", RequirementJourneyFailureCode.INVALID_COMMAND);
        assertCode("mapPreparationFailure", "23505", RequirementJourneyFailureCode.IDEMPOTENCY_CONFLICT);
        assertCode("mapPreparationFailure", "42501", RequirementJourneyFailureCode.SCOPE_MISMATCH);
        assertCode("mapPreparationFailure", "55000", RequirementJourneyFailureCode.WORKSPACE_UNAVAILABLE);
        assertCode("mapPreparationFailure", "99999", RequirementJourneyFailureCode.REPOSITORY_UNAVAILABLE);
        assertPreserved("mapPreparationFailure");
    }

    @Test
    void approvalErrorsMapEverySqlStateAndPreserveTypedFailures() {
        assertCode("mapApprovalFailure", "22023", RequirementJourneyFailureCode.APPROVAL_REJECTED);
        assertCode("mapApprovalFailure", "P4111", RequirementJourneyFailureCode.APPROVAL_EXPIRED);
        assertCode("mapApprovalFailure", "23505", RequirementJourneyFailureCode.IDEMPOTENCY_CONFLICT);
        assertCode("mapApprovalFailure", "55001", RequirementJourneyFailureCode.STATE_CONFLICT);
        assertCode("mapApprovalFailure", null, RequirementJourneyFailureCode.REPOSITORY_UNAVAILABLE);
        assertPreserved("mapApprovalFailure");
    }

    @Test
    void publicationClaimErrorsMapEverySqlStateAndPreserveTypedFailures() {
        assertCode("mapPublicationClaimFailure", "22023", RequirementJourneyFailureCode.INVALID_COMMAND);
        assertCode("mapPublicationClaimFailure", "P4111", RequirementJourneyFailureCode.APPROVAL_EXPIRED);
        assertCode("mapPublicationClaimFailure", "23505", RequirementJourneyFailureCode.IDEMPOTENCY_CONFLICT);
        assertCode("mapPublicationClaimFailure", "other", RequirementJourneyFailureCode.REPOSITORY_UNAVAILABLE);
        assertPreserved("mapPublicationClaimFailure");
    }

    @Test
    void confirmationErrorsMapEverySqlStateAndPreserveTypedFailures() {
        assertCode("mapConfirmationFailure", "22023",
            RequirementJourneyFailureCode.PUBLICATION_CONFIRMATION_REJECTED);
        assertCode("mapConfirmationFailure", "P4112",
            RequirementJourneyFailureCode.PUBLICATION_CONFIRMATION_REJECTED);
        assertCode("mapConfirmationFailure", "23505", RequirementJourneyFailureCode.IDEMPOTENCY_CONFLICT);
        assertCode("mapConfirmationFailure", "55000", RequirementJourneyFailureCode.STALE_PUBLICATION_CLAIM);
        assertCode("mapConfirmationFailure", "other", RequirementJourneyFailureCode.REPOSITORY_UNAVAILABLE);
        assertPreserved("mapConfirmationFailure");
    }

    @Test
    void retryDelayAcceptsOnlyOneThroughThreeThousandSixHundredSeconds() {
        assertThat(retrySeconds(Duration.ofSeconds(1))).isEqualTo(1);
        assertThat(retrySeconds(Duration.ofSeconds(3_600))).isEqualTo(3_600);
        assertInvalidDelay(null);
        assertInvalidDelay(Duration.ofSeconds(-1));
        assertInvalidDelay(Duration.ZERO);
        assertInvalidDelay(Duration.ofMillis(500));
        assertInvalidDelay(Duration.ofSeconds(3_601));
    }

    @Test
    void textRequiresTrimmedBoundedContent() {
        assertThat(text(" value ", "field", 5)).isEqualTo("value");
        assertInvalidText(null, 5);
        assertInvalidText(" ", 5);
        assertInvalidText("123456", 5);
    }

    @Test
    void sqlStateSearchesCauseChainAndStopsSafely() {
        assertThat(sqlState(null)).isEmpty();
        assertThat(sqlState(databaseError("23505"))).isEqualTo("23505");
        R2dbcException withoutState = databaseError(null);
        RuntimeException nested = new RuntimeException("outer",
            new RuntimeException("middle", databaseError("42501")));
        assertThat(sqlState(nested)).isEqualTo("42501");
        assertThat(sqlState(new RuntimeException("outer", withoutState))).isEmpty();

        Throwable deep = databaseError("22023");
        for (int index = 0; index < 17; index++) {
            deep = new RuntimeException("level-" + index, deep);
        }
        assertThat(sqlState(deep)).isEmpty();
    }

    private void assertCode(
        String mapper,
        String state,
        RequirementJourneyFailureCode code
    ) {
        Throwable mapped = (Throwable) invoke(mapper, new Class<?>[]{Throwable.class}, databaseError(state));
        assertThat(mapped).isInstanceOf(RequirementJourneyException.class);
        assertThat(((RequirementJourneyException) mapped).code()).isEqualTo(code);
    }

    private void assertPreserved(String mapper) {
        RequirementJourneyException original = new RequirementJourneyException(
            RequirementJourneyFailureCode.INVALID_COMMAND, "original", null);
        assertThat(invoke(mapper, new Class<?>[]{Throwable.class}, original)).isSameAs(original);
    }

    private int retrySeconds(Duration value) {
        return (int) invoke("retrySeconds", new Class<?>[]{Duration.class}, value);
    }

    private void assertInvalidDelay(Duration value) {
        assertThatThrownBy(() -> retrySeconds(value))
            .isInstanceOf(RequirementJourneyException.class)
            .satisfies(error -> assertThat(((RequirementJourneyException) error).code())
                .isEqualTo(RequirementJourneyFailureCode.INVALID_COMMAND));
    }

    private String text(String value, String field, int max) {
        return (String) invoke("text", new Class<?>[]{String.class, String.class, int.class}, value, field, max);
    }

    private void assertInvalidText(String value, int max) {
        assertThatThrownBy(() -> text(value, "field", max))
            .isInstanceOf(RequirementJourneyException.class)
            .satisfies(error -> assertThat(((RequirementJourneyException) error).code())
                .isEqualTo(RequirementJourneyFailureCode.INVALID_COMMAND));
    }

    private String sqlState(Throwable error) {
        return (String) invoke("sqlState", new Class<?>[]{Throwable.class}, error);
    }

    private R2dbcException databaseError(String state) {
        R2dbcException error = mock(R2dbcException.class);
        when(error.getSqlState()).thenReturn(state);
        return error;
    }

    private Object invoke(String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = PostgresRequirementJourneyRepository.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method.invoke(repository, arguments);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new AssertionError(cause);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
