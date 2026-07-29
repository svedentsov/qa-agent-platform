package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportTokenCodec;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Component
public final class PushExportDownloadTokenCodec implements ExportTokenCodec {

    private static final String VERSION = "push-export-download-token-v2";
    private static final byte[] KEY_SALT =
            "pushquality-export-token-hkdf-salt-v1"
                    .getBytes(StandardCharsets.US_ASCII);
    private static final byte[] KEY_INFO =
            "pushquality/export-download-token/key/v1"
                    .getBytes(StandardCharsets.US_ASCII);
    private final PushQualityStorageProperties properties;

    public PushExportDownloadTokenCodec(PushQualityStorageProperties properties) {
        this.properties = properties;
    }

    @Override
    public String token(
            UUID projectId,
            String requesterId,
            String idempotencyKeyHash
    ) {
        if (projectId == null
                || requesterId == null
                || requesterId.isBlank()
                || idempotencyKeyHash == null
                || !idempotencyKeyHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("invalid export token context");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(
                    tokenSigningKey(),
                    "HmacSHA256"
            ));
            update(mac, VERSION);
            update(mac, projectId.toString());
            update(mac, requesterId);
            update(mac, idempotencyKeyHash);
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal());
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not derive Push Quality export token",
                    exception
            );
        }
    }

    private byte[] tokenSigningKey() throws Exception {
        Mac extract = Mac.getInstance("HmacSHA256");
        extract.init(new SecretKeySpec(KEY_SALT, "HmacSHA256"));
        byte[] pseudoRandomKey = extract.doFinal(
                properties.requireEncryptionKey()
        );
        try {
            Mac expand = Mac.getInstance("HmacSHA256");
            expand.init(new SecretKeySpec(
                    pseudoRandomKey,
                    "HmacSHA256"
            ));
            expand.update(KEY_INFO);
            expand.update((byte) 1);
            return expand.doFinal();
        } finally {
            java.util.Arrays.fill(pseudoRandomKey, (byte) 0);
        }
    }

    @Override
    public String hash(String rawToken) {
        if (rawToken == null || rawToken.length() < 32 || rawToken.length() > 200) {
            throw new IllegalArgumentException("invalid export download token");
        }
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(rawToken.getBytes(StandardCharsets.US_ASCII))
            );
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void update(Mac mac, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        mac.update(java.nio.ByteBuffer.allocate(Integer.BYTES)
                .putInt(bytes.length)
                .array());
        mac.update(bytes);
    }
}
