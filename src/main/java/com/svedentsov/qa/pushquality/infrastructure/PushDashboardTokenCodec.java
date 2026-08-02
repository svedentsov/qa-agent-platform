package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushDashboardTokenPort;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotIdentity;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Deterministic opaque token codec. Only a SHA-256 token reference is stored.
 */
@Component
public final class PushDashboardTokenCodec
        implements PushDashboardTokenPort {

    private static final byte[] DOMAIN =
            "push-dashboard-snapshot-v1\0".getBytes(StandardCharsets.US_ASCII);

    private final PushQualityStorageProperties storage;

    public PushDashboardTokenCodec(PushQualityStorageProperties storage) {
        this.storage = storage;
    }

    public String token(
            SnapshotIdentity identity,
            Instant expiresAt
    ) {
        if (expiresAt == null) {
            throw new IllegalArgumentException(
                    "Push dashboard snapshot expiry is required"
            );
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(
                    storage.requireEncryptionKey(),
                    "HmacSHA256"
            ));
            mac.update(DOMAIN);
            byte[] expiry = ByteBuffer.allocate(Long.BYTES)
                    .putLong(expiresAt.toEpochMilli())
                    .array();
            mac.update(expiry);
            byte[] signed = mac.doFinal(identity.canonicalIdentity()
                    .getBytes(StandardCharsets.UTF_8));
            ByteBuffer token = ByteBuffer.allocate(
                    expiry.length + signed.length
            );
            token.put(expiry).put(signed);
            return Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(token.array());
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not create Push dashboard snapshot token",
                    exception
            );
        }
    }

    public String hash(String rawToken) {
        if (rawToken == null
                || !rawToken.matches("[A-Za-z0-9_-]{54}")) {
            throw new IllegalArgumentException(
                    "Push dashboard snapshot token is invalid"
            );
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(
                    rawToken.getBytes(StandardCharsets.US_ASCII)
            ));
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not hash Push dashboard snapshot token",
                    exception
            );
        }
    }

    public Instant embeddedExpiry(String rawToken) {
        if (rawToken == null
                || !rawToken.matches("[A-Za-z0-9_-]{54}")) {
            throw new IllegalArgumentException(
                    "Push dashboard snapshot token is invalid"
            );
        }
        byte[] decoded;
        try {
            decoded = Base64.getUrlDecoder().decode(rawToken);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(
                    "Push dashboard snapshot token is invalid",
                    error
            );
        }
        if (decoded.length != Long.BYTES + 32) {
            throw new IllegalArgumentException(
                    "Push dashboard snapshot token is invalid"
            );
        }
        return Instant.ofEpochMilli(
                ByteBuffer.wrap(decoded).getLong()
        );
    }
}
