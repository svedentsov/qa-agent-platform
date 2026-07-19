package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.J7ReleaseContextContracts.CaptureView;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.J7ReleaseContextContracts.CreateCommand;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.J7ReleaseContextContracts.SourceRunOption;

public interface J7ReleaseContextRepository {

    Flux<SourceRunOption> eligibleRuns(AssistantScope scope);

    Mono<CaptureView> create(CreateCommand command);

    Mono<CaptureView> find(AssistantScope scope, UUID captureId);

    Mono<CaptureView> findByAssistantRun(AssistantScope scope, UUID assistantRunId);
}
