package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.port.identity.PushRecipientHasher;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Produces project-separated recipient grouping keys. Missing optional ids do
 * not create a synthetic subject.
 */
@Component
public final class PushRecipientIdentityHasher implements PushRecipientHasher {

    private static final byte[] DERIVATION_DOMAIN =
        "pushquality-recipient-project-key-v1".getBytes(StandardCharsets.US_ASCII);

    private final PushQualityStorageProperties properties;

    public PushRecipientIdentityHasher(PushQualityStorageProperties properties) {
        this.properties = properties;
    }

    @Override
    public String hash(UUID projectId, String rawUserId) {
        if (projectId == null) {
            throw new IllegalArgumentException("projectId is required");
        }
        if (rawUserId == null || rawUserId.isBlank()) {
            return null;
        }
        try {
            Mac derivation = Mac.getInstance("HmacSHA256");
            derivation.init(new SecretKeySpec(
                properties.requireEncryptionKey(),
                "HmacSHA256"
            ));
            derivation.update(DERIVATION_DOMAIN);
            byte[] projectKey = derivation.doFinal(uuidBytes(projectId));

            Mac recipient = Mac.getInstance("HmacSHA256");
            recipient.init(new SecretKeySpec(projectKey, "HmacSHA256"));
            byte[] exactId = rawUserId.getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(recipient.doFinal(exactId));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not pseudonymize Push Quality recipient", exception);
        }
    }

    private static byte[] uuidBytes(UUID value) {
        return ByteBuffer.allocate(16)
            .putLong(value.getMostSignificantBits())
            .putLong(value.getLeastSignificantBits())
            .array();
    }
}
