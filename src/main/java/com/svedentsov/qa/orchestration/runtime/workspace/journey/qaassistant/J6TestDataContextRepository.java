package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.CaptureView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.CreateCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import reactor.core.publisher.Mono;

import java.util.UUID;

interface J6TestDataContextRepository {
    Mono<CaptureView> create(CreateCommand command);

    Mono<CaptureView> find(AssistantScope scope, UUID captureId);
}
