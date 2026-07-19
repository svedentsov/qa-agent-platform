package com.svedentsov.qa.assistant.contract;

import com.svedentsov.qa.iam.security.BackgroundAuthorizationSnapshot;

import java.util.UUID;
import java.util.concurrent.Flow;

/** Neutral command boundary for background model downloads. */
public interface AssistantModelTaskPort {

    Flow.Publisher<AssistantTaskSubmission> pull(
            String modelName,
            UUID sessionId,
            BackgroundAuthorizationSnapshot authorizationSnapshot
    );

    /** Human-triggered model downloads must never enter the queue without a durable actor snapshot. */
    default Flow.Publisher<AssistantTaskSubmission> pull(String modelName, UUID sessionId) {
        throw new IllegalStateException("A durable authorization snapshot is required");
    }
}
