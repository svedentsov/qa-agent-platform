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

    /**
     * Durably retires the logical source behind a deleted file while preserving its origin
     * mapping so old file/page references resolve to SOURCE_GONE instead of becoming ambiguous.
     */
    Flow.Publisher<Void> retireFile(
            UUID fileId,
            AssistantSourceAccessContext accessContext
    );
}
