package com.svedentsov.qa.shared.exception;

public final class PayloadTooLargeException extends RuntimeException {

    public static final String CODE = "PAYLOAD_TOO_LARGE";

    private final long maxBytes;

    public PayloadTooLargeException(long maxBytes) {
        super("Размер файла превышает допустимый лимит.");
        this.maxBytes = maxBytes;
    }

    public long getMaxBytes() {
        return maxBytes;
    }
}
