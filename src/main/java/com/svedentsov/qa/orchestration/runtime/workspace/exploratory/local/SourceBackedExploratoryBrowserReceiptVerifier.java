package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.ExploratoryBrowserReceiptLedger.Operation;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.ExploratoryBrowserReceiptLedger.StoredReceipt;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryBrowserReceiptVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserActionClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserArtifactClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserSessionClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserSessionClosedClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.CloseSessionRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.OpenSessionRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.PerformActionRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.VerifiedActionReceipt;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.VerifiedSessionClosedReceipt;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.VerifiedSessionReceipt;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryHashing;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ZERO_SHA256;

/** Проверяет квитанцию только после повторного чтения PostgreSQL и каждого очищенного файла. */
public final class SourceBackedExploratoryBrowserReceiptVerifier
        implements ExploratoryBrowserReceiptVerifier {

    public static final String VERIFIER_ID = "j4-local-receipt-source-reread-v1";

    private final ExploratoryBrowserReceiptLedger ledger;
    private final LocalBrowserReceiptCodec codec;
    private final SanitizedExploratoryArtifactStore artifacts;
    private final ExploratoryHashing hashing;
    private final OrchestrationTimeSource timeSource;

    public SourceBackedExploratoryBrowserReceiptVerifier(
            ExploratoryBrowserReceiptLedger ledger,
            LocalBrowserReceiptCodec codec,
            SanitizedExploratoryArtifactStore artifacts,
            ExploratoryHashing hashing,
            OrchestrationTimeSource timeSource
    ) {
        this.ledger = Objects.requireNonNull(ledger, "ledger");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.hashing = Objects.requireNonNull(hashing, "hashing");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    @Override
    public Mono<VerifiedSessionReceipt> verifyOpen(OpenSessionRequest request, BrowserSessionClaim claim) {
        return source(Operation.OPEN, request.scope().workspaceId(), request.idempotencyKey(),
                claim.serverReceiptId())
                .map(stored -> {
                    requireSource(stored, request, claim, OpenSessionRequest.class,
                            BrowserSessionClaim.class, hashing.openRequestHash(request));
                    Instant verifiedAt = notBefore(timeSource.now(), claim.openedAt());
                    VerifiedSessionReceipt draft = new VerifiedSessionReceipt(
                            claim, VERIFIER_ID, verifiedAt, ZERO_SHA256);
                    return new VerifiedSessionReceipt(claim, VERIFIER_ID, verifiedAt,
                            hashing.sessionReceiptHash(draft));
                });
    }

    @Override
    public Mono<VerifiedActionReceipt> verifyAction(PerformActionRequest request, BrowserActionClaim claim) {
        return source(Operation.ACTION, request.scope().workspaceId(), request.idempotencyKey(),
                claim.serverReceiptId())
                .map(stored -> {
                    requireSource(stored, request, claim, PerformActionRequest.class,
                            BrowserActionClaim.class, hashing.actionRequestHash(request));
                    for (BrowserArtifactClaim artifact : claim.artifacts()) {
                        artifacts.readVerified(artifact);
                    }
                    Instant verifiedAt = notBefore(timeSource.now(), claim.finishedAt());
                    VerifiedActionReceipt draft = new VerifiedActionReceipt(
                            claim, VERIFIER_ID, verifiedAt, ZERO_SHA256);
                    return new VerifiedActionReceipt(claim, VERIFIER_ID, verifiedAt,
                            hashing.actionReceiptHash(draft));
                });
    }

    @Override
    public Mono<VerifiedSessionClosedReceipt> verifyClose(
            CloseSessionRequest request,
            BrowserSessionClosedClaim claim
    ) {
        return source(Operation.CLOSE, request.scope().workspaceId(), request.idempotencyKey(),
                claim.serverReceiptId())
                .map(stored -> {
                    requireSource(stored, request, claim, CloseSessionRequest.class,
                            BrowserSessionClosedClaim.class, hashing.closeRequestHash(request));
                    Instant verifiedAt = notBefore(timeSource.now(), claim.closedAt());
                    VerifiedSessionClosedReceipt draft = new VerifiedSessionClosedReceipt(
                            claim, VERIFIER_ID, verifiedAt, ZERO_SHA256);
                    return new VerifiedSessionClosedReceipt(claim, VERIFIER_ID, verifiedAt,
                            hashing.closedReceiptHash(draft));
                });
    }

    private Mono<StoredReceipt> source(
            Operation operation,
            UUID workspaceId,
            String idempotencyKey,
            String receiptId
    ) {
        UUID id;
        try {
            id = UUID.fromString(receiptId);
        } catch (RuntimeException error) {
            return Mono.error(rejected("J4_LOCAL_RECEIPT_ID_INVALID"));
        }
        UUID expectedId = LocalBrowserReceiptCodec.stableReceiptId(operation, workspaceId, idempotencyKey);
        if (!expectedId.equals(id)) return Mono.error(rejected("J4_LOCAL_RECEIPT_ID_MISMATCH"));
        return ledger.findById(operation, id)
                .switchIfEmpty(Mono.error(rejected("J4_LOCAL_RECEIPT_SOURCE_MISSING")))
                .flatMap(stored -> ledger.findByKey(operation, workspaceId, idempotencyKey)
                        .switchIfEmpty(Mono.error(rejected("J4_LOCAL_RECEIPT_KEY_SOURCE_MISSING")))
                        .map(byKey -> byKey.equals(stored) ? stored
                                : throwRejected("J4_LOCAL_RECEIPT_SOURCE_AMBIGUOUS")));
    }

    private <R, C> void requireSource(
            StoredReceipt stored,
            R expectedRequest,
            C expectedClaim,
            Class<R> requestType,
            Class<C> claimType,
            String recomputedRequestHash
    ) {
        R sourceRequest = codec.decodeRequest(stored, requestType);
        C sourceClaim = codec.decodeClaim(stored, claimType);
        if (!expectedRequest.equals(sourceRequest) || !expectedClaim.equals(sourceClaim)
                || !stored.requestHash().equals(recomputedRequestHash)
                || !stored.documentHash().equals(codec.documentHash(stored.requestJson(), stored.claimJson()))
                || !stored.claimHash().equals(codec.claimHash(
                stored.operation(), stored.receiptId(), stored.requestHash(), sourceClaim))) {
            throw rejected("J4_LOCAL_RECEIPT_SOURCE_MISMATCH");
        }
    }

    private Instant notBefore(Instant candidate, Instant minimum) {
        return candidate.isBefore(minimum) ? minimum : candidate;
    }

    private IllegalStateException rejected(String code) {
        return new IllegalStateException(code);
    }

    private StoredReceipt throwRejected(String code) {
        throw rejected(code);
    }
}
