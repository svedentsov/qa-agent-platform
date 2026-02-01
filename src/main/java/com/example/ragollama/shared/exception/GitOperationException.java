package com.example.ragollama.shared.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
public class GitOperationException extends RuntimeException {

    public GitOperationException(String message, Throwable cause) {
        super(message, cause);
    }
}
