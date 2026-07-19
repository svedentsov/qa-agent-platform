package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

/** Ошибка, при которой J6 не имеет права утверждать успех. */
public final class TestDataJourneyException extends IllegalStateException {
    private static final long serialVersionUID = 1L;

    private final TestDataFailureCode code;

    public TestDataJourneyException(TestDataFailureCode code, String message) {
        this(code, message, null);
    }

    public TestDataJourneyException(TestDataFailureCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = code == null ? TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED : code;
    }

    public TestDataFailureCode code() {
        return code;
    }
}
