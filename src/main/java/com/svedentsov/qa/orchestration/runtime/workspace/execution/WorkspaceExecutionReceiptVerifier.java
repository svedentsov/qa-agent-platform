package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import reactor.core.publisher.Mono;

/** Trust boundary that resolves capability versions and artifact claims against authoritative stores. */
public interface WorkspaceExecutionReceiptVerifier {
    Mono<WorkspaceExecutionContracts.VerifiedReceipt> verify(
            WorkspaceExecutionContracts.WorkerReceipt receipt,
            WorkspaceExecutionContracts.Scope scope
    );
}
