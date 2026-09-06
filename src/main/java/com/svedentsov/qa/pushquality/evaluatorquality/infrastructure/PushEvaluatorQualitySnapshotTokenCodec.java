package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualitySnapshotTokenPort;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityStorageProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Signed plaintext token codec. Payloads are versioned and inspectable while
 * HMAC preserves type separation and tamper evidence without encryption.
 */
@Component
public final class PushEvaluatorQualitySnapshotTokenCodec
    implements PushEvaluatorQualitySnapshotTokenPort {

    private static final byte[] SNAPSHOT_AAD =
        "push-evaluator-quality-snapshot-v1\0"
            .getBytes(StandardCharsets.US_ASCII);
    private static final byte[] CURSOR_AAD =
        "push-evaluator-quality-cursor-v1\0"
            .getBytes(StandardCharsets.US_ASCII);
    private static final byte[] TOKEN_MAGIC = {'P', 'Q', 'S', 'T', 2};
    private static final int SIGNATURE_BYTES = 32;

    private final PushQualityStorageProperties storage;
    private final ObjectMapper mapper;

    public PushEvaluatorQualitySnapshotTokenCodec(
        PushQualityStorageProperties storage,
        ObjectMapper mapper
    ) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    public String encode(SnapshotToken token) {
        return sign(token, SNAPSHOT_AAD);
    }

    @Override
    public SnapshotToken decode(String rawToken) {
        SnapshotToken value = verify(
            rawToken,
            SNAPSHOT_AAD,
            SnapshotToken.class
        );
        if (!VERSION.equals(value.version())) {
            throw invalid(null);
        }
        return value;
    }

    @Override
    public String encodeCursor(CursorToken cursor) {
        return sign(cursor, CURSOR_AAD);
    }

    @Override
    public CursorToken decodeCursor(String rawCursor) {
        CursorToken value = verify(
            rawCursor,
            CURSOR_AAD,
            CursorToken.class
        );
        if (!VERSION.equals(value.version()) || value.offset() < 0) {
            throw invalid(null);
        }
        return value;
    }

    @Override
    public String digest(String rawToken) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(requiredToken(rawToken).getBytes(StandardCharsets.US_ASCII)));
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("Could not hash snapshot token", error);
        }
    }

    private String sign(Object value, byte[] domain) {
        try {
            byte[] payload = mapper.writeValueAsBytes(value);
            ByteBuffer unsigned = ByteBuffer.allocate(
                TOKEN_MAGIC.length + Integer.BYTES + payload.length
            );
            unsigned.put(TOKEN_MAGIC).putInt(payload.length).put(payload);
            byte[] signed = unsigned.array();
            byte[] signature = signature(domain, signed);
            ByteBuffer token = ByteBuffer.allocate(
                signed.length + signature.length
            );
            token.put(signed).put(signature);
            return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(token.array());
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not create evaluator quality snapshot token", error
            );
        }
    }

    private <T> T verify(String raw, byte[] domain, Class<T> type) {
        try {
            byte[] token = Base64.getUrlDecoder().decode(
                requiredToken(raw)
            );
            int minimum = TOKEN_MAGIC.length + Integer.BYTES
                + SIGNATURE_BYTES + 2;
            if (token.length < minimum) {
                throw invalid(null);
            }
            int unsignedBytes = token.length - SIGNATURE_BYTES;
            byte[] unsigned = java.util.Arrays.copyOfRange(
                token,
                0,
                unsignedBytes
            );
            byte[] suppliedSignature = java.util.Arrays.copyOfRange(
                token,
                unsignedBytes,
                token.length
            );
            if (!MessageDigest.isEqual(
                suppliedSignature,
                signature(domain, unsigned)
            )) {
                throw invalid(null);
            }
            ByteBuffer envelope = ByteBuffer.wrap(unsigned);
            byte[] magic = new byte[TOKEN_MAGIC.length];
            envelope.get(magic);
            if (!MessageDigest.isEqual(TOKEN_MAGIC, magic)) {
                throw invalid(null);
            }
            int payloadBytes = envelope.getInt();
            if (payloadBytes < 2 || payloadBytes != envelope.remaining()) {
                throw invalid(null);
            }
            byte[] payload = new byte[payloadBytes];
            envelope.get(payload);
            return mapper.readValue(payload, type);
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Exception error) {
            throw invalid(error);
        }
    }

    private byte[] signature(byte[] domain, byte[] unsigned)
        throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
            storage.integritySigningKey(),
            "HmacSHA256"
        ));
        mac.update(domain);
        return mac.doFinal(unsigned);
    }

    private static String requiredToken(String value) {
        if (value == null || value.isBlank() || value.length() > 4096
            || !value.matches("[A-Za-z0-9_-]+")) {
            throw invalid(null);
        }
        return value;
    }

    private static IllegalArgumentException invalid(Throwable cause) {
        return new IllegalArgumentException(
            "Evaluator quality snapshot token is invalid", cause
        );
    }
}
