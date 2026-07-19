package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Optional;

/** Persists approval only after a trusted server verifier confirms the exact change set and scope. */
@Service
public final class ApproveRequirementChangeSetUseCase {

    private final RequirementJourneyRepository repository;
    private final RequirementJourneyCodec codec;
    private final RequirementPublicationApprovalVerifier verifier;

    ApproveRequirementChangeSetUseCase(
            RequirementJourneyRepository repository,
            ObjectMapper objectMapper,
            Optional<RequirementPublicationApprovalVerifier> verifier
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.codec = new RequirementJourneyCodec(objectMapper);
        this.verifier = verifier == null ? null : verifier.orElse(null);
    }

    public Mono<RequirementJourneyContracts.ApprovalResult> approve(
            RequirementJourneyContracts.ServerApprovalClaim claim
    ) {
        return Mono.defer(() -> {
            RequirementJourneyContracts.ServerApprovalClaim value = Objects.requireNonNull(claim, "claim");
            if (verifier == null) {
                return Mono.error(new RequirementJourneyException(
                        RequirementJourneyFailureCode.APPROVAL_VERIFIER_UNAVAILABLE,
                        "Trusted server approval verifier is required"));
            }
            Mono<RequirementJourneyContracts.VerifiedServerApproval> verification;
            try {
                verification = verifier.verify(value);
            } catch (RuntimeException error) {
                return Mono.error(rejected(error));
            }
            if (verification == null) {
                return Mono.error(new RequirementJourneyException(
                        RequirementJourneyFailureCode.APPROVAL_VERIFIER_UNAVAILABLE,
                        "Server approval verifier returned no verification stream"));
            }
            return verification
                    .switchIfEmpty(Mono.error(rejected(null)))
                    .onErrorMap(error -> error instanceof RequirementJourneyException
                            ? error : rejected(error))
                    .flatMap(verified -> {
                        if (!value.equals(verified.claim())) {
                            return Mono.error(rejected(new IllegalArgumentException(
                                    "Verifier changed approval coordinates or payload")));
                        }
                        return repository.approve(verified, codec.encodeApproval(verified));
                    });
        });
    }

    private RequirementJourneyException rejected(Throwable cause) {
        return new RequirementJourneyException(
                RequirementJourneyFailureCode.APPROVAL_REJECTED,
                "Server approval could not be verified for the exact J1 change set",
                cause);
    }
}
