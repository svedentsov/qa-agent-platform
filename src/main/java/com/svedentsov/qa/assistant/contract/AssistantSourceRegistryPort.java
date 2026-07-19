package com.svedentsov.qa.assistant.contract;

import java.util.UUID;
import java.util.concurrent.Flow;

/** Read and registration boundary for source metadata used outside orchestration. */
public interface AssistantSourceRegistryPort {

    Flow.Publisher<AssistantSourceFileStatus> findCurrentForFile(
            UUID fileId,
            AssistantSourceAccessContext accessContext
    );

    Flow.Publisher<AssistantFileSourceReceipt> register(AssistantFileSourceRegistration registration);
}
