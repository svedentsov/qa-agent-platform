package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Optional;

/** Commits only a verifier-backed typed receipt; free-form text cannot complete a durable step. */
@Service
public final class CompleteWorkspaceStepUseCase {

    private final WorkspaceExecutionRepository repository;
    private final WorkspaceExecutionCodec codec;
    private final WorkspaceExecutionReceiptVerifier verifier;

    CompleteWorkspaceStepUseCase(
            WorkspaceExecutionRepository repository,
            ObjectMapper objectMapper,
            Optional<WorkspaceExecutionReceiptVerifier> verifier
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.codec = new WorkspaceExecutionCodec(objectMapper);
        this.verifier = verifier == null ? null : verifier.orElse(null);
    }

    public Mono<WorkspaceExecutionContracts.CompletionResult> complete(
            WorkspaceExecutionContracts.WorkerReceipt receipt,
            WorkspaceExecutionContracts.Scope scope
    ) {
        return verifyAndComplete(receipt, scope, false);
    }

    /** Completes an auxiliary context capture without using the route completion outbox. */
    public Mono<WorkspaceExecutionContracts.CompletionResult> completeContextCapture(
            WorkspaceExecutionContracts.WorkerReceipt receipt,
            WorkspaceExecutionContracts.Scope scope
    ) {
        return verifyAndComplete(receipt, scope, true);
    }

    private Mono<WorkspaceExecutionContracts.CompletionResult> verifyAndComplete(
            WorkspaceExecutionContracts.WorkerReceipt receipt,
            WorkspaceExecutionContracts.Scope scope,
            boolean contextCapture
    ) {
        return Mono.defer(() -> {
            WorkspaceExecutionContracts.WorkerReceipt value = Objects.requireNonNull(receipt, "receipt");
            WorkspaceExecutionContracts.Scope expectedScope = Objects.requireNonNull(scope, "scope");
            if (verifier == null) {
                return Mono.error(new WorkspaceExecutionException(
                        WorkspaceExecutionFailureCode.RECEIPT_VERIFIER_UNAVAILABLE,
                        "Workspace receipt verifier is required before durable completion"));
            }
            Mono<WorkspaceExecutionContracts.VerifiedReceipt> verification;
            try {
                verification = verifier.verify(value, expectedScope);
            } catch (RuntimeException error) {
                return Mono.error(rejected(error));
            }
            if (verification == null) {
                return Mono.error(new WorkspaceExecutionException(
                        WorkspaceExecutionFailureCode.RECEIPT_VERIFIER_UNAVAILABLE,
                        "Workspace receipt verifier returned no verification stream"));
            }
            return verification
                    .switchIfEmpty(Mono.error(rejected(null)))
                    .onErrorMap(error -> error instanceof WorkspaceExecutionException
                            ? error : rejected(error))
                    .flatMap(verified -> {
                        if (!value.equals(verified.receipt()) || !expectedScope.equals(verified.scope())) {
                            return Mono.error(rejected(new IllegalArgumentException(
                                    "Verifier changed receipt identity or execution scope")));
                        }
                        WorkspaceExecutionCodec.EncodedPayload encoded = codec.encodeReceipt(verified);
                        return contextCapture
                                ? repository.completeContextCapture(verified, encoded)
                                : repository.complete(verified, encoded);
                    });
        });
    }

    private WorkspaceExecutionException rejected(Throwable cause) {
        return new WorkspaceExecutionException(
                WorkspaceExecutionFailureCode.RECEIPT_REJECTED,
                "Workspace worker receipt could not be verified against capability and artifact stores",
                cause
        );
    }
}
