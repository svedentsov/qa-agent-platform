package com.svedentsov.qa.iam.application;

public class IamValidationException extends IllegalArgumentException {

    private final String code;

    public IamValidationException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
