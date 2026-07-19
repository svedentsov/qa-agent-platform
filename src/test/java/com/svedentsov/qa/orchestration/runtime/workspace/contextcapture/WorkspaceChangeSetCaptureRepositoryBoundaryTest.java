package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class WorkspaceChangeSetCaptureRepositoryBoundaryTest {
    private static final Instant OBSERVED_AT = Instant.parse("2026-07-14T10:00:00Z");
    private static final String BASE_COMMIT = "b".repeat(40);
    private static final String HEAD_COMMIT = "c".repeat(40);
    private static final String CONTENT_HASH = "d".repeat(64);

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final PostgresWorkspaceChangeSetCaptureRepository repository =
        new PostgresWorkspaceChangeSetCaptureRepository(mock(DatabaseClient.class), mapper);

    @Test
    void mapsEverySupportedTaskStatusAndRejectsUnknownStatus() {
        assertThat(invoke("status", new Class<?>[]{String.class}, "QUEUED")).isEqualTo(CaptureStatus.QUEUED);
        assertThat(invoke("status", new Class<?>[]{String.class}, "CLAIMED")).isEqualTo(CaptureStatus.RUNNING);
        assertThat(invoke("status", new Class<?>[]{String.class}, "RUNNING")).isEqualTo(CaptureStatus.RUNNING);
        assertThat(invoke("status", new Class<?>[]{String.class}, "SUCCEEDED")).isEqualTo(CaptureStatus.SUCCEEDED);
        assertThat(invoke("status", new Class<?>[]{String.class}, "CANCELLED")).isEqualTo(CaptureStatus.CANCELLED);
        assertThat(invoke("status", new Class<?>[]{String.class}, "TIMED_OUT")).isEqualTo(CaptureStatus.TIMED_OUT);
        assertThat(invoke("status", new Class<?>[]{String.class}, "SKIPPED")).isEqualTo(CaptureStatus.SKIPPED);
        assertThat(invoke("status", new Class<?>[]{String.class}, "FAILED")).isEqualTo(CaptureStatus.FAILED);
        assertThat(invoke("status", new Class<?>[]{String.class}, "BLOCKED")).isEqualTo(CaptureStatus.FAILED);
        assertThatThrownBy(() -> invoke("status", new Class<?>[]{String.class}, "PAUSED"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("CONTEXT_CAPTURE_TASK_STATUS_UNSUPPORTED:PAUSED");
    }

    @Test
    void rereadsACompleteSuccessfulChain() {
        CaptureView view = view(validRow());

        assertThat(view.status()).isEqualTo(CaptureStatus.SUCCEEDED);
        assertThat(view.baseCommit()).contains(BASE_COMMIT);
        assertThat(view.headCommit()).contains(HEAD_COMMIT);
        assertThat(view.observedAt()).contains(OBSERVED_AT);
        assertThat(view.evidenceHash()).contains(validRow().evidenceHash);
        assertThat(view.contextClaim()).isPresent();
        assertThat(view.failureCode()).isEmpty();
    }

    @Test
    void rejectsEachBrokenSuccessChainLink() {
        assertIncomplete(rowWith(r -> r.receiptOutcome = "FAILED"));
        assertIncomplete(rowWith(r -> r.artifactId = null));
        assertIncomplete(rowWith(r -> r.evidenceId = null));
        assertIncomplete(rowWith(r -> r.artifactType = FAILURE_ARTIFACT_TYPE));
        assertIncomplete(rowWith(r -> r.evidenceIntegrity = "UNKNOWN"));
        assertIncomplete(rowWith(r -> r.evidenceKind = "EXECUTION"));
        assertIncomplete(rowWith(r -> r.evidenceContentHash = "e".repeat(64)));
        assertIncomplete(rowWith(r -> r.completedAt = null));
    }

    @Test
    void rejectsEveryArtifactCoordinateMismatch() {
        assertRereadMismatch(payload(p -> p.remove("headCommit")));
        assertRereadMismatch("[]");
        assertRereadMismatch(payload(p -> p.put("extra", "value")));
        assertRereadMismatch(payload(p -> p.put("schemaVersion", "v2")));
        assertRereadMismatch(payload(p -> p.put("repositoryId", "other")));
        assertRereadMismatch(payload(p -> p.put("baseRef", "other")));
        assertRereadMismatch(payload(p -> p.put("headRef", "other")));
    }

    @Test
    void rejectsMissingTextInvalidTimeAndEvidenceHash() {
        assertThatThrownBy(() -> view(rowWith(r -> r.artifactPayload = payload(
            p -> p.putNull("baseCommit")))))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("CONTEXT_CAPTURE_FIELD_MISSING:baseCommit");
        assertThatThrownBy(() -> view(rowWith(r -> r.artifactPayload = payload(
            p -> p.put("observedAt", "not-an-instant")))))
            .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> view(rowWith(r -> r.artifactPayload = payload(
            p -> p.put("evidenceHash", "f".repeat(64))))))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("CONTEXT_CAPTURE_EVIDENCE_HASH_MISMATCH");
        assertThatThrownBy(() -> view(rowWith(r -> r.artifactPayload = "{")))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("CONTEXT_CAPTURE_ARTIFACT_REREAD_FAILED");
    }

    @Test
    void extractsStableFailureArtifactAndFallsBackSafely() {
        RowData failed = validRow();
        failed.taskStatus = "FAILED";
        failed.artifactType = FAILURE_ARTIFACT_TYPE;
        failed.artifactPayload = "{\"schemaVersion\":\"qa-context-capture-failure-v1\",\"failureCode\":\"GIT_FAILED\"}";
        failed.blockedReason = "fallback";
        CaptureView exact = view(failed);
        assertThat(exact.failureCode()).contains("GIT_FAILED");
        assertThat(exact.completedAt()).contains(failed.completedAt);

        assertThat(failureCode(rowWith(r -> {
            r.artifactType = CHANGE_SET_ARTIFACT_TYPE;
            r.blockedReason = " blocked ";
        }))).isEqualTo(" blocked ");
        assertThat(failureCode(rowWith(r -> {
            r.artifactType = FAILURE_ARTIFACT_TYPE;
            r.artifactPayload = null;
            r.blockedReason = null;
        }))).isNull();
        assertThat(failureCode(rowWith(r -> {
            r.artifactType = FAILURE_ARTIFACT_TYPE;
            r.artifactPayload = "[]";
            r.blockedReason = "";
        }))).isNull();
        assertThat(failureCode(rowWith(r -> {
            r.artifactType = FAILURE_ARTIFACT_TYPE;
            r.artifactPayload = "{\"schemaVersion\":\"wrong\",\"failureCode\":\"X\"}";
            r.blockedReason = "fallback";
        }))).isEqualTo("fallback");
        assertThat(failureCode(rowWith(r -> {
            r.artifactType = FAILURE_ARTIFACT_TYPE;
            r.artifactPayload = "{";
            r.blockedReason = "parser-fallback";
        }))).isEqualTo("parser-fallback");
    }

    @Test
    void validatesPureHelpersAndRecoveryLimits() {
        ObjectNode node = mapper.createObjectNode().put("value", " text ").put("blank", " ");
        assertThat(invoke("text", new Class<?>[]{JsonNode.class, String.class}, node, "value"))
            .isEqualTo(" text ");
        assertThatThrownBy(() -> invoke("text", new Class<?>[]{JsonNode.class, String.class}, node, "missing"))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> invoke("text", new Class<?>[]{JsonNode.class, String.class}, node, "blank"))
            .isInstanceOf(IllegalStateException.class);

        assertThat(required("value", "field")).isEqualTo("value");
        assertThatThrownBy(() -> required(null, "field"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("CONTEXT_CAPTURE_DATABASE_VALUE_MISSING:field");

        assertThatThrownBy(() -> repository.findQueuedTaskIds(0).blockLast())
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> repository.findQueuedTaskIds(101).blockLast())
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> repository.recoverStaleTaskIds(0).blockLast())
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> repository.recoverStaleTaskIds(101).blockLast())
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void constructorRequiresBothDependencies() {
        assertThatThrownBy(() -> new PostgresWorkspaceChangeSetCaptureRepository(null, mapper))
            .isInstanceOf(NullPointerException.class)
            .hasMessage("databaseClient");
        assertThatThrownBy(() -> new PostgresWorkspaceChangeSetCaptureRepository(mock(DatabaseClient.class), null))
            .isInstanceOf(NullPointerException.class)
            .hasMessage("objectMapper");
    }

    private void assertIncomplete(RowData row) {
        assertThatThrownBy(() -> view(row))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("CONTEXT_CAPTURE_SUCCESS_CHAIN_INCOMPLETE");
    }

    private void assertRereadMismatch(String payload) {
        assertThatThrownBy(() -> view(rowWith(r -> r.artifactPayload = payload)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("CONTEXT_CAPTURE_ARTIFACT_REREAD_MISMATCH");
    }

    private CaptureView view(RowData data) {
        Object row = row(data);
        return (CaptureView) invoke("view", new Class<?>[]{row.getClass()}, row);
    }

    private String failureCode(RowData data) {
        Object row = row(data);
        return (String) invoke("failureCode", new Class<?>[]{row.getClass()}, row);
    }

    private RowData rowWith(java.util.function.Consumer<RowData> mutation) {
        RowData row = validRow();
        mutation.accept(row);
        return row;
    }

    private RowData validRow() {
        RowData row = new RowData();
        row.captureId = new UUID(0, 1);
        row.workspaceId = new UUID(0, 2);
        row.repositoryId = "local:repository";
        row.baseRef = "main";
        row.headRef = "feature";
        row.requestedBy = "qa-user";
        row.requestHash = "a".repeat(64);
        row.createdAt = OBSERVED_AT.minusSeconds(5);
        row.taskStatus = "SUCCEEDED";
        row.blockedReason = null;
        row.receiptOutcome = "SUCCEEDED";
        row.completedAt = OBSERVED_AT.plusSeconds(1);
        row.artifactId = new UUID(0, 3);
        row.artifactType = CHANGE_SET_ARTIFACT_TYPE;
        row.artifactHash = CONTENT_HASH;
        row.evidenceId = new UUID(0, 4);
        row.evidenceContentHash = CONTENT_HASH;
        row.evidenceIntegrity = "VERIFIED";
        row.evidenceKind = "CONTEXT";
        row.evidenceHash = WorkspaceChangeSetCaptureHashing.evidenceHash(
            row.requestHash, BASE_COMMIT, HEAD_COMMIT, OBSERVED_AT);
        row.artifactPayload = payload(p -> { });
        return row;
    }

    private String payload(java.util.function.Consumer<ObjectNode> mutation) {
        ObjectNode payload = mapper.createObjectNode()
            .put("schemaVersion", "qa-context-change-set-v1")
            .put("repositoryId", "local:repository")
            .put("baseRef", "main")
            .put("baseCommit", BASE_COMMIT)
            .put("headRef", "feature")
            .put("headCommit", HEAD_COMMIT)
            .put("observedAt", OBSERVED_AT.toString())
            .put("evidenceHash", WorkspaceChangeSetCaptureHashing.evidenceHash(
                "a".repeat(64), BASE_COMMIT, HEAD_COMMIT, OBSERVED_AT));
        mutation.accept(payload);
        return payload.toString();
    }

    private Object row(RowData r) {
        try {
            Class<?> type = java.util.Arrays.stream(PostgresWorkspaceChangeSetCaptureRepository.class
                    .getDeclaredClasses())
                .filter(candidate -> candidate.getSimpleName().equals("CaptureRow"))
                .findFirst()
                .orElseThrow();
            Constructor<?> constructor = type.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            return constructor.newInstance(
                r.captureId, r.workspaceId, r.repositoryId, r.baseRef, r.headRef, r.requestedBy,
                r.requestHash, r.createdAt, r.taskStatus, r.blockedReason, r.receiptOutcome,
                r.completedAt, r.artifactId, r.artifactType, r.artifactHash, r.artifactPayload,
                r.evidenceId, r.evidenceContentHash, r.evidenceIntegrity, r.evidenceKind);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private Object invoke(String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = PostgresWorkspaceChangeSetCaptureRepository.class
                .getDeclaredMethod(name, parameterTypes);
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

    @SuppressWarnings("unchecked")
    private static <T> T required(T value, String field) {
        try {
            Method method = PostgresWorkspaceChangeSetCaptureRepository.class
                .getDeclaredMethod("required", Object.class, String.class);
            method.setAccessible(true);
            return (T) method.invoke(null, value, field);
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

    private static final class RowData {
        UUID captureId;
        UUID workspaceId;
        String repositoryId;
        String baseRef;
        String headRef;
        String requestedBy;
        String requestHash;
        Instant createdAt;
        String taskStatus;
        String blockedReason;
        String receiptOutcome;
        Instant completedAt;
        UUID artifactId;
        String artifactType;
        String artifactHash;
        String artifactPayload;
        UUID evidenceId;
        String evidenceContentHash;
        String evidenceIntegrity;
        String evidenceKind;
        String evidenceHash;
    }
}
