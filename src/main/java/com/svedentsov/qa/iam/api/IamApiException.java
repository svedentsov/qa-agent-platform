package com.svedentsov.qa.iam.api;

import org.springframework.http.HttpStatus;

public class IamApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public IamApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
