package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextContracts.ApprovedRequirementOption;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextContracts.CaptureView;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextContracts.CreateCommand;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;

public interface J1RequirementContextRepository {

    Flux<ApprovedRequirementOption> approvedRequirements(AssistantScope scope);

    Mono<ApprovedRequirementOption> approvedRequirement(AssistantScope scope, UUID requirementId);

    Mono<CaptureView> create(CreateCommand command);

    Mono<CaptureView> find(AssistantScope scope, UUID captureId);
}
