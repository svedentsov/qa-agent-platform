package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.svedentsov.qa.issues.domain.model.IssueStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectProtectedArtifactContentPort.ContentRole;
import io.r2dbc.spi.R2dbcException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.r2dbc.core.DatabaseClient;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ExternalDefectStatus;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PlatformIssueDefectTrackerGatewayBoundaryTest {
    private final PlatformIssueDefectTrackerGateway gateway = new PlatformIssueDefectTrackerGateway(
        mock(DatabaseClient.class),
        () -> Instant.parse("2026-07-14T10:00:00Z"),
        new ObjectMapper(),
        mock(DefectProtectedArtifactContentPort.class));

    @Test
    void mapsEveryPlatformIssueStatusAndRejectsUnknownValue() {
        for (IssueStatus status : IssueStatus.values()) {
            assertThat(invoke("externalStatus", new Class<?>[]{String.class}, status.name()))
                .isEqualTo(ExternalDefectStatus.valueOf(status.name()));
        }
        assertThatThrownBy(() -> invoke("externalStatus", new Class<?>[]{String.class}, "UNKNOWN"))
            .isInstanceOf(SecurityException.class)
            .hasMessage("J3_LOCAL_DEFECT_STATUS_UNSUPPORTED");
    }

    @Test
    void mediaPolicyIsRoleSpecificAndCaseInsensitive() {
        assertThat(supported(ContentRole.TITLE, "text/plain")).isTrue();
        assertThat(supported(ContentRole.TITLE, "TEXT/PLAIN")).isTrue();
        assertThat(supported(ContentRole.TITLE, "text/markdown")).isFalse();
        assertThat(supported(ContentRole.DESCRIPTION, "text/plain")).isTrue();
        assertThat(supported(ContentRole.DESCRIPTION, "text/markdown")).isTrue();
        assertThat(supported(ContentRole.DESCRIPTION, "application/json")).isFalse();
    }

    @Test
    void controlCharacterValidationAcceptsUnicodePairsAndSafeWhitespaceOnly() {
        assertThat(unsupported("plain\ntext\r\t")).isFalse();
        assertThat(unsupported("\uD83D\uDE00")).isFalse();
        assertThat(unsupported("\uD83D")).isTrue();
        assertThat(unsupported("\uD83Dx")).isTrue();
        assertThat(unsupported("\uDE00")).isTrue();
        assertThat(unsupported("x\u0001y")).isTrue();
    }

    @Test
    void recordTimesRequireNonBlankOffsetDateTimeText() {
        assertThat(invoke("recordInstant", new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class},
            TextNode.valueOf("2026-07-14T13:00:00+03:00")))
            .isEqualTo(Instant.parse("2026-07-14T10:00:00Z"));
        assertThatThrownBy(() -> invoke("recordInstant",
            new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class}, NullNode.getInstance()))
            .isInstanceOf(SecurityException.class)
            .hasMessage("J3_LOCAL_DEFECT_RECORD_TIME_INVALID");
        assertThatThrownBy(() -> invoke("recordInstant",
            new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class}, TextNode.valueOf(" ")))
            .isInstanceOf(SecurityException.class)
            .hasMessage("J3_LOCAL_DEFECT_RECORD_TIME_INVALID");
        assertThatThrownBy(() -> invoke("recordInstant",
            new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class}, TextNode.valueOf("invalid")))
            .isInstanceOf(SecurityException.class)
            .hasMessage("J3_LOCAL_DEFECT_RECORD_TIME_INVALID");
    }

    @Test
    void scalarDatabaseValuesAndProjectIdsAreStrict() {
        UUID project = UUID.randomUUID();
        assertThat(invoke("projectId", new Class<?>[]{String.class}, project.toString())).isEqualTo(project);
        assertThatThrownBy(() -> invoke("projectId", new Class<?>[]{String.class}, "not-uuid"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("J3_LOCAL_DEFECT_PROJECT_ID_INVALID");

        assertThat(invoke("required", new Class<?>[]{String.class, String.class}, " value ", "field"))
            .isEqualTo("value");
        assertThatThrownBy(() -> invoke("required", new Class<?>[]{String.class, String.class}, null, "field"))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> invoke("required", new Class<?>[]{String.class, String.class}, " ", "field"))
            .isInstanceOf(IllegalStateException.class).hasMessage("field is empty");

        assertThat(invoke("hash", new Class<?>[]{String.class, String.class}, "A".repeat(64), "hash"))
            .isEqualTo("a".repeat(64));
        assertThatThrownBy(() -> invoke("hash", new Class<?>[]{String.class, String.class}, "bad", "hash"))
            .isInstanceOf(IllegalStateException.class).hasMessage("hash is not SHA-256");
    }

    @Test
    void databaseErrorsMapToStableFailureCategories() {
        assertThat(mapDatabase("23505")).isInstanceOf(IllegalStateException.class)
            .hasMessage("J3_LOCAL_DEFECT_IDEMPOTENCY_CONFLICT");
        assertThat(mapDatabase("23503")).isInstanceOf(IllegalStateException.class)
            .hasMessage("J3_LOCAL_DEFECT_WORKSPACE_MISSING");
        assertThat(mapDatabase("42501")).isInstanceOf(SecurityException.class)
            .hasMessage("J3_LOCAL_DEFECT_SCOPE_REJECTED");
        assertThat(mapDatabase(null)).isInstanceOf(IllegalStateException.class)
            .hasMessage("J3_LOCAL_DEFECT_STORAGE_REJECTED");
        assertThat(mapDatabase("99999")).isInstanceOf(IllegalStateException.class)
            .hasMessage("J3_LOCAL_DEFECT_STORAGE_REJECTED");

        R2dbcException cause = databaseError("23505");
        DataAccessException nested = new DataAccessException("outer",
            new IllegalStateException("middle", cause)) { };
        assertThat((RuntimeException) invoke("mapDatabaseError", new Class<?>[]{DataAccessException.class}, nested))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("J3_LOCAL_DEFECT_IDEMPOTENCY_CONFLICT");
        DataAccessException plain = new DataAccessException("plain") { };
        assertThat((RuntimeException) invoke("mapDatabaseError", new Class<?>[]{DataAccessException.class}, plain))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("J3_LOCAL_DEFECT_STORAGE_REJECTED");
    }

    @Test
    void constructorRequiresDatabaseTimeAndArtifactBoundaries() {
        ObjectMapper mapper = new ObjectMapper();
        DatabaseClient database = mock(DatabaseClient.class);
        DefectProtectedArtifactContentPort content = mock(DefectProtectedArtifactContentPort.class);
        assertThatThrownBy(() -> new PlatformIssueDefectTrackerGateway(null, Instant::now, mapper, content))
            .isInstanceOf(NullPointerException.class).hasMessage("databaseClient");
        assertThatThrownBy(() -> new PlatformIssueDefectTrackerGateway(database, null, mapper, content))
            .isInstanceOf(NullPointerException.class).hasMessage("timeSource");
        assertThatThrownBy(() -> new PlatformIssueDefectTrackerGateway(database, Instant::now, mapper, null))
            .isInstanceOf(NullPointerException.class).hasMessage("artifactContentPort");
        assertThat(new PlatformIssueDefectTrackerGateway(database, Instant::now, null, content)).isNotNull();
    }

    private boolean supported(ContentRole role, String mediaType) {
        return (boolean) invoke("supportedMediaType",
            new Class<?>[]{ContentRole.class, String.class}, role, mediaType);
    }

    private boolean unsupported(String value) {
        return (boolean) invoke("hasUnsupportedControlCharacter", new Class<?>[]{String.class}, value);
    }

    private RuntimeException mapDatabase(String state) {
        return (RuntimeException) invoke("mapDatabaseError",
            new Class<?>[]{R2dbcException.class}, databaseError(state));
    }

    private R2dbcException databaseError(String state) {
        R2dbcException error = mock(R2dbcException.class);
        when(error.getSqlState()).thenReturn(state);
        return error;
    }

    private Object invoke(String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = PlatformIssueDefectTrackerGateway.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method.invoke(gateway, arguments);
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
