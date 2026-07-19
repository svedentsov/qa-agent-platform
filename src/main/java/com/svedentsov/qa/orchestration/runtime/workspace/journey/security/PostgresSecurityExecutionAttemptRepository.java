package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityExecutionAttemptRepository.Attempt;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityExecutionAttemptRepository.State;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.AuthoritativeSecurityExecution;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityExecutionHandle;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityExecutionRequest;

/** PostgreSQL implementation of the V392 recoverable external-attempt ledger. */
@Component
public final class PostgresSecurityExecutionAttemptRepository
    implements SecurityExecutionAttemptRepository {

    private final DatabaseClient database;
    private final SecurityExecutionAttemptCodec codec;

    public PostgresSecurityExecutionAttemptRepository(
        DatabaseClient database,
        ObjectMapper objectMapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.codec = new SecurityExecutionAttemptCodec(objectMapper);
    }

    @Override
    public Mono<Attempt> reserve(SecurityExecutionRequest request, Instant reservedAt) {
        SecurityExecutionRequest value = Objects.requireNonNull(request, "request");
        Instant at = Objects.requireNonNull(reservedAt, "reservedAt");
        SecurityExecutionAttemptCodec.Encoded encoded = codec.encode(value);
        return map(database.sql("""
                SELECT state, request_hash, request_json::TEXT AS request_json,
                       handle_hash, handle_json::TEXT AS handle_json,
                       official_hash, official_json::TEXT AS official_json,
                       created_at, updated_at
                FROM reserve_workspace_security_execution_attempt(
                    :requestId, :idempotencyKey, :bindingHash,
                    :requestHash, CAST(:requestJson AS JSONB), :reservedAt
                )
                """)
            .bind("requestId", value.requestId())
            .bind("idempotencyKey", value.idempotencyKey())
            .bind("bindingHash", value.binding().bindingHash())
            .bind("requestHash", encoded.hash())
            .bind("requestJson", encoded.json())
            .bind("reservedAt", at));
    }

    @Override
    public Mono<Attempt> recordHandle(
        SecurityExecutionRequest request,
        SecurityExecutionHandle handle,
        Instant recordedAt
    ) {
        SecurityExecutionRequest exactRequest = Objects.requireNonNull(request, "request");
        SecurityExecutionHandle exactHandle = Objects.requireNonNull(handle, "handle");
        SecurityExecutionAttemptCodec.Encoded requestEncoded = codec.encode(exactRequest);
        SecurityExecutionAttemptCodec.Encoded handleEncoded = codec.encode(exactHandle);
        return map(database.sql("""
                SELECT state, request_hash, request_json::TEXT AS request_json,
                       handle_hash, handle_json::TEXT AS handle_json,
                       official_hash, official_json::TEXT AS official_json,
                       created_at, updated_at
                FROM record_workspace_security_execution_handle(
                    :requestId, :requestHash, :bindingHash,
                    :provider, :project, :externalRunId,
                    :handleHash, CAST(:handleJson AS JSONB), :recordedAt
                )
                """)
            .bind("requestId", exactRequest.requestId())
            .bind("requestHash", requestEncoded.hash())
            .bind("bindingHash", exactRequest.binding().bindingHash())
            .bind("provider", exactHandle.provider())
            .bind("project", exactHandle.project())
            .bind("externalRunId", exactHandle.externalRunId())
            .bind("handleHash", handleEncoded.hash())
            .bind("handleJson", handleEncoded.json())
            .bind("recordedAt", Objects.requireNonNull(recordedAt, "recordedAt")));
    }

    @Override
    public Mono<Attempt> recordOfficial(
        SecurityExecutionRequest request,
        SecurityExecutionHandle handle,
        AuthoritativeSecurityExecution official,
        Instant recordedAt
    ) {
        SecurityExecutionRequest exactRequest = Objects.requireNonNull(request, "request");
        SecurityExecutionHandle exactHandle = Objects.requireNonNull(handle, "handle");
        AuthoritativeSecurityExecution exactOfficial = Objects.requireNonNull(official, "official");
        if (!exactHandle.equals(exactOfficial.handle())
            || !exactRequest.binding().equals(exactOfficial.binding())) {
            return Mono.error(new SecurityException(
                "J5_EXECUTION_OFFICIAL_BINDING_INVALID"));
        }
        SecurityExecutionAttemptCodec.Encoded requestEncoded = codec.encode(exactRequest);
        SecurityExecutionAttemptCodec.Encoded handleEncoded = codec.encode(exactHandle);
        SecurityExecutionAttemptCodec.Encoded officialEncoded = codec.encode(exactOfficial);
        return map(database.sql("""
                SELECT state, request_hash, request_json::TEXT AS request_json,
                       handle_hash, handle_json::TEXT AS handle_json,
                       official_hash, official_json::TEXT AS official_json,
                       created_at, updated_at
                FROM record_workspace_security_execution_official(
                    :requestId, :requestHash, :bindingHash, :handleHash,
                    :resultDigest, :officialHash,
                    CAST(:officialJson AS JSONB), :recordedAt
                )
                """)
            .bind("requestId", exactRequest.requestId())
            .bind("requestHash", requestEncoded.hash())
            .bind("bindingHash", exactRequest.binding().bindingHash())
            .bind("handleHash", handleEncoded.hash())
            .bind("resultDigest", exactOfficial.resultDigest())
            .bind("officialHash", officialEncoded.hash())
            .bind("officialJson", officialEncoded.json())
            .bind("recordedAt", Objects.requireNonNull(recordedAt, "recordedAt")));
    }

    @Override
    public Mono<Attempt> findByHandle(SecurityExecutionHandle handle) {
        SecurityExecutionHandle value = Objects.requireNonNull(handle, "handle");
        SecurityExecutionAttemptCodec.Encoded encoded = codec.encode(value);
        return map(database.sql("""
                SELECT state, request_hash, request_json::TEXT AS request_json,
                       handle_hash, handle_json::TEXT AS handle_json,
                       official_hash, official_json::TEXT AS official_json,
                       created_at, updated_at
                FROM agent_workspace_security_execution_attempts
                WHERE provider = :provider
                  AND external_project = :project
                  AND external_run_id = :externalRunId
                  AND handle_hash = :handleHash
                """)
            .bind("provider", value.provider())
            .bind("project", value.project())
            .bind("externalRunId", value.externalRunId())
            .bind("handleHash", encoded.hash()));
    }

    private Mono<Attempt> map(DatabaseClient.GenericExecuteSpec query) {
        return query.map((row, metadata) -> new StoredRow(
                text(row.get("state", String.class)),
                text(row.get("request_hash", String.class)),
                row.get("request_json", String.class),
                text(row.get("handle_hash", String.class)),
                row.get("handle_json", String.class),
                text(row.get("official_hash", String.class)),
                row.get("official_json", String.class),
                row.get("created_at", Instant.class),
                row.get("updated_at", Instant.class)))
            .one()
            .map(this::decodeAndVerify);
    }

    private Attempt decodeAndVerify(StoredRow row) {
        SecurityExecutionRequest request = codec.request(required(row.requestJson(),
            "J5_EXECUTION_ATTEMPT_REQUEST_MISSING"));
        if (!codec.encode(request).hash().equals(row.requestHash())) {
            throw new SecurityException("J5_EXECUTION_ATTEMPT_REQUEST_HASH_INVALID");
        }
        Optional<SecurityExecutionHandle> handle = optional(row.handleJson()).map(codec::handle);
        if (handle.isPresent()
            && !codec.encode(handle.orElseThrow()).hash().equals(row.handleHash())) {
            throw new SecurityException("J5_EXECUTION_ATTEMPT_HANDLE_HASH_INVALID");
        }
        Optional<AuthoritativeSecurityExecution> official = optional(row.officialJson())
            .map(codec::official);
        if (official.isPresent()
            && !codec.encode(official.orElseThrow()).hash().equals(row.officialHash())) {
            throw new SecurityException("J5_EXECUTION_ATTEMPT_OFFICIAL_HASH_INVALID");
        }
        if (handle.isPresent() && !request.binding().bindingHash()
            .equals(handle.orElseThrow().requestBindingHash())) {
            throw new SecurityException("J5_EXECUTION_ATTEMPT_HANDLE_BINDING_INVALID");
        }
        if (official.isPresent()
            && (!handle.orElseThrow().equals(official.orElseThrow().handle())
                || !request.binding().equals(official.orElseThrow().binding()))) {
            throw new SecurityException("J5_EXECUTION_ATTEMPT_OFFICIAL_BINDING_INVALID");
        }
        return new Attempt(request, State.valueOf(row.state()), handle, official,
            Objects.requireNonNull(row.createdAt(), "created_at"),
            Objects.requireNonNull(row.updatedAt(), "updated_at"));
    }

    private String text(String value) {
        return value == null ? "" : value.trim();
    }

    private String required(String value, String code) {
        if (value == null || value.isBlank()) {
            throw new SecurityException(code);
        }
        return value;
    }

    private Optional<String> optional(String value) {
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(value);
    }

    private record StoredRow(
        String state,
        String requestHash,
        String requestJson,
        String handleHash,
        String handleJson,
        String officialHash,
        String officialJson,
        Instant createdAt,
        Instant updatedAt
    ) {
    }
}
