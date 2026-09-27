package com.svedentsov.qa.shared.util;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.encoder.EncoderBase;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;

/**
 * Production encoder with an explicit field allowlist.
 *
 * <p>The formatted message, argument array and exception message/stack are
 * intentionally never serialized. This prevents arbitrary prompts, document
 * content, HTTP bodies, credentials and PII supplied as log arguments from
 * reaching the container log. The event id still lets operators correlate a
 * repeated source-level log statement.</p>
 */
public final class SecureStructuredLogEncoder extends EncoderBase<ILoggingEvent> {

    private static final HexFormat HEX = HexFormat.of();
    private static final int MAX_TEXT = 256;
    private static final byte[] EMPTY = new byte[0];

    @Override
    public byte[] headerBytes() {
        return EMPTY;
    }

    @Override
    public byte[] encode(ILoggingEvent event) {
        Map<String, String> mdc = event.getMDCPropertyMap();
        StringBuilder json = new StringBuilder(384)
                .append('{');
        field(json, "timestamp", Instant.ofEpochMilli(event.getTimeStamp()).toString());
        field(json, "level", event.getLevel().levelStr);
        field(json, "logger", limited(event.getLoggerName()));
        field(json, "thread", limited(event.getThreadName()));
        field(json, "event_id", eventId(event));
        optionalField(json, "trace_id", safeMdc(mdc, "traceId"));
        optionalField(json, "span_id", safeMdc(mdc, "spanId"));
        optionalField(json, "correlation_id", safeMdc(mdc, "correlationId"));
        optionalField(json, "json_path", safeMdc(mdc, "jsonPath"));
        optionalField(json, "diagnostic_reference", typedMdc(mdc, "diagnosticReference",
                "http-error-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"));
        optionalField(json, "failure_type", typedMdc(mdc, "failureType", "[A-Za-z0-9_.$]+"));
        optionalField(json, "failure_origin", typedMdc(mdc, "failureOrigin",
                "[A-Za-z0-9_.$]+#[A-Za-z0-9_$<>]+:-?[0-9]+"));
        if (event.getThrowableProxy() != null) {
            optionalField(json, "exception_type",
                    limited(event.getThrowableProxy().getClassName()));
            optionalField(json, "root_exception_type",
                    limited(rootCause(event).getClassName()));
            optionalField(json, "root_exception_origin",
                    rootCauseOrigin(event));
        }
        json.setLength(json.length() - 1);
        json.append("}\n");
        return json.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public byte[] footerBytes() {
        return EMPTY;
    }

    private static String eventId(ILoggingEvent event) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, event.getLoggerName());
            update(digest, event.getLevel().levelStr);
            // getMessage() is the source template for parameterized SLF4J calls.
            // Its digest is emitted, never the text itself.
            update(digest, event.getMessage());
            return HEX.formatHex(digest.digest(), 0, 12);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static ch.qos.logback.classic.spi.IThrowableProxy rootCause(
            ILoggingEvent event
    ) {
        ch.qos.logback.classic.spi.IThrowableProxy current =
                event.getThrowableProxy();
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static String rootCauseOrigin(ILoggingEvent event) {
        ch.qos.logback.classic.spi.IThrowableProxy root = rootCause(event);
        var stack = root.getStackTraceElementProxyArray();
        if (stack == null || stack.length == 0) {
            return null;
        }
        StackTraceElement element = stack[0].getStackTraceElement();
        return limited(element.getClassName() + "#" + element.getMethodName()
                + ":" + element.getLineNumber());
    }

    private static void update(MessageDigest digest, String value) {
        if (value != null) {
            digest.update(value.getBytes(StandardCharsets.UTF_8));
        }
        digest.update((byte) 0);
    }

    private static String safeMdc(Map<String, String> mdc, String key) {
        if (mdc == null) {
            return null;
        }
        String value = mdc.get(key);
        if (value == null || value.isBlank() || value.length() > 128
                || !value.matches("[A-Za-z0-9._:-]+")) {
            return null;
        }
        return value;
    }

    private static String typedMdc(Map<String, String> mdc, String key, String pattern) {
        String value = mdc == null ? null : mdc.get(key);
        return value != null && value.length() <= MAX_TEXT && value.matches(pattern) ? value : null;
    }

    private static String limited(String value) {
        if (value == null) {
            return "";
        }
        return value.length() <= MAX_TEXT ? value : value.substring(0, MAX_TEXT);
    }

    private static void optionalField(StringBuilder json, String name, String value) {
        if (value != null && !value.isBlank()) {
            field(json, name, value);
        }
    }

    private static void field(StringBuilder json, String name, String value) {
        quote(json, name).append(':');
        quote(json, value).append(',');
    }

    private static StringBuilder quote(StringBuilder target, String value) {
        target.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> target.append("\\\"");
                case '\\' -> target.append("\\\\");
                case '\b' -> target.append("\\b");
                case '\f' -> target.append("\\f");
                case '\n' -> target.append("\\n");
                case '\r' -> target.append("\\r");
                case '\t' -> target.append("\\t");
                default -> {
                    if (c < 0x20) {
                        target.append(String.format("\\u%04x", (int) c));
                    } else {
                        target.append(c);
                    }
                }
            }
        }
        return target.append('"');
    }
}
