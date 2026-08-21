package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualitySnapshotTokenPort;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityStorageProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;

/** AES-GCM codec: token payloads are both opaque and tamper evident. */
@Component
public final class PushEvaluatorQualitySnapshotTokenCodec
    implements PushEvaluatorQualitySnapshotTokenPort {

    private static final byte[] SNAPSHOT_AAD =
        "push-evaluator-quality-snapshot-v1\0"
            .getBytes(StandardCharsets.US_ASCII);
    private static final byte[] CURSOR_AAD =
        "push-evaluator-quality-cursor-v1\0"
            .getBytes(StandardCharsets.US_ASCII);
    private static final int IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;

    private final PushQualityStorageProperties storage;
    private final ObjectMapper mapper;
    private final SecureRandom random;

    @Autowired
    public PushEvaluatorQualitySnapshotTokenCodec(
        PushQualityStorageProperties storage,
        ObjectMapper mapper
    ) {
        this(storage, mapper, new SecureRandom());
    }

    PushEvaluatorQualitySnapshotTokenCodec(
        PushQualityStorageProperties storage,
        ObjectMapper mapper,
        SecureRandom random
    ) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.random = Objects.requireNonNull(random, "random");
    }

    @Override
    public String encode(SnapshotToken token) {
        return encrypt(token, SNAPSHOT_AAD);
    }

    @Override
    public SnapshotToken decode(String rawToken) {
        SnapshotToken value = decrypt(rawToken, SNAPSHOT_AAD, SnapshotToken.class);
        if (!VERSION.equals(value.version())) {
            throw invalid(null);
        }
        return value;
    }

    @Override
    public String encodeCursor(CursorToken cursor) {
        return encrypt(cursor, CURSOR_AAD);
    }

    @Override
    public CursorToken decodeCursor(String rawCursor) {
        CursorToken value = decrypt(rawCursor, CURSOR_AAD, CursorToken.class);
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

    private String encrypt(Object value, byte[] aad) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                Cipher.ENCRYPT_MODE,
                new SecretKeySpec(storage.requireEncryptionKey(), "AES"),
                new GCMParameterSpec(GCM_TAG_BITS, iv)
            );
            cipher.updateAAD(aad);
            byte[] encrypted = cipher.doFinal(mapper.writeValueAsBytes(value));
            byte[] payload = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, payload, 0, iv.length);
            System.arraycopy(encrypted, 0, payload, iv.length, encrypted.length);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(payload);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not create evaluator quality snapshot token", error
            );
        }
    }

    private <T> T decrypt(String raw, byte[] aad, Class<T> type) {
        try {
            byte[] payload = Base64.getUrlDecoder().decode(requiredToken(raw));
            if (payload.length <= IV_BYTES + 16) throw invalid(null);
            byte[] iv = java.util.Arrays.copyOfRange(payload, 0, IV_BYTES);
            byte[] encrypted = java.util.Arrays.copyOfRange(
                payload, IV_BYTES, payload.length
            );
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                Cipher.DECRYPT_MODE,
                new SecretKeySpec(storage.requireEncryptionKey(), "AES"),
                new GCMParameterSpec(GCM_TAG_BITS, iv)
            );
            cipher.updateAAD(aad);
            return mapper.readValue(cipher.doFinal(encrypted), type);
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Exception error) {
            throw invalid(error);
        }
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
