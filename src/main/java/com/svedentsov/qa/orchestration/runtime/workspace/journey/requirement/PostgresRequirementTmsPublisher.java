package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.ChangeAction;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.ChangeOperation;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.PublicationRequest;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.TmsServerConfirmation;

/**
 * Transactional publisher for the platform's real TMS tables.
 *
 * <p>The database function re-reads the exact request already claimed by the J1
 * publication repository. It writes {@code test_cases} and its immutable server
 * receipt in one transaction, so a process restart can only observe all writes or
 * none of them.</p>
 */
@Component
public final class PostgresRequirementTmsPublisher implements RequirementTmsPublisher {

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;

    public PostgresRequirementTmsPublisher(
            DatabaseClient databaseClient,
            ObjectMapper objectMapper
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules()
                : objectMapper;
        this.objectMapper = source.copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature());
    }

    @Override
    public Mono<TmsServerConfirmation> publish(PublicationRequest request) {
        PublicationRequest exact = Objects.requireNonNull(request, "request");
        return databaseClient.sql("""
                        SELECT publish_requirement_change_set_to_local_tms(
                            :publicationId, :requestHash
                        ) AS confirmation_json
                        """)
                .bind("publicationId", exact.publicationId())
                .bind("requestHash", exact.requestHash())
                .map((row, metadata) -> row.get("confirmation_json", String.class))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J1_LOCAL_TMS_CONFIRMATION_MISSING")))
                .map(this::decode)
                .map(confirmation -> validate(exact, confirmation));
    }

    private TmsServerConfirmation decode(String json) {
        try {
            if (json == null || json.isBlank()) {
                throw new IllegalArgumentException("J1_LOCAL_TMS_CONFIRMATION_EMPTY");
            }
            return objectMapper.readValue(json, TmsServerConfirmation.class);
        } catch (Exception error) {
            throw new IllegalStateException("J1_LOCAL_TMS_CONFIRMATION_INVALID", error);
        }
    }

    private TmsServerConfirmation validate(
            PublicationRequest request,
            TmsServerConfirmation confirmation
    ) {
        if (!request.publicationId().equals(confirmation.publicationId())
                || !request.workspaceId().equals(confirmation.workspaceId())
                || !request.journeyId().equals(confirmation.journeyId())
                || !request.changeSetId().equals(confirmation.changeSetId())
                || !request.idempotencyKey().equals(confirmation.idempotencyKey())
                || !request.requestHash().equals(confirmation.requestHash())
                || !"qa-agent-platform-tms-v1".equals(confirmation.serverId())
                || !("local-tms:" + confirmation.receiptId())
                        .equals(confirmation.serverReceiptId())) {
            throw new IllegalStateException("J1_LOCAL_TMS_CONFIRMATION_SUBSTITUTED");
        }
        if (request.operations().size() != confirmation.publishedCases().size()) {
            throw new IllegalStateException("J1_LOCAL_TMS_CONFIRMATION_INCOMPLETE");
        }
        for (int index = 0; index < request.operations().size(); index++) {
            ChangeOperation expected = request.operations().get(index);
            var actual = confirmation.publishedCases().get(index);
            try {
                UUID remoteId = UUID.fromString(actual.remoteCaseId());
                long revision = Long.parseLong(actual.remoteRevision());
                if (!expected.candidateCaseId().equals(actual.candidateCaseId())
                        || expected.action() != actual.action()
                        || revision < 1
                        || (expected.action() == ChangeAction.UPDATE
                            && !UUID.fromString(expected.targetTmsCaseId())
                                    .equals(remoteId))) {
                    throw new IllegalStateException(
                            "J1_LOCAL_TMS_CONFIRMATION_SUBSTITUTED_CASE");
                }
            } catch (IllegalArgumentException error) {
                throw new IllegalStateException(
                        "J1_LOCAL_TMS_CONFIRMATION_INVALID_CASE_COORDINATES", error);
            }
        }
        return confirmation;
    }
}
