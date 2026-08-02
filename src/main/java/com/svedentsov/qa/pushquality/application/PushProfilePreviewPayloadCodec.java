package com.svedentsov.qa.pushquality.application;

import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.MAX_PRIVATE_PAYLOAD_BYTES;

/** Compact non-JSON codec so private text cannot enter generic serializers. */
@Component
public final class PushProfilePreviewPayloadCodec {

    private static final int HEADER_BYTES = Integer.BYTES * 2;

    public byte[] encode(String title, String description) {
        byte[] titleBytes = Objects.requireNonNull(title, "title")
                .getBytes(StandardCharsets.UTF_8);
        byte[] descriptionBytes = Objects.requireNonNull(
                description,
                "description"
        ).getBytes(StandardCharsets.UTF_8);
        try {
            int length = Math.addExact(
                    HEADER_BYTES,
                    Math.addExact(titleBytes.length, descriptionBytes.length)
            );
            if (length > MAX_PRIVATE_PAYLOAD_BYTES) {
                throw new IllegalArgumentException(
                        "Private preview input exceeds the byte limit"
                );
            }
            return ByteBuffer.allocate(length)
                    .putInt(titleBytes.length)
                    .put(titleBytes)
                    .putInt(descriptionBytes.length)
                    .put(descriptionBytes)
                    .array();
        } finally {
            Arrays.fill(titleBytes, (byte) 0);
            Arrays.fill(descriptionBytes, (byte) 0);
        }
    }

    public PrivatePreviewContent decode(byte[] payload) {
        Objects.requireNonNull(payload, "payload");
        if (payload.length < HEADER_BYTES
                || payload.length > MAX_PRIVATE_PAYLOAD_BYTES) {
            throw new IllegalArgumentException(
                    "Private preview artifact payload is invalid"
            );
        }
        ByteBuffer buffer = ByteBuffer.wrap(payload);
        int titleLength = boundedLength(buffer, payload.length);
        byte[] title = new byte[titleLength];
        buffer.get(title);
        int descriptionLength = boundedLength(buffer, payload.length);
        byte[] description = new byte[descriptionLength];
        buffer.get(description);
        try {
            if (buffer.hasRemaining()) {
                throw new IllegalArgumentException(
                        "Private preview artifact has trailing data"
                );
            }
            return new PrivatePreviewContent(
                    new String(title, StandardCharsets.UTF_8),
                    new String(description, StandardCharsets.UTF_8)
            );
        } finally {
            Arrays.fill(title, (byte) 0);
            Arrays.fill(description, (byte) 0);
        }
    }

    private static int boundedLength(ByteBuffer buffer, int total) {
        if (buffer.remaining() < Integer.BYTES) {
            throw new IllegalArgumentException(
                    "Private preview artifact is truncated"
            );
        }
        int length = buffer.getInt();
        if (length < 1 || length > total || length > buffer.remaining()) {
            throw new IllegalArgumentException(
                    "Private preview artifact field length is invalid"
            );
        }
        return length;
    }

    public record PrivatePreviewContent(String title, String description) {

        public PrivatePreviewContent {
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(description, "description");
        }

        @Override
        public String toString() {
            return "PrivatePreviewContent[REDACTED_PUSH_CONTENT]";
        }
    }
}
