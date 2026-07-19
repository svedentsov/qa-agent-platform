package com.svedentsov.qa.audit.query;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditCursorCodecTest {

    private static final String SECRET = "audit-cursor-test-secret-with-at-least-32-bytes";
    private static final Instant NOW = Instant.parse("2026-07-16T10:00:00Z");
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    @Test
    void roundTripsSignedSnapshotAndRejectsTamperingOrContextReuse() {
        AuditCursorCodec codec = codec(NOW);
        UUID eventId = UUID.randomUUID();
        String cursor = codec.encode(NOW, NOW.minusSeconds(5), eventId, "filter-a", "scope-a");

        AuditCursorCodec.CursorPayload decoded = codec.decode(cursor, "filter-a", "scope-a");
        assertThat(decoded.snapshotAt()).isEqualTo(NOW);
        assertThat(decoded.lastOccurredAt()).isEqualTo(NOW.minusSeconds(5));
        assertThat(decoded.lastEventId()).isEqualTo(eventId);

        String tampered = cursor.substring(0, cursor.length() - 1)
                + (cursor.endsWith("A") ? "B" : "A");
        assertInvalid(() -> codec.decode(tampered, "filter-a", "scope-a"));
        assertInvalid(() -> codec.decode(cursor, "filter-b", "scope-a"));
        assertInvalid(() -> codec.decode(cursor, "filter-a", "scope-b"));

        String[] parts = cursor.split("\\.", -1);
        String signature = parts[1];
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        int finalIndex = alphabet.indexOf(signature.charAt(signature.length() - 1));
        assertThat(finalIndex).isGreaterThanOrEqualTo(0).isLessThan(63);
        assertThat(finalIndex % 4).isZero();
        String nonCanonicalSignature = signature.substring(0, signature.length() - 1)
                + alphabet.charAt(finalIndex + 1);
        assertThat(Base64.getUrlDecoder().decode(nonCanonicalSignature))
                .containsExactly(Base64.getUrlDecoder().decode(signature));
        String nonCanonicalAlias = parts[0] + "." + nonCanonicalSignature;
        assertInvalid(() -> codec.decode(nonCanonicalAlias, "filter-a", "scope-a"));
    }

    @Test
    void rejectsExpiredCursorAndFailsClosedWithoutStrongSecret() {
        String cursor = codec(NOW).encode(
                NOW, NOW.minusSeconds(1), UUID.randomUUID(), "filter", "scope"
        );
        assertInvalid(() -> codec(NOW.plus(Duration.ofMinutes(16))).decode(cursor, "filter", "scope"));

        AuditCursorCodec unconfigured = new AuditCursorCodec(
                MAPPER, "short", Duration.ofMinutes(15), Clock.fixed(NOW, ZoneOffset.UTC)
        );
        assertThatThrownBy(() -> unconfigured.encode(
                NOW, NOW, UUID.randomUUID(), "filter", "scope"
        )).isInstanceOfSatisfying(AuditQueryException.class,
                error -> assertThat(error.code()).isEqualTo("AUDIT_SOURCE_INCOMPLETE"));
    }

    private AuditCursorCodec codec(Instant now) {
        return new AuditCursorCodec(
                MAPPER, SECRET, Duration.ofMinutes(15), Clock.fixed(now, ZoneOffset.UTC)
        );
    }

    private void assertInvalid(Runnable operation) {
        assertThatThrownBy(operation::run)
                .isInstanceOfSatisfying(AuditQueryException.class,
                        error -> assertThat(error.code()).isEqualTo("AUDIT_CURSOR_INVALID"));
    }
}
