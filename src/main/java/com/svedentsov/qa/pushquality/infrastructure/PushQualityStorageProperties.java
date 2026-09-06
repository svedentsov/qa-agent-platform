package com.svedentsov.qa.pushquality.infrastructure;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
public final class PushQualityStorageProperties {

    public static final long MAX_UPLOAD_BYTES = 10_485_760L;

    private final byte[] integritySigningKey;

    @Autowired
    public PushQualityStorageProperties(
        @Value("${app.pushquality.integrity.hmac-secret:local-development-only-pushquality-integrity-hmac-key}")
        String integrityHmacSecret
    ) {
        if (integrityHmacSecret == null
            || integrityHmacSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                "Push Quality integrity HMAC secret must contain at least 32 UTF-8 bytes"
            );
        }
        this.integritySigningKey = integrityHmacSecret
            .getBytes(StandardCharsets.UTF_8);
    }

    public byte[] integritySigningKey() {
        return integritySigningKey.clone();
    }

}
