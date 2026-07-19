package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

public interface QaAssistantUseCases {

    Mono<AssistantSessionSnapshot> createSession(CreateSessionCommand command);

    Mono<AssistantSessionSnapshot> showPlan(ShowPlanCommand command);

    Mono<AssistantSessionSnapshot> answerClarifications(AnswerClarificationsCommand command);

    Mono<AssistantSessionSnapshot> startRun(StartRunCommand command);

    Mono<AssistantSessionSnapshot> synchronizeRun(SynchronizeRunCommand command);

    Mono<AssistantSessionSnapshot> reconnect(AssistantScope scope);
}
