package com.svedentsov.qa.orchestration.stream;

public class AssistantStreamNotWritableException extends IllegalStateException {
    public AssistantStreamNotWritableException() {
        super("assistant stream is no longer writable");
    }
}
