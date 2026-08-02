package com.svedentsov.qa.pushquality.infrastructure;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.util.Objects;

/** Shared, format-neutral AES-256-GCM primitive for private artifact stores. */
final class PushQualityAesGcmCipher {

    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private PushQualityAesGcmCipher() {
    }

    static Cipher create(
            int mode,
            byte[] key,
            byte[] iv,
            byte[]... authenticatedData
    ) throws Exception {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(iv, "iv");
        Objects.requireNonNull(authenticatedData, "authenticatedData");
        if (key.length != KEY_BYTES || iv.length != IV_BYTES) {
            throw new IllegalArgumentException(
                    "Push Quality AES-GCM key or IV size is invalid"
            );
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(
                mode,
                new SecretKeySpec(key, "AES"),
                new GCMParameterSpec(TAG_BITS, iv)
        );
        for (byte[] part : authenticatedData) {
            cipher.updateAAD(Objects.requireNonNull(
                    part,
                    "authenticatedData part"
            ));
        }
        return cipher;
    }
}
