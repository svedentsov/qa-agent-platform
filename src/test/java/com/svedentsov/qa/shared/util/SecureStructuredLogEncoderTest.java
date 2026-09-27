package com.svedentsov.qa.shared.util;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SecureStructuredLogEncoderTest {

    @Test
    void keepsTypedHttpFailureLocationWithoutThrowableOrMessage() {
        Logger logger = (Logger) LoggerFactory.getLogger("http.failure");
        LoggingEvent event = new LoggingEvent(getClass().getName(), logger, Level.WARN,
                "ignored", null, null);
        String reference = "http-error-" + java.util.UUID.randomUUID();
        event.setMDCPropertyMap(Map.of("failureType", "java.lang.IllegalArgumentException",
                "failureOrigin", "com.example.Reader#<init>:12", "diagnosticReference", reference));
        String encoded = new String(new SecureStructuredLogEncoder().encode(event), StandardCharsets.UTF_8);
        assertThat(encoded).contains("\"failure_type\":\"java.lang.IllegalArgumentException\"")
                .contains("\"failure_origin\":\"com.example.Reader#<init>:12\"")
                .contains("\"diagnostic_reference\":\"" + reference + "\"")
                .doesNotContain("ignored");
        event = new LoggingEvent(getClass().getName(), logger, Level.WARN, "ignored", null, null);
        event.setMDCPropertyMap(Map.of("failureType", "not a class", "failureOrigin", "not a source location",
                "diagnosticReference", "not a reference"));
        encoded = new String(new SecureStructuredLogEncoder().encode(event), StandardCharsets.UTF_8);
        assertThat(encoded).doesNotContain("failure_type", "failure_origin", "diagnostic_reference");
    }

    @Test
    void omitsArgumentsMessagesStackTracesAndUnapprovedMdc() {
        String secret = "top-secret-api-token";
        String email = "person@example.org";
        Logger logger = (Logger) LoggerFactory.getLogger("security.test");
        LoggingEvent event = new LoggingEvent(
                getClass().getName(),
                logger,
                Level.ERROR,
                "Request token={} email={}",
                new IllegalStateException("body=" + secret),
                new Object[]{secret, email}
        );
        event.setMDCPropertyMap(Map.of(
                "traceId", "trace-123",
                "jsonPath", "items.0.resultContract",
                "email", email,
                "requestBody", "{\"token\":\"" + secret + "\"}"
        ));

        SecureStructuredLogEncoder encoder = new SecureStructuredLogEncoder();
        String encoded = new String(encoder.encode(event), StandardCharsets.UTF_8);

        assertThat(encoded)
                .contains("\"level\":\"ERROR\"")
                .contains("\"logger\":\"security.test\"")
                .contains("\"trace_id\":\"trace-123\"")
                .contains("\"event_id\":")
                .contains("\"json_path\":\"items.0.resultContract\"")
                .contains("\"exception_type\":\"java.lang.IllegalStateException\"")
                .contains("\"root_exception_type\":\"java.lang.IllegalStateException\"")
                .contains("\"root_exception_origin\":")
                .doesNotContain(secret)
                .doesNotContain(email)
                .doesNotContain("Request token")
                .doesNotContain("requestBody")
                .doesNotContain("body=");
    }

    @Test
    void emitsValidSingleLineJsonWithEscapedAllowlistedValues() {
        Logger logger = (Logger) LoggerFactory.getLogger("line\nbreak");
        LoggingEvent event = new LoggingEvent(
                getClass().getName(), logger, Level.INFO, "ignored", null, null);

        String encoded = new String(
                new SecureStructuredLogEncoder().encode(event),
                StandardCharsets.UTF_8
        );

        assertThat(encoded).endsWith("}\n").doesNotContain("\nbreak");
    }
}
