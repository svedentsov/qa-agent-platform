package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AuthoritativeRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunLocator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.CaptureView;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.CreateCommand;

public interface J3RunContextRepository {

    Mono<CaptureView> create(CreateCommand command);

    Mono<CaptureView> find(AssistantScope scope, UUID captureId);

    Mono<AuthoritativeRun> findOfficial(RunLocator locator);
}
