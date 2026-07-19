package com.svedentsov.qa.assistant.contract;

import java.util.concurrent.Flow;

/** JDK-only asynchronous boundary for a goal-oriented assistant workflow. */
public interface AssistantWorkflowPort {

    Flow.Publisher<AssistantWorkflowResult> invoke(AssistantWorkflowCommand command);
}
