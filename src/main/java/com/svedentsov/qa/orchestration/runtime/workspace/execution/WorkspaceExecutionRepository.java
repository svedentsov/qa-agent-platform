package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

interface WorkspaceExecutionRepository {

    Mono<WorkspaceExecutionContracts.StartResult> start(
            WorkspaceExecutionContracts.StartCommand command,
            WorkspaceExecutionCodec.EncodedPayload plan
    );

    Mono<WorkspaceExecutionContracts.CompletionResult> complete(
            WorkspaceExecutionContracts.VerifiedReceipt receipt,
            WorkspaceExecutionCodec.EncodedPayload encoded
    );

    Mono<WorkspaceExecutionContracts.CompletionResult> completeContextCapture(
            WorkspaceExecutionContracts.VerifiedReceipt receipt,
            WorkspaceExecutionCodec.EncodedPayload encoded
    );

    Mono<Instant> heartbeat(
            WorkspaceExecutionContracts.HeartbeatCommand command,
            Duration leaseTtl
    );

    Mono<Integer> promoteCompletionOutbox(int limit);

    Flux<WorkspaceExecutionContracts.CompletionMessage> claimCompletionInbox(
            String owner,
            int limit,
            Duration leaseTtl
    );

    Mono<Boolean> acknowledgeCompletion(UUID eventId, String owner, UUID claimToken);

    Mono<Boolean> failCompletion(
            UUID eventId,
            String owner,
            UUID claimToken,
            String error,
            Duration retryDelay
    );
}
