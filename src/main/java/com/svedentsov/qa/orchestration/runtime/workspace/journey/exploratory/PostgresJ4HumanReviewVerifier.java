package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingPackage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.HumanReviewClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.VerifiedHumanReview;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ZERO_SHA256;

/** Independently rereads the append-only PostgreSQL evidence before accepting a J4 review claim. */
@Component
public final class PostgresJ4HumanReviewVerifier implements ExploratoryHumanReviewVerifier {

    public static final String VERIFIER_ID = "postgres-j4-finding-review-verifier-v1";

    private final J4FindingReviewCoordinator coordinator;
    private final ExploratoryHashing hashing;

    public PostgresJ4HumanReviewVerifier(
            J4FindingReviewCoordinator coordinator,
            ObjectMapper mapper
    ) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.hashing = new ExploratoryHashing(Objects.requireNonNull(mapper, "mapper"));
    }

    @Override
    public Mono<VerifiedHumanReview> verify(FindingPackage findings, HumanReviewClaim claim) {
        FindingPackage exactFindings = Objects.requireNonNull(findings, "findings");
        HumanReviewClaim submitted = Objects.requireNonNull(claim, "claim");
        return coordinator.authoritativeClaim(exactFindings)
                .filter(submitted::equals)
                .map(authoritative -> verified(authoritative));
    }

    private VerifiedHumanReview verified(HumanReviewClaim claim) {
        VerifiedHumanReview draft = new VerifiedHumanReview(
                claim, VERIFIER_ID, claim.reviewedAt(), ZERO_SHA256, "pending");
        String reviewHash = hashing.humanReviewHash(draft);
        VerifiedHumanReview withHash = new VerifiedHumanReview(
                claim, draft.verifierId(), draft.verifiedAt(), reviewHash, "pending");
        return new VerifiedHumanReview(claim, withHash.verifierId(), withHash.verifiedAt(),
                withHash.reviewHash(), ExploratoryHashing.reviewKey(claim));
    }
}
