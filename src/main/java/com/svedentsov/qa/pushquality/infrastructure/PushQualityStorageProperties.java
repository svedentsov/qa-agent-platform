package com.svedentsov.qa.pushquality.infrastructure;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.Base64;

@Component
public final class PushQualityStorageProperties {

    public static final long MAX_UPLOAD_BYTES = 10_485_760L;

    private final Path root;
    private final byte[] encryptionKey;

    public PushQualityStorageProperties(
            @Value("${app.pushquality.storage.root:./data/pushquality}") String root,
            @Value("${app.pushquality.storage.encryption-key:}") String encryptionKey
    ) {
        this.root = Path.of(root).toAbsolutePath().normalize();
        this.encryptionKey = decode(encryptionKey);
        if (this.encryptionKey.length != 0 && this.encryptionKey.length != 32) {
            throw new IllegalStateException(
                    "Push Quality storage encryption key must be a base64-encoded 256-bit key"
            );
        }
    }

    public Path root() {
        return root;
    }

    public byte[] requireEncryptionKey() {
        if (encryptionKey.length != 32) {
            throw new IllegalStateException(
                    "PUSHQUALITY_STORAGE_ENCRYPTION_KEY must be configured before using Push Quality"
            );
        }
        return encryptionKey.clone();
    }

    private static byte[] decode(String value) {
        if (value == null || value.isBlank()) {
            return new byte[0];
        }
        try {
            return Base64.getDecoder().decode(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Push Quality storage encryption key is not valid base64",
                    exception
            );
        }
    }
}
