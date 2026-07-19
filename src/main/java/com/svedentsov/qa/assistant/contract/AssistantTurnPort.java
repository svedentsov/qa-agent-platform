package com.svedentsov.qa.assistant.contract;

import java.util.concurrent.Flow;

/** Deferred JDK-only boundary for submitting and streaming assistant turns. */
public interface AssistantTurnPort {

    Flow.Publisher<AssistantTaskSubmission> submit(AssistantTurnRequest request);

    Flow.Publisher<AssistantStreamEvent> stream(AssistantTurnRequest request);
}
