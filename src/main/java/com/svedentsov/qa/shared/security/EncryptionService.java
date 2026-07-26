package com.svedentsov.qa.shared.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;

@Service
public final class EncryptionService {

    private static final String VERSION = "v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int KEY_BYTES = 32;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();
    private static final Set<String> PRODUCTION_PROFILES = Set.of("prod", "production");

    private final SecretKeySpec secretKey;
    private final String keyId;
    private final SecureRandom secureRandom;

    @Autowired
    public EncryptionService(
            Environment environment,
            @Value("${app.security.integration-encryption.key-file:}") String keyFile
    ) {
        this(loadKey(environment, keyFile), null, new SecureRandom());
    }

    EncryptionService(byte[] key, String configuredKeyId, SecureRandom secureRandom) {
        if (key == null || key.length != KEY_BYTES) {
            throw new IllegalArgumentException("Integration encryption requires a 256-bit key");
        }
        this.secretKey = new SecretKeySpec(key.clone(), "AES");
        this.keyId = configuredKeyId == null || configuredKeyId.isBlank()
                ? deriveKeyId(key)
                : requireKeyId(configuredKeyId);
        this.secureRandom = secureRandom == null ? new SecureRandom() : secureRandom;
    }

    public String encrypt(String value) {
        if (value == null) {
            return null;
        }

        try {
            byte[] nonce = new byte[NONCE_BYTES];
            secureRandom.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(aad());
            byte[] ciphertextAndTag = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return String.join(
                    ".",
                    VERSION,
                    keyId,
                    ENCODER.encodeToString(nonce),
                    ENCODER.encodeToString(ciphertextAndTag)
            );
        } catch (Exception exception) {
            throw new IllegalStateException("Integration secret encryption failed");
        }
    }

    public String decrypt(String value) {
        if (value == null) {
            return null;
        }

        try {
            String[] parts = value.split("\\.", -1);
            if (parts.length != 4
                    || !VERSION.equals(parts[0])
                    || !keyId.equals(parts[1])) {
                throw new IllegalArgumentException("Unsupported integration secret envelope");
            }
            byte[] nonce = DECODER.decode(parts[2]);
            byte[] ciphertextAndTag = DECODER.decode(parts[3]);
            if (nonce.length != NONCE_BYTES || ciphertextAndTag.length < TAG_BITS / 8) {
                throw new IllegalArgumentException("Invalid integration secret envelope");
            }

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(aad());
            return new String(cipher.doFinal(ciphertextAndTag), StandardCharsets.UTF_8);
        } catch (AEADBadTagException exception) {
            throw new IllegalStateException("Integration secret authentication failed");
        } catch (Exception exception) {
            throw new IllegalStateException("Integration secret decryption failed");
        }
    }

    private byte[] aad() {
        return ("qa-agent-platform|integration-secret|" + VERSION + "|" + keyId)
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] loadKey(Environment environment, String keyFile) {
        boolean production = Arrays.stream(environment.getActiveProfiles())
                .map(profile -> profile.toLowerCase(Locale.ROOT))
                .anyMatch(PRODUCTION_PROFILES::contains);
        if (keyFile == null || keyFile.isBlank()) {
            if (production) {
                throw new IllegalStateException("Integration encryption key file is required in production");
            }
            byte[] ephemeral = new byte[KEY_BYTES];
            new SecureRandom().nextBytes(ephemeral);
            return ephemeral;
        }

        try {
            Path path = Path.of(keyFile).toAbsolutePath().normalize();
            if (!Files.isRegularFile(path) || Files.isSymbolicLink(path)) {
                throw new IllegalStateException("Integration encryption key file is not a regular file");
            }
            byte[] decoded = Base64.getDecoder().decode(Files.readString(path, StandardCharsets.US_ASCII).strip());
            if (decoded.length != KEY_BYTES) {
                throw new IllegalStateException("Integration encryption key file must contain a base64 256-bit key");
            }
            return decoded;
        } catch (IllegalStateException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("Integration encryption key file cannot be loaded");
        }
    }

    private static String deriveKeyId(byte[] key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key);
            return "int-" + ENCODER.encodeToString(Arrays.copyOf(digest, 9));
        } catch (Exception exception) {
            throw new IllegalStateException("Integration encryption key id cannot be derived");
        }
    }

    private static String requireKeyId(String value) {
        String normalized = value.strip();
        if (!normalized.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Invalid integration encryption key id");
        }
        return normalized;
    }
}
