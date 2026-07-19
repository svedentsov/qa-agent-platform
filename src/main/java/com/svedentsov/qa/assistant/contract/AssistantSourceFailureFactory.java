package com.svedentsov.qa.assistant.contract;

import java.util.UUID;

/** Creates implementation-owned source failures without exposing their concrete exception class. */
public interface AssistantSourceFailureFactory {

    RuntimeException failure(AssistantSourceFailureCode code, UUID sourceId, Throwable cause);

    default RuntimeException failure(AssistantSourceFailureCode code, UUID sourceId) {
        return failure(code, sourceId, null);
    }

    default boolean isSourceFailure(Throwable error) {
        return error instanceof AssistantSourceResolutionException;
    }

    static AssistantSourceFailureFactory standalone() {
        return AssistantSourceResolutionException::new;
    }
}
