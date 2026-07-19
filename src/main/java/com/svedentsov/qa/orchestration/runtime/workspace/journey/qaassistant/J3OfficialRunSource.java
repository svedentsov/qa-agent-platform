package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.OfficialRunOption;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.CompletedRun;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.SourceRun;

/** Server-side source of completed TMS runs. */
public interface J3OfficialRunSource {

    Flux<OfficialRunOption> list(AssistantScope scope);

    Mono<SourceRun> read(AssistantScope scope, UUID sourceRunId);

    /** Reads any complete, internally consistent platform run for a later J3 decision. */
    Mono<CompletedRun> readCompleted(AssistantScope scope, UUID sourceRunId);
}
