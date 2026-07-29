package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushExportDownloadTokenCodecTest {

    @TempDir
    Path temporary;

    @Test
    void tokenIsDeterministicScopedAndUsesDerivedKeyMaterial()
            throws Exception {
        byte[] storageKey = new byte[32];
        java.util.Arrays.fill(storageKey, (byte) 23);
        var codec = new PushExportDownloadTokenCodec(
                new PushQualityStorageProperties(
                        temporary.toString(),
                        Base64.getEncoder().encodeToString(storageKey)
                )
        );
        UUID projectId = UUID.randomUUID();
        String idempotencyHash = "a".repeat(64);

        String first = codec.token(
                projectId,
                "requester-1",
                idempotencyHash
        );
        String replay = codec.token(
                projectId,
                "requester-1",
                idempotencyHash
        );
        String otherRequester = codec.token(
                projectId,
                "requester-2",
                idempotencyHash
        );

        assertThat(first)
                .isEqualTo(replay)
                .isNotEqualTo(otherRequester);
        assertThat(codec.hash(first)).matches("[0-9a-f]{64}");
        assertThat(first).isNotEqualTo(directStorageKeyToken(
                storageKey,
                projectId,
                "requester-1",
                idempotencyHash
        ));
    }

    private static String directStorageKeyToken(
            byte[] key,
            UUID projectId,
            String requester,
            String idempotencyHash
    ) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        update(mac, "push-export-download-token-v2");
        update(mac, projectId.toString());
        update(mac, requester);
        update(mac, idempotencyHash);
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal());
    }

    private static void update(Mac mac, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        mac.update(java.nio.ByteBuffer.allocate(Integer.BYTES)
                .putInt(bytes.length)
                .array());
        mac.update(bytes);
    }
}
