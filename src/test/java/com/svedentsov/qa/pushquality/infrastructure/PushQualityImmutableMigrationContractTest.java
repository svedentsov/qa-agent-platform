package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushQualityImmutableMigrationContractTest {

    private static final String V490 =
            "/db/migration/"
                    + "V490__Allow_chat_deletion_with_source_binding_origins.sql";
    private static final String V490_NORMALIZED_SHA256 =
            "4fb12d56bf24e197b216d97f3e6b7e8f9ee3c950a102738f9a1881eccea812ec";

    @Test
    void appliedV490RemainsByteStableAcrossPlatforms()
            throws IOException, NoSuchAlgorithmException {
        try (InputStream stream = getClass().getResourceAsStream(V490)) {
            assertThat(stream).as("published V490 resource").isNotNull();
            String normalized = new String(
                    stream.readAllBytes(),
                    StandardCharsets.UTF_8
            ).replace("\r\n", "\n").replace('\r', '\n');
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    normalized.getBytes(StandardCharsets.UTF_8)
            );

            assertThat(HexFormat.of().formatHex(digest))
                    .isEqualTo(V490_NORMALIZED_SHA256);
        }
    }
}
