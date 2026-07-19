package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.*;

public interface WorkspaceChangeSetCaptureRepository {
    Mono<StartResult> start(StartCommand command);

    Mono<CaptureView> find(AssistantScope scope, UUID captureId);

    Flux<UUID> findQueuedTaskIds(int limit);

    Flux<UUID> recoverStaleTaskIds(int limit);
}
