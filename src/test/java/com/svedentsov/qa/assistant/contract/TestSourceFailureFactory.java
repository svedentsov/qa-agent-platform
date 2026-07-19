package com.svedentsov.qa.assistant.contract;

import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;

import java.util.UUID;

/** Test bridge that keeps assertions against the established runtime failure taxonomy. */
public final class TestSourceFailureFactory implements AssistantSourceFailureFactory {
    public static final TestSourceFailureFactory INSTANCE = new TestSourceFailureFactory();

    private TestSourceFailureFactory() {
    }

    @Override
    public RuntimeException failure(AssistantSourceFailureCode code, UUID sourceId, Throwable cause) {
        return new SourceResolutionException(SourceFailureCode.valueOf(code.name()), sourceId, cause);
    }

    @Override
    public boolean isSourceFailure(Throwable error) {
        return error instanceof SourceResolutionException;
    }
}
