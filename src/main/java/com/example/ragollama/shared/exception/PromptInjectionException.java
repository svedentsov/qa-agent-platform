package com.example.ragollama.shared.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@Getter
@ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
public class PromptInjectionException extends RuntimeException {

    private final String offendingQuery;

    public PromptInjectionException(String message, String offendingQuery) {
        super(message);
        this.offendingQuery = offendingQuery;
    }
}
