package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.*;

/** Publishes only an approved exact change set and returns only a durable TMS server receipt. */
@Service
public final class PublishRequirementChangeSetUseCase {

    private static final Duration RETRY_DELAY = Duration.ofSeconds(5);

    private final RequirementJourneyRepository repository;
    private final RequirementJourneyCodec codec;
    private final RequirementTmsPublisher publisher;

    PublishRequirementChangeSetUseCase(
            RequirementJourneyRepository repository,
            ObjectMapper objectMapper,
            Optional<RequirementTmsPublisher> publisher
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.codec = new RequirementJourneyCodec(objectMapper);
        this.publisher = publisher == null ? null : publisher.orElse(null);
    }

    public Mono<PublicationReceipt> publish(PublicationCommand command) {
        return Mono.defer(() -> {
            PublicationCommand value = Objects.requireNonNull(command, "command");
            if (publisher == null) {
                return Mono.error(new RequirementJourneyException(
                        RequirementJourneyFailureCode.TMS_PUBLISHER_UNAVAILABLE,
                        "A real TMS publisher is required; synthetic publication is forbidden"));
            }
            RequirementJourneyCodec.EncodedPublication encoded = codec.encodePublication(value);
            return repository.claimPublication(value, encoded)
                    .flatMap(claim -> switch (claim.status()) {
                        case CONFIRMED -> validateStoredReceipt(encoded.request(), claim.confirmedReceipt());
                        case BUSY -> Mono.error(new RequirementJourneyException(
                                RequirementJourneyFailureCode.PUBLICATION_BUSY,
                                "The exact TMS publication is already owned by another caller"));
                        case CLAIMED -> publishClaimed(value, encoded, claim.claimToken());
                    });
        });
    }

    private Mono<PublicationReceipt> publishClaimed(
            PublicationCommand command,
            RequirementJourneyCodec.EncodedPublication encoded,
            UUID claimToken
    ) {
        Mono<TmsServerConfirmation> response;
        try {
            response = publisher.publish(encoded.request());
        } catch (RuntimeException error) {
            response = Mono.error(error);
        }
        if (response == null) {
            response = Mono.error(rejected("TMS publisher returned no response stream", null));
        }
        return response
                .switchIfEmpty(Mono.error(rejected("TMS server returned no confirmation", null)))
                .flatMap(confirmation -> {
                    validateConfirmation(encoded.request(), confirmation);
                    RequirementJourneyCodec.EncodedPayload receipt = codec.encodeConfirmation(confirmation);
                    return repository.confirmPublication(command, claimToken, confirmation, receipt)
                            .flatMap(stored -> validateStoredReceipt(encoded.request(), stored));
                })
                .onErrorResume(error -> repository.releasePublication(
                                command.publicationId(), claimToken, command.claimOwner(),
                                safeMessage(error), RETRY_DELAY)
                        .onErrorResume(releaseFailure -> Mono.empty())
                        .then(Mono.error(normalize(error))));
    }

    private void validateConfirmation(PublicationRequest request, TmsServerConfirmation confirmation) {
        if (confirmation == null
                || !request.publicationId().equals(confirmation.publicationId())
                || !request.workspaceId().equals(confirmation.workspaceId())
                || !request.journeyId().equals(confirmation.journeyId())
                || !request.changeSetId().equals(confirmation.changeSetId())
                || !request.idempotencyKey().equals(confirmation.idempotencyKey())
                || !request.requestHash().equals(confirmation.requestHash())) {
            throw rejected("TMS confirmation coordinates or exact idempotency key differ", null);
        }
        Map<UUID, ChangeAction> expected = new HashMap<>();
        request.operations().forEach(operation -> expected.put(
                operation.candidateCaseId(), operation.action()));
        Map<UUID, ChangeAction> actual = new HashMap<>();
        confirmation.publishedCases().forEach(item -> actual.put(item.candidateCaseId(), item.action()));
        if (!expected.equals(actual)) {
            throw rejected("TMS confirmation does not cover the exact published test-case set", null);
        }
    }

    private Mono<PublicationReceipt> validateStoredReceipt(
            PublicationRequest request,
            PublicationReceipt receipt
    ) {
        if (receipt == null
                || !request.publicationId().equals(receipt.publicationId())
                || !request.journeyId().equals(receipt.journeyId())
                || !request.changeSetId().equals(receipt.changeSetId())
                || !request.idempotencyKey().equals(receipt.idempotencyKey())
                || !request.requestHash().equals(receipt.requestHash())) {
            return Mono.error(rejected("Stored TMS receipt differs from the exact request", null));
        }
        Map<UUID, ChangeAction> expected = new HashMap<>();
        request.operations().forEach(operation -> expected.put(
                operation.candidateCaseId(), operation.action()));
        Map<UUID, ChangeAction> actual = new HashMap<>();
        receipt.publishedCases().forEach(item -> actual.put(item.candidateCaseId(), item.action()));
        return expected.equals(actual)
                ? Mono.just(receipt)
                : Mono.error(rejected("Stored TMS receipt has an incomplete case set", null));
    }

    private Throwable normalize(Throwable error) {
        return error instanceof RequirementJourneyException
                ? error
                : rejected("TMS publication failed without a verifiable server confirmation", error);
    }

    private RequirementJourneyException rejected(String message, Throwable cause) {
        return new RequirementJourneyException(
                RequirementJourneyFailureCode.PUBLICATION_CONFIRMATION_REJECTED,
                message,
                cause);
    }

    private String safeMessage(Throwable error) {
        return ImprovementContractValues.safeErrorSummary(error);
    }
}
