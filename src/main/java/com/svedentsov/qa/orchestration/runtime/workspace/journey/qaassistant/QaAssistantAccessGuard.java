package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import reactor.core.publisher.Mono;

public interface QaAssistantAccessGuard {

    Mono<Void> verify(QaAssistantContracts.AssistantScope scope);
}
