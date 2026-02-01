package com.example.ragollama.shared.exception;

import lombok.Getter;

@Getter
public class LlmJsonResponseParseException extends ProcessingException {

    private final String rawResponse;

    public LlmJsonResponseParseException(String message, Throwable cause, String rawResponse) {
        super(message, cause);
        this.rawResponse = rawResponse;
    }
}
