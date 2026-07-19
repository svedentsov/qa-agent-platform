package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.R2dbcException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.*;

@Component
final class PostgresRequirementJourneyRepository implements RequirementJourneyRepository {

    private final DatabaseClient databaseClient;
    private final RequirementJourneyCodec codec;

    PostgresRequirementJourneyRepository(DatabaseClient databaseClient, ObjectMapper objectMapper) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.codec = new RequirementJourneyCodec(objectMapper);
    }

    @Override
    public Mono<PreparedChangeSetSnapshot> findPreparedChangeSet(
            UUID workspaceId,
            UUID journeyId,
            UUID changeSetId,
            Scope scope
    ) {
        UUID exactWorkspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
        UUID exactJourneyId = Objects.requireNonNull(journeyId, "journeyId");
        UUID exactChangeSetId = Objects.requireNonNull(changeSetId, "changeSetId");
        Scope exactScope = Objects.requireNonNull(scope, "scope");
        return databaseClient.sql("""
                        SELECT journey.preparation_hash, journey.preparation_json,
                               change_set.change_set_hash, change_set.change_set_json,
                               latest.state
                        FROM agent_requirement_journeys journey
                        JOIN agent_requirement_change_sets change_set
                          ON change_set.journey_id = journey.id
                        JOIN LATERAL (
                            SELECT event.state
                            FROM agent_requirement_journey_events event
                            WHERE event.journey_id = journey.id
                            ORDER BY event.sequence_no DESC
                            LIMIT 1
                        ) latest ON TRUE
                        WHERE journey.id = :journeyId
                          AND journey.workspace_id = :workspaceId
                          AND change_set.id = :changeSetId
                          AND journey.tenant_id = :tenantId
                          AND journey.project_id = :projectId
                          AND journey.session_id = :sessionId
                        """)
                .bind("journeyId", exactJourneyId)
                .bind("workspaceId", exactWorkspaceId)
                .bind("changeSetId", exactChangeSetId)
                .bind("tenantId", exactScope.tenantId())
                .bind("projectId", exactScope.projectId())
                .bind("sessionId", exactScope.sessionId())
                .map((row, metadata) -> codec.decodePreparedChangeSet(
                        exactWorkspaceId, exactJourneyId, exactChangeSetId, exactScope,
                        JourneyState.valueOf(Objects.requireNonNull(
                                row.get("state", String.class), "state")),
                        row.get("preparation_hash", String.class),
                        row.get("preparation_json", String.class),
                        row.get("change_set_hash", String.class),
                        row.get("change_set_json", String.class)))
                .one()
                .onErrorMap(error -> error instanceof RequirementJourneyException
                        ? error : unavailable("J1 prepared change set could not be read", error));
    }

    @Override
    public Mono<PrepareResult> prepare(
            PrepareCommand command,
            PreparationDecision decision,
            RequirementJourneyCodec.EncodedPreparation encoded
    ) {
        PrepareCommand value = Objects.requireNonNull(command, "command");
        RequirementJourneyCodec.EncodedPayload payload = Objects.requireNonNull(encoded, "encoded").payload();
        return databaseClient.sql("""
                        SELECT journey_id, journey_state, created_new, change_set_id, change_set_hash
                        FROM prepare_agent_requirement_journey(
                            :journeyId, :workspaceId, :requestKey, :payloadHash, :payloadJson,
                            :tenantId, :projectId, :sessionId, :createdBy
                        )
                        """)
                .bind("journeyId", value.journeyId())
                .bind("workspaceId", value.workspaceId())
                .bind("requestKey", value.requestKey())
                .bind("payloadHash", payload.digest())
                .bind("payloadJson", payload.json())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("createdBy", value.createdBy())
                .map((row, metadata) -> new PrepareResult(
                        row.get("journey_id", UUID.class),
                        JourneyState.valueOf(Objects.requireNonNull(
                                row.get("journey_state", String.class), "journey_state")),
                        Boolean.TRUE.equals(row.get("created_new", Boolean.class)),
                        row.get("change_set_id", UUID.class),
                        row.get("change_set_hash", String.class)))
                .one()
                .switchIfEmpty(Mono.error(unavailable("J1 preparation returned no durable row", null)))
                .onErrorMap(this::mapPreparationFailure);
    }

    @Override
    public Mono<ApprovalResult> approve(
            VerifiedServerApproval approval,
            RequirementJourneyCodec.EncodedPayload encoded
    ) {
        RequirementJourneyCodec.EncodedPayload payload = Objects.requireNonNull(encoded, "encoded");
        return databaseClient.sql("""
                        SELECT approval_id, accepted_new, journey_state
                        FROM approve_agent_requirement_change_set(:approvalHash, :approvalJson)
                        """)
                .bind("approvalHash", payload.digest())
                .bind("approvalJson", payload.json())
                .map((row, metadata) -> new ApprovalResult(
                        row.get("approval_id", UUID.class),
                        Boolean.TRUE.equals(row.get("accepted_new", Boolean.class)),
                        JourneyState.valueOf(Objects.requireNonNull(
                                row.get("journey_state", String.class), "journey_state"))))
                .one()
                .switchIfEmpty(Mono.error(unavailable("J1 approval returned no durable row", null)))
                .onErrorMap(this::mapApprovalFailure);
    }

    @Override
    public Mono<PublicationClaim> claimPublication(
            PublicationCommand command,
            RequirementJourneyCodec.EncodedPublication encoded
    ) {
        PublicationCommand value = Objects.requireNonNull(command, "command");
        RequirementJourneyCodec.EncodedPayload payload = Objects.requireNonNull(encoded, "encoded").payload();
        int leaseSeconds = Math.toIntExact(value.claimTtl().toSeconds());
        return databaseClient.sql("""
                        SELECT publication_id, claim_status, claim_token, confirmation_json
                        FROM claim_agent_requirement_tms_publication(
                            :publicationId, :workspaceId, :journeyId, :changeSetId,
                            :idempotencyKey, :requestHash, :requestJson,
                            :tenantId, :projectId, :sessionId, :claimOwner, :leaseSeconds
                        )
                        """)
                .bind("publicationId", value.publicationId())
                .bind("workspaceId", value.workspaceId())
                .bind("journeyId", value.journeyId())
                .bind("changeSetId", value.changeSet().changeSetId())
                .bind("idempotencyKey", value.idempotencyKey())
                .bind("requestHash", payload.digest())
                .bind("requestJson", payload.json())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("claimOwner", value.claimOwner())
                .bind("leaseSeconds", leaseSeconds)
                .map((row, metadata) -> {
                    PublicationClaimStatus status = PublicationClaimStatus.valueOf(
                            Objects.requireNonNull(row.get("claim_status", String.class), "claim_status"));
                    String confirmation = row.get("confirmation_json", String.class);
                    return new PublicationClaim(
                            row.get("publication_id", UUID.class),
                            status,
                            row.get("claim_token", UUID.class),
                            status == PublicationClaimStatus.CONFIRMED
                                    ? codec.decodeReceipt(confirmation) : null);
                })
                .one()
                .switchIfEmpty(Mono.error(unavailable("J1 publication claim returned no durable row", null)))
                .onErrorMap(this::mapPublicationClaimFailure);
    }

    @Override
    public Mono<PublicationReceipt> confirmPublication(
            PublicationCommand command,
            UUID claimToken,
            TmsServerConfirmation confirmation,
            RequirementJourneyCodec.EncodedPayload encoded
    ) {
        RequirementJourneyCodec.EncodedPayload payload = Objects.requireNonNull(encoded, "encoded");
        return databaseClient.sql("""
                        SELECT receipt_id, accepted_new, confirmation_json
                        FROM confirm_agent_requirement_tms_publication(
                            :claimToken, :confirmationHash, :confirmationJson
                        )
                        """)
                .bind("claimToken", Objects.requireNonNull(claimToken, "claimToken"))
                .bind("confirmationHash", payload.digest())
                .bind("confirmationJson", payload.json())
                .map((row, metadata) -> codec.decodeReceipt(
                        row.get("confirmation_json", String.class)))
                .one()
                .switchIfEmpty(Mono.error(unavailable("J1 TMS confirmation returned no durable receipt", null)))
                .onErrorMap(this::mapConfirmationFailure);
    }

    @Override
    public Mono<Boolean> releasePublication(
            UUID publicationId,
            UUID claimToken,
            String claimOwner,
            String error,
            Duration retryDelay
    ) {
        int seconds = retrySeconds(retryDelay);
        String message = error == null || error.isBlank() ? "TMS publication failed"
                : error.substring(0, Math.min(2_000, error.length()));
        return databaseClient.sql("""
                        SELECT release_agent_requirement_tms_publication(
                            :publicationId, :claimToken, :claimOwner, :error, :retrySeconds
                        ) AS released
                        """)
                .bind("publicationId", Objects.requireNonNull(publicationId, "publicationId"))
                .bind("claimToken", Objects.requireNonNull(claimToken, "claimToken"))
                .bind("claimOwner", text(claimOwner, "claimOwner", 160))
                .bind("error", message)
                .bind("retrySeconds", seconds)
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("released", Boolean.class)))
                .one()
                .defaultIfEmpty(false)
                .onErrorMap(errorValue -> unavailable("J1 publication claim could not be released", errorValue));
    }

    private Throwable mapPreparationFailure(Throwable error) {
        if (error instanceof RequirementJourneyException) {
            return error;
        }
        return switch (sqlState(error)) {
            case "22023" -> failure(RequirementJourneyFailureCode.INVALID_COMMAND,
                    "J1 preparation payload was rejected", error);
            case "23505" -> failure(RequirementJourneyFailureCode.IDEMPOTENCY_CONFLICT,
                    "J1 preparation key is bound to different input", error);
            case "42501" -> failure(RequirementJourneyFailureCode.SCOPE_MISMATCH,
                    "J1 workspace task-board scope differs", error);
            case "55000" -> failure(RequirementJourneyFailureCode.WORKSPACE_UNAVAILABLE,
                    "J1 workspace or its task board is unavailable", error);
            default -> unavailable("J1 preparation could not be stored", error);
        };
    }

    private Throwable mapApprovalFailure(Throwable error) {
        if (error instanceof RequirementJourneyException) {
            return error;
        }
        return switch (sqlState(error)) {
            case "22023" -> failure(RequirementJourneyFailureCode.APPROVAL_REJECTED,
                    "J1 server approval has an invalid typed form", error);
            case "P4111" -> failure(RequirementJourneyFailureCode.APPROVAL_EXPIRED,
                    "J1 server approval is invalid or expired", error);
            case "23505" -> failure(RequirementJourneyFailureCode.IDEMPOTENCY_CONFLICT,
                    "J1 change set already has a different approval", error);
            case "55001" -> failure(RequirementJourneyFailureCode.STATE_CONFLICT,
                    "J1 change set is not ready for approval", error);
            default -> unavailable("J1 approval could not be stored", error);
        };
    }

    private Throwable mapPublicationClaimFailure(Throwable error) {
        if (error instanceof RequirementJourneyException) {
            return error;
        }
        return switch (sqlState(error)) {
            case "22023" -> failure(RequirementJourneyFailureCode.INVALID_COMMAND,
                    "J1 TMS request differs from the approved change set", error);
            case "P4111" -> failure(RequirementJourneyFailureCode.APPROVAL_EXPIRED,
                    "J1 publication has no valid server approval", error);
            case "23505" -> failure(RequirementJourneyFailureCode.IDEMPOTENCY_CONFLICT,
                    "J1 TMS idempotency key is bound to different input", error);
            default -> unavailable("J1 TMS publication could not be claimed", error);
        };
    }

    private Throwable mapConfirmationFailure(Throwable error) {
        if (error instanceof RequirementJourneyException) {
            return error;
        }
        return switch (sqlState(error)) {
            case "22023", "P4112" -> failure(
                    RequirementJourneyFailureCode.PUBLICATION_CONFIRMATION_REJECTED,
                    "TMS server confirmation differs from the exact request", error);
            case "23505" -> failure(RequirementJourneyFailureCode.IDEMPOTENCY_CONFLICT,
                    "J1 publication already has a different TMS receipt", error);
            case "55000" -> failure(RequirementJourneyFailureCode.STALE_PUBLICATION_CLAIM,
                    "J1 TMS publication claim expired or was fenced", error);
            default -> unavailable("J1 TMS confirmation could not be stored", error);
        };
    }

    private int retrySeconds(Duration delay) {
        if (delay == null || delay.isNegative() || delay.isZero()
                || delay.toSeconds() < 1 || delay.toSeconds() > 3_600) {
            throw failure(RequirementJourneyFailureCode.INVALID_COMMAND,
                    "retryDelay must be in 1..3600 seconds", null);
        }
        return Math.toIntExact(delay.toSeconds());
    }

    private String text(String value, String field, int max) {
        String result = value == null ? "" : value.trim();
        if (result.isEmpty() || result.length() > max) {
            throw failure(RequirementJourneyFailureCode.INVALID_COMMAND,
                    field + " must contain 1.." + max + " characters", null);
        }
        return result;
    }

    private String sqlState(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < 16; depth++) {
            if (current instanceof R2dbcException database && database.getSqlState() != null) {
                return database.getSqlState();
            }
            current = current.getCause();
        }
        return "";
    }

    private RequirementJourneyException failure(
            RequirementJourneyFailureCode code,
            String message,
            Throwable cause
    ) {
        return new RequirementJourneyException(code, message, cause);
    }

    private RequirementJourneyException unavailable(String message, Throwable cause) {
        return failure(RequirementJourneyFailureCode.REPOSITORY_UNAVAILABLE, message, cause);
    }
}
