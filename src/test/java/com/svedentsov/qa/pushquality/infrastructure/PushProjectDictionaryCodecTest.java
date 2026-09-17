package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.infrastructure.PushProjectDictionaryCodec.DictionaryArtifactCoordinate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushProjectDictionaryCodecTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID SUBJECT_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000001"
    );
    private static final String CONTENT_DIGEST = "a".repeat(64);

    private final PushProjectDictionaryCodec codec =
        new PushProjectDictionaryCodec();

    @Test
    void encodesVersionedPlaintextAndBindsEveryCoordinateField() {
        byte[] plaintext = "[\"секретный бренд\"]"
            .getBytes(StandardCharsets.UTF_8);
        DictionaryArtifactCoordinate coordinate = coordinate(1);

        var first = codec.encode(coordinate, plaintext);
        var replay = codec.encode(coordinate, plaintext);

        assertThat(first.envelope()).isEqualTo(replay.envelope());
        assertThat(first.plaintextSha256())
            .isEqualTo(replay.plaintextSha256());
        assertThat(first.plaintextBytes())
            .isEqualTo(replay.plaintextBytes());
        assertThat(contains(first.envelope(), plaintext)).isTrue();
        assertThat(java.util.Arrays.copyOf(first.envelope(), 5))
            .containsExactly(
                (byte) 'P',
                (byte) 'Q',
                (byte) 'D',
                (byte) 'A',
                (byte) 2
            );
        assertThat(codec.decode(
            coordinate,
            first.envelope(),
            first.plaintextSha256(),
            first.plaintextBytes()
        )).isEqualTo(plaintext);
        assertThatThrownBy(() -> codec.decode(
            coordinate(2),
            first.envelope(),
            first.plaintextSha256(),
            first.plaintextBytes()
        )).isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("coordinate binding");
    }

    @Test
    void rejectsTamperingAndIncorrectIntegrityMetadata() {
        byte[] plaintext = "[]".getBytes(StandardCharsets.UTF_8);
        DictionaryArtifactCoordinate coordinate = coordinate(1);
        var encoded = codec.encode(coordinate, plaintext);
        byte[] tampered = encoded.envelope();
        tampered[tampered.length - 1] ^= 1;

        assertThatThrownBy(() -> codec.decode(
            coordinate,
            tampered,
            encoded.plaintextSha256(),
            encoded.plaintextBytes()
        )).isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("integrity");
        assertThatThrownBy(() -> codec.decode(
            coordinate,
            encoded.envelope(),
            "b".repeat(64),
            encoded.plaintextBytes()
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
