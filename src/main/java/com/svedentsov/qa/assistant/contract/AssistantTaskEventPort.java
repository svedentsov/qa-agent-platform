package com.svedentsov.qa.assistant.contract;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Flow;

/** Neutral task event boundary used by progress producers and task stream consumers. */
public interface AssistantTaskEventPort {

    void emit(UUID taskId, AssistantStreamEvent event);

    Optional<Flow.Publisher<AssistantStreamEvent>> stream(UUID taskId);

    AssistantStreamEvent.Error error(AssistantErrorCode code, String safeMessage);

    AssistantStreamEvent.Error error(Throwable failure);
}
