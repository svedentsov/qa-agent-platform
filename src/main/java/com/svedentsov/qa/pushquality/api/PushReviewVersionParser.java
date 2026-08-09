package com.svedentsov.qa.pushquality.api;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Parses the strong review ETag used by row-review commands. */
final class PushReviewVersionParser {

    private static final String PREFIX = "push-review-";

    private PushReviewVersionParser() {
    }

    static long parse(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw failure(
                    HttpStatus.PRECONDITION_REQUIRED,
                    "If-Match review version is required"
            );
        }
        String normalized = ifMatch.trim();
        if (normalized.startsWith("W/")) {
            throw failure(
                    HttpStatus.BAD_REQUEST,
                    "Weak review ETag is not supported"
            );
        }
        if (normalized.length() >= 2
                && normalized.startsWith("\"")
                && normalized.endsWith("\"")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        if (normalized.startsWith(PREFIX)) {
            normalized = normalized.substring(PREFIX.length());
        }
        try {
            long version = Long.parseLong(normalized);
            if (version < 0) {
                throw new NumberFormatException("negative");
            }
            return version;
        } catch (NumberFormatException error) {
            throw failure(
                    HttpStatus.BAD_REQUEST,
                    "If-Match review version is invalid"
            );
        }
    }

    private static ResponseStatusException failure(
            HttpStatus status,
            String message
    ) {
        return new ResponseStatusException(status, message);
    }
}
