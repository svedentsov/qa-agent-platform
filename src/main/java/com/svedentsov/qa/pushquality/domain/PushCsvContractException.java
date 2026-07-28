package com.svedentsov.qa.pushquality.domain;

public final class PushCsvContractException extends IllegalArgumentException {

    private final String code;

    public PushCsvContractException(String code, String message) {
        super(message);
        this.code = code;
    }

    public PushCsvContractException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
