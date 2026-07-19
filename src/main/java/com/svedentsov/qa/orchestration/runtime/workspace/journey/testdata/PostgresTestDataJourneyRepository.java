package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.R2dbcException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;

/** PostgreSQL-адаптер единого неизменяемого журнала документов J6. */
@Component
public final class PostgresTestDataJourneyRepository implements TestDataJourneyRepository {
    private final DatabaseClient databaseClient;
    private final TestDataHashing hashing;

    public PostgresTestDataJourneyRepository(DatabaseClient databaseClient, ObjectMapper objectMapper) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.hashing = new TestDataHashing(Objects.requireNonNull(objectMapper, "objectMapper"));
    }

    @Override
    public <T extends LifecycleDocument> Mono<T> append(T document) {
        T value = Objects.requireNonNull(document, "document");
        DocumentEnvelope envelope = value.envelope();
        if (!envelope.lifecycleHash().equals(hashing.lifecycleHash(value))) {
            return Mono.error(new TestDataJourneyException(
                TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED,
                "Отпечаток документа J6 не прошёл локальную проверку"));
        }
        TestDataHashing.EncodedDocument encoded = hashing.encode(value);
        DatabaseClient.GenericExecuteSpec query = databaseClient.sql("""
                SELECT stored_hash, created_new
                FROM append_agent_test_data_document(
                    :documentId, :workspaceId, :taskBoardId, :taskId, :tenantId, :projectId,
                    :sessionId, :planId, :parentDocumentId,
                    :kind, :state, :strategy, :sourceClass, :sensitivity, :approvalRequired,
                    :lifecycleHash, :previousHash, :evidenceReceiptHash, :approvalReceiptHash,
                    :retentionExpiresAt, :privacyStatus, :constraintsStatus, :qualityStatus,
                    :cleanupStatus, :idempotencyKey, :documentHash, :documentJson, :createdAt
                )
                """)
            .bind("documentId", envelope.documentId())
            .bind("workspaceId", envelope.scope().workspaceId())
            .bind("taskBoardId", envelope.scope().taskBoardId())
            .bind("taskId", envelope.scope().taskId())
            .bind("tenantId", envelope.scope().tenantId())
            .bind("projectId", envelope.scope().projectId())
            .bind("sessionId", envelope.scope().sessionId())
            .bind("planId", envelope.planId())
            .bind("kind", envelope.kind().name())
            .bind("state", envelope.state().name())
            .bind("strategy", envelope.strategy().name())
            .bind("sourceClass", envelope.sourceClass().name())
            .bind("sensitivity", envelope.sensitivity().name())
            .bind("approvalRequired", envelope.approvalRequired())
            .bind("lifecycleHash", envelope.lifecycleHash())
            .bind("previousHash", envelope.previousHash())
            .bind("evidenceReceiptHash", envelope.evidenceReceiptHash())
            .bind("retentionExpiresAt", envelope.retentionExpiresAt())
            .bind("privacyStatus", envelope.privacyStatus().name())
            .bind("constraintsStatus", envelope.constraintsStatus().name())
            .bind("qualityStatus", envelope.qualityStatus().name())
            .bind("cleanupStatus", envelope.cleanupStatus().name())
            .bind("idempotencyKey", envelope.idempotencyKey())
            .bind("documentHash", encoded.documentHash())
            .bind("documentJson", encoded.json())
            .bind("createdAt", envelope.createdAt());
        query = envelope.parentDocumentId().isPresent()
            ? query.bind("parentDocumentId", envelope.parentDocumentId().orElseThrow())
            : query.bindNull("parentDocumentId", java.util.UUID.class);
        query = envelope.approvalReceiptHash().isPresent()
            ? query.bind("approvalReceiptHash", envelope.approvalReceiptHash().orElseThrow())
            : query.bindNull("approvalReceiptHash", String.class);
        return query.map((row, metadata) -> trim(row.get("stored_hash", String.class)))
            .one()
            .switchIfEmpty(Mono.error(new TestDataJourneyException(
                TestDataFailureCode.STORAGE_UNAVAILABLE,
                "PostgreSQL не подтвердил запись документа J6")))
            .flatMap(storedHash -> storedHash.equals(envelope.lifecycleHash())
                ? Mono.just(value)
                : Mono.error(new TestDataJourneyException(
                    TestDataFailureCode.IDEMPOTENCY_CONFLICT,
                    "Ключ повтора уже связан с другим документом J6")))
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<Void> requireStored(LifecycleDocument document) {
        LifecycleDocument value = Objects.requireNonNull(document, "document");
        DocumentEnvelope envelope = value.envelope();
        TestDataHashing.EncodedDocument encoded = hashing.encode(value);
        if (!envelope.lifecycleHash().equals(hashing.lifecycleHash(value))) {
            return Mono.error(new TestDataJourneyException(
                TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED,
                "Переданный документ J6 изменён после сохранения"));
        }
        return databaseClient.sql("""
                SELECT EXISTS (
                    SELECT 1
                    FROM agent_test_data_lifecycle_documents document
                    WHERE document.document_id = :documentId
                      AND document.workspace_id = :workspaceId
                      AND document.plan_id = :planId
                      AND document.document_kind = :kind
                      AND document.lifecycle_hash = :lifecycleHash
                      AND document.document_hash = :documentHash
                ) AS stored
                """)
            .bind("documentId", envelope.documentId())
            .bind("workspaceId", envelope.scope().workspaceId())
            .bind("planId", envelope.planId())
            .bind("kind", envelope.kind().name())
            .bind("lifecycleHash", envelope.lifecycleHash())
            .bind("documentHash", encoded.documentHash())
            .map((row, metadata) -> Boolean.TRUE.equals(row.get("stored", Boolean.class)))
            .one()
            .switchIfEmpty(Mono.error(new TestDataJourneyException(
                TestDataFailureCode.STORAGE_UNAVAILABLE,
                "Хранилище не подтвердило существование документа J6")))
            .flatMap(stored -> stored
                ? Mono.<Void>empty()
                : Mono.error(new TestDataJourneyException(
                    TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED,
                    "Документ J6 отсутствует в доверенном хранилище или отличается")))
            .onErrorMap(this::mapFailure);
    }

    private Throwable mapFailure(Throwable error) {
        if (error instanceof TestDataJourneyException) {
            return error;
        }
        R2dbcException databaseError = databaseCause(error);
        if (databaseError != null) {
            TestDataFailureCode code = switch (databaseError.getSqlState() == null
                ? "" : databaseError.getSqlState()) {
                case "23505" -> TestDataFailureCode.IDEMPOTENCY_CONFLICT;
                case "23514", "22023" -> TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED;
                case "42501" -> TestDataFailureCode.APPROVAL_SCOPE_MISMATCH;
                default -> TestDataFailureCode.STORAGE_UNAVAILABLE;
            };
            return new TestDataJourneyException(
                code, "PostgreSQL отклонил документ J6: " + code, databaseError);
        }
        return new TestDataJourneyException(
            TestDataFailureCode.STORAGE_UNAVAILABLE,
            "Неизменяемое хранилище J6 недоступно", error);
    }

    private R2dbcException databaseCause(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof R2dbcException databaseError) {
                return databaseError;
            }
            if (current.getCause() == current) {
                return null;
            }
            current = current.getCause();
        }
        return null;
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
