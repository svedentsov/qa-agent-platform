package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ReferenceType;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.infrastructure
        .PushProjectDictionaryCipher.DictionaryArtifactCoordinate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushProjectDictionaryCipherTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID SUBJECT_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final String CONTENT_DIGEST = "a".repeat(64);

    private final PushProjectDictionaryCipher cipher =
            new PushProjectDictionaryCipher(
                    new PushQualityStorageProperties(
                            "./build/test-tov-reference-cipher",
                            Base64.getEncoder().encodeToString(new byte[32])
                    )
            );

    @Test
    void encryptsNondeterministicallyAndBindsEveryCoordinateField() {
        byte[] plaintext = "[\"секретный бренд\"]"
                .getBytes(StandardCharsets.UTF_8);
        DictionaryArtifactCoordinate coordinate = coordinate(1);

        var first = cipher.encrypt(coordinate, plaintext);
        var second = cipher.encrypt(coordinate, plaintext);

        assertThat(first.ciphertext()).isNotEqualTo(second.ciphertext());
        assertThat(contains(first.ciphertext(), plaintext)).isFalse();
        assertThat(cipher.decrypt(
                coordinate,
                first.ciphertext(),
                first.plaintextSha256(),
                first.plaintextBytes()
        )).isEqualTo(plaintext);
        assertThatThrownBy(() -> cipher.decrypt(
                coordinate(2),
                first.ciphertext(),
                first.plaintextSha256(),
                first.plaintextBytes()
        )).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("decrypt");
    }

    @Test
    void rejectsTamperingAndIncorrectIntegrityMetadata() {
        byte[] plaintext = "[]".getBytes(StandardCharsets.UTF_8);
        DictionaryArtifactCoordinate coordinate = coordinate(1);
        var encrypted = cipher.encrypt(coordinate, plaintext);
        byte[] tampered = encrypted.ciphertext();
        tampered[tampered.length - 1] ^= 1;

        assertThatThrownBy(() -> cipher.decrypt(
                coordinate,
                tampered,
                encrypted.plaintextSha256(),
                encrypted.plaintextBytes()
        )).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt(
                coordinate,
                encrypted.ciphertext(),
                "b".repeat(64),
                encrypted.plaintextBytes()
        )).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("integrity");
    }

    private static DictionaryArtifactCoordinate coordinate(long revision) {
        return new DictionaryArtifactCoordinate(
                PROJECT_ID,
                ReferenceType.BRAND_DICTIONARY,
                "DRAFT",
                SUBJECT_ID,
                revision,
                CONTENT_DIGEST
        );
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        for (int start = 0; start <= haystack.length - needle.length;
             start++) {
            int index = 0;
            while (index < needle.length
                    && haystack[start + index] == needle[index]) {
                index++;
            }
            if (index == needle.length) {
                return true;
            }
        }
        return false;
    }
}
