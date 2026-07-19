package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceVerificationCommands.*;

/** Порт атомарного хранения сущности и события перехода. */
public interface WorkspaceVerificationRepository {
    Mono<EvidenceReceipt> acceptEvidence(AcceptExecutionEvidence command);

    Mono<WorkspaceCheck> recordManualCheck(RecordManualCheck command);

    Mono<WorkspaceCheck> recordVerifiedCheck(RecordVerifiedCheck command);

    Mono<WorkspaceCheck> transitionCheck(TransitionCheck command);

    Mono<WorkspaceFinding> recordManualFinding(RecordManualFinding command);

    Mono<WorkspaceFinding> recordVerifiedFinding(RecordVerifiedFinding command);

    Mono<WorkspaceFinding> transitionFinding(TransitionFinding command);

    Mono<WorkspaceDefect> openDefect(OpenDefect command);

    Mono<WorkspaceDefect> linkFix(LinkFix command);

    Mono<RetestRun> startRetest(StartRetest command);

    Mono<RetestRun> completeRetest(CompleteRetest command);

    Mono<RetestRun> transitionRetest(TransitionRetest command);

    Mono<WorkspaceDefect> closeDefect(CloseDefect command);

    Mono<WorkspaceCheck> findCheck(UUID checkId);

    Mono<WorkspaceFinding> findFinding(UUID findingId);

    Mono<WorkspaceDefect> findDefect(UUID defectId);

    Mono<RetestRun> findRetest(UUID retestRunId);
}
