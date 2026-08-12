package com.svedentsov.qa.pushquality.api;

import org.springframework.http.MediaType;

import java.nio.charset.StandardCharsets;

/**
 * Shared response-header primitives for the split Push Quality API.
 */
final class PushEvaluationHttpSupport {

    private PushEvaluationHttpSupport() {
    }

    static MediaType csvMediaType() {
        return new MediaType("text", "csv", StandardCharsets.UTF_8);
    }

    static String attachment(String filename) {
        if (filename == null || !filename.matches("[A-Za-z0-9._-]+")) {
            throw new IllegalArgumentException("Unsafe export filename");
        }
        return "attachment; filename=\"" + filename + "\"";
    }
}
