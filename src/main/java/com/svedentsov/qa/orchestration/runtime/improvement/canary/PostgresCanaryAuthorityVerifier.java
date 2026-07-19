package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;
import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryOperationalRecords.*;

/** Verifies that every claimed authority was issued and retained by the server. */
@Component
final class PostgresCanaryAuthorityVerifier
        implements HumanApprovalVerifier, EmergencyStopVerifier {

    private static final String VERIFIER_ID = "postgres-canary-authority-v1";

    private final CanaryAuthorityReceiptStore store;
    private final CanaryHashing hashing;
    private final OrchestrationTimeSource timeSource;

    PostgresCanaryAuthorityVerifier(CanaryAuthorityReceiptStore store, CanaryHashing hashing) {
        this(store, hashing, new SystemOrchestrationTimeSource());
    }

    @Autowired
    PostgresCanaryAuthorityVerifier(
            CanaryAuthorityReceiptStore store,
            CanaryHashing hashing,
            OrchestrationTimeSource timeSource
    ) {
        this.store = store;
        this.hashing = hashing;
        this.timeSource = timeSource;
    }

    @Override
    public Mono<VerifiedHumanApproval> verify(PromotionApprovalClaim claim) {
        if (claim == null || !hashing.approvalPayloadHash(claim).equals(claim.payloadHash())) {
            return Mono.empty();
        }
        Instant now = timeSource.now();
        if (now.isBefore(claim.issuedAt()) || !now.isBefore(claim.expiresAt())) {
            return Mono.empty();
        }
        return Flux.fromIterable(claim.signatures())
                .concatMap(signature -> store.find(signature.serverReceiptId())
                        .filter(receipt -> matches(claim, signature, receipt)))
                .collectList()
                .filter(receipts -> receipts.size() == 2)
                .map(receipts -> verifiedApproval(claim, now));
    }

    @Override
    public Mono<VerifiedEmergencyStop> verify(EmergencyStopClaim claim) {
        if (claim == null || !hashing.emergencyPayloadHash(claim).equals(claim.payloadHash())) {
            return Mono.empty();
        }
        return store.find(claim.serverReceiptId())
                .filter(receipt -> matches(claim, receipt))
                .map(receipt -> verifiedEmergency(claim, timeSource.now()));
    }

    private boolean matches(
            PromotionApprovalClaim claim,
            ApprovalSignature signature,
            AuthorityReceipt receipt
    ) {
        return receipt.kind() == AuthorityReceiptKind.HUMAN_APPROVAL
                && receipt.operationId().equals(claim.approvalId())
                && claim.candidateId().equals(receipt.candidateId())
                && receipt.authorityRole().equals(signature.role().name())
                && receipt.subject().equals(signature.subject())
                && receipt.payloadHash().equals(claim.payloadHash())
                && receipt.issuedAt().equals(signature.signedAt())
                && claim.expiresAt().equals(receipt.expiresAt())
                && receipt.receiptId().equals(signature.serverReceiptId())
                && receipt.receiptHash().equals(signature.serverReceiptHash());
    }

    private boolean matches(EmergencyStopClaim claim, AuthorityReceipt receipt) {
        return receipt.kind() == AuthorityReceiptKind.EMERGENCY_STOP
                && receipt.operationId().equals(claim.stopId())
                && equals(receipt.candidateId(), claim.target().candidateId())
                && equals(receipt.tenantId(), claim.target().tenantId())
                && equals(receipt.projectId(), claim.target().projectId())
                && receipt.authorityRole().equals(EmergencyAuthorityRole.ORCHESTRATION_ADMIN.name())
                && receipt.subject().equals(claim.adminSubject())
                && receipt.payloadHash().equals(claim.payloadHash())
                && receipt.issuedAt().equals(claim.requestedAt())
                && receipt.expiresAt() == null
                && receipt.receiptId().equals(claim.serverReceiptId())
                && receipt.receiptHash().equals(claim.serverReceiptHash());
    }

    private VerifiedHumanApproval verifiedApproval(PromotionApprovalClaim claim, Instant now) {
        VerifiedHumanApproval draft = new VerifiedHumanApproval(
                claim, VERIFIER_ID, now, ZERO_SHA256, "pending");
        return new VerifiedHumanApproval(
                claim, draft.verifierId(), draft.verifiedAt(),
                hashing.approvalVerificationHash(draft), CanaryHashing.approvalKey(claim));
    }

    private VerifiedEmergencyStop verifiedEmergency(EmergencyStopClaim claim, Instant now) {
        Instant verifiedAt = now.isBefore(claim.requestedAt()) ? claim.requestedAt() : now;
        VerifiedEmergencyStop draft = new VerifiedEmergencyStop(
                claim, VERIFIER_ID, verifiedAt, ZERO_SHA256, "pending");
        return new VerifiedEmergencyStop(
                claim, draft.verifierId(), draft.verifiedAt(),
                hashing.emergencyVerificationHash(draft),
                CanaryHashing.emergencyVerificationKey(claim));
    }

    private boolean equals(Object left, Object right) {
        return java.util.Objects.equals(left, right);
    }
}
