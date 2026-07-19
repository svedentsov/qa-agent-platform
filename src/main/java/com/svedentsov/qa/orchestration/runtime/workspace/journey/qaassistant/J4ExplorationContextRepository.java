package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J4ExplorationContextContracts.CaptureView;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J4ExplorationContextContracts.CreateCommand;

public interface J4ExplorationContextRepository {

    Mono<CaptureView> create(CreateCommand command);

    Mono<CaptureView> find(AssistantScope scope, UUID captureId);
}
