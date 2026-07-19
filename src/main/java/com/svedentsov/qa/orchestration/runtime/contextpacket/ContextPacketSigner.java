package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/** Signs with one active key and verifies against an immutable active-plus-retired key ring. */
final class ContextPacketSigner {

    static final int MIN_SECRET_BYTES = 32;
    private static final int MAX_KEY_ID_LENGTH = 160;
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final Pattern KEY_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}");
    private static final Pattern BASE64_URL_SIGNATURE = Pattern.compile("[A-Za-z0-9_-]{43}");

    private final ContextPacketCodec codec;
    private final boolean enabled;
    private final String activeKeyId;
    private final byte[] activeKey;
    private final Map<String, byte[]> verificationKeys;

    ContextPacketSigner(AgentWorkflowProperties properties, ContextPacketCodec codec) {
        AgentWorkflowProperties source = Objects.requireNonNull(properties, "properties");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.enabled = source.isSignedContextPacketEnabled();
        this.activeKeyId = normalizeKeyId(source.getSignedContextPacketKeyId());
        this.activeKey = secretBytes(source.getSignedContextPacketSecret());
        Map<String, byte[]> keys = new LinkedHashMap<>();
        Map<String, String> configured = source.getSignedContextPacketVerificationKeys();
        if (configured != null) {
            configured.forEach((keyId, secret) -> {
                String normalized = normalizeKeyId(keyId);
                if (normalized == null) {
                    throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED,
                            "ContextPacket verification key id must not be blank");
                }
                if (keys.putIfAbsent(normalized, secretBytes(secret)) != null) {
                    throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED,
                            "ContextPacket verification key ids must be unique after trimming");
                }
            });
        }
        this.verificationKeys = java.util.Collections.unmodifiableMap(keys);
    }

    boolean enabled() {
        return enabled;
    }

    String activeKeyId() {
        requireConfiguration();
        return activeKeyId;
    }

    AgentContextPacket sign(AgentContextPacket unsigned) {
        requireConfiguration();
        AgentContextPacket packet = Objects.requireNonNull(unsigned, "unsigned");
        if (!activeKeyId.equals(packet.keyId())) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED,
                    "ContextPacket was assembled for a key that is not active");
        }
        String signature = Base64.getUrlEncoder().withoutPadding().encodeToString(
                hmac(activeKey, codec.canonicalUnsigned(packet))
        );
        return packet.withSignature(signature);
    }

    void verify(AgentContextPacket packet) {
        AgentContextPacket value = Objects.requireNonNull(packet, "packet");
        String signature = value.integritySignature();
        if (signature == null || !BASE64_URL_SIGNATURE.matcher(signature).matches()) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_SIGNATURE,
                    "ContextPacket signature must be canonical unpadded Base64URL");
        }
        byte[] expected = hmac(verificationKey(value.keyId()), codec.canonicalUnsigned(value));
        byte[] actual;
        try {
            actual = Base64.getUrlDecoder().decode(signature);
        } catch (IllegalArgumentException error) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_SIGNATURE,
                    "ContextPacket signature is not Base64URL", error);
        }
        if (!MessageDigest.isEqual(expected, actual)) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_SIGNATURE,
                    "ContextPacket signature verification failed");
        }
    }

    void requireConfiguration() {
        if (!enabled) {
            return;
        }
        if (!validKeyId(activeKeyId) || activeKey == null || activeKey.length < MIN_SECRET_BYTES) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED,
                    "ContextPacket active key id and secret of at least 32 bytes are required");
        }
        byte[] duplicate = verificationKeys.get(activeKeyId);
        if (duplicate != null) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED,
                    "ContextPacket active key must not be duplicated in verification keys");
        }
        verificationKeys.forEach((keyId, secret) -> {
            if (!validKeyId(keyId) || secret == null || secret.length < MIN_SECRET_BYTES) {
                throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED,
                        "Every ContextPacket verification key requires a valid id and 32-byte secret");
            }
        });
    }

    private byte[] verificationKey(String keyId) {
        if (activeKeyId != null && activeKeyId.equals(keyId)) {
            if (activeKey == null || activeKey.length < MIN_SECRET_BYTES) {
                throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED,
                        "ContextPacket active verification key is not configured");
            }
            return activeKey.clone();
        }
        byte[] retired = verificationKeys.get(keyId);
        if (retired == null || retired.length < MIN_SECRET_BYTES) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_UNKNOWN_KEY,
                    "ContextPacket key id is unknown or retired outside the verification window");
        }
        return retired.clone();
    }

    private byte[] hmac(byte[] key, byte[] payload) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
            return mac.doFinal(payload);
        } catch (Exception error) {
            throw failure(AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED,
                    "ContextPacket HMAC is unavailable", error);
        }
    }

    private String normalizeKeyId(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private byte[] secretBytes(String value) {
        return value == null ? null : value.getBytes(StandardCharsets.UTF_8).clone();
    }

    static boolean validKeyId(String value) {
        return value != null
                && value.length() <= MAX_KEY_ID_LENGTH
                && KEY_ID.matcher(value).matches();
    }

    private AgentContextPacketException failure(AgentContextPacketFailureCode code, String message) {
        return new AgentContextPacketException(code, message);
    }

    private AgentContextPacketException failure(
            AgentContextPacketFailureCode code,
            String message,
            Throwable cause
    ) {
        return new AgentContextPacketException(code, message, cause);
    }
}
