package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualitySnapshotTokenPort.CursorToken;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualitySnapshotTokenPort.SnapshotToken;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityStorageProperties;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualitySnapshotTokenPort.VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorQualitySnapshotTokenCodecTest {

    private final PushEvaluatorQualitySnapshotTokenCodec codec =
        new PushEvaluatorQualitySnapshotTokenCodec(
            new PushQualityStorageProperties("isolated-test-integrity-secret-0123456789"),
            new ObjectMapper().findAndRegisterModules()
        );

    @Test
    void roundTripsSignedPlaintextSnapshotAndCursorTokens() {
        SnapshotToken snapshot = new SnapshotToken(
            VERSION,
            UUID.fromString("10000000-0000-0000-0000-000000000001"),
            Instant.parse("2026-08-30T09:00:00Z"),
            Instant.parse("2026-08-30T09:15:00Z"),
            "filter-hash", "cohort-hash", 8, 42
        );
        CursorToken cursor = new CursorToken(VERSION, "snapshot-digest", 50);

        String snapshotRaw = codec.encode(snapshot);
        String cursorRaw = codec.encodeCursor(cursor);

        assertThat(new String(
            Base64.getUrlDecoder().decode(snapshotRaw),
            StandardCharsets.UTF_8
        )).contains("filter-hash", "cohort-hash");
        assertThat(codec.decode(snapshotRaw)).isEqualTo(snapshot);
        assertThat(codec.decodeCursor(cursorRaw)).isEqualTo(cursor);
        assertThat(codec.digest(snapshotRaw)).hasSize(64)
            .isEqualTo(codec.digest(snapshotRaw));
    }

    @Test
    void rejectsTamperingAndTokenTypeConfusion() {
        String snapshot = codec.encode(new SnapshotToken(
            VERSION,
            UUID.fromString("10000000-0000-0000-0000-000000000001"),
            Instant.parse("2026-08-30T09:00:00Z"),
            Instant.parse("2026-08-30T09:15:00Z"),
            "filter-hash", "cohort-hash", 8, 42
        ));
        String cursor = codec.encodeCursor(new CursorToken(
            VERSION, "snapshot-digest", 50
        ));
        int tamperAt = snapshot.length() / 2;
        char replacement = snapshot.charAt(tamperAt) == 'A'
            ? 'B' : 'A';
        String tampered = snapshot.substring(0, tamperAt) + replacement
            + snapshot.substring(tamperAt + 1);

        assertThatThrownBy(() -> codec.decode(tampered))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.decode(cursor))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.decodeCursor(snapshot))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
