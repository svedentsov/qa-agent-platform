package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.CaptureView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.CreateCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.SourceView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.StoredSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

interface J5SecurityContextRepository {
    Mono<CaptureView> create(CreateCommand command);

    Mono<CaptureView> find(AssistantScope scope, UUID captureId);

    Flux<SourceView> sources(AssistantScope scope);

    Mono<StoredSource> source(AssistantScope scope, UUID sourceId);
}
