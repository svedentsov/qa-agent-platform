package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import reactor.core.publisher.Mono;

public interface QaAssistantWorkspaceScopeVerifier {

    Mono<Void> verify(QaAssistantContracts.AssistantScope scope);
}
