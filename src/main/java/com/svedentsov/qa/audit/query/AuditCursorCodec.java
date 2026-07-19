package com.svedentsov.qa.audit.query;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Component
public final class AuditCursorCodec {

    private static final int VERSION = 1;
    private static final int MAX_CURSOR_LENGTH = 4096;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final Duration ttl;
    private final byte[] secret;
    private final String keyId;

    @Autowired
    public AuditCursorCodec(
            ObjectMapper objectMapper,
            @Value("${app.audit.cursor.hmac-secret:}") String secret,
            @Value("${app.audit.cursor.ttl:PT15M}") Duration ttl
    ) {
        this(objectMapper, secret, ttl, Clock.systemUTC());
    }

    public AuditCursorCodec(ObjectMapper objectMapper, String secret, Duration ttl, Clock clock) {
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.ttl = ttl == null ? Duration.ofMinutes(15) : ttl;
        this.secret = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        this.keyId = this.secret.length == 0 ? "unconfigured" : hashBytes(this.secret).substring(0, 12);
    }

    public String hash(String canonical) {
        return hashBytes(canonical.getBytes(StandardCharsets.UTF_8));
    }

    public String encode(
            Instant snapshotAt,
            Instant lastOccurredAt,
            UUID lastEventId,
            String filterHash,
            String scopeHash
    ) {
        requireConfigured();
        Instant issuedAt = clock.instant();
        CursorPayload payload = new CursorPayload(
                VERSION, issuedAt, issuedAt.plus(ttl), snapshotAt, lastOccurredAt,
                lastEventId, filterHash, scopeHash, keyId
        );
        try {
            byte[] json = objectMapper.writeValueAsBytes(payload);
            return ENCODER.encodeToString(json) + "." + ENCODER.encodeToString(sign(json));
        } catch (Exception exception) {
            throw AuditQueryException.invalidCursor();
        }
    }

    public CursorPayload decode(String cursor, String expectedFilterHash, String expectedScopeHash) {
        CursorPayload payload = decodeScopeBound(cursor, expectedScopeHash);
        verifyFilterBinding(payload, expectedFilterHash);
        return payload;
    }

    public CursorPayload decodeScopeBound(String cursor, String expectedScopeHash) {
        requireConfigured();
        if (cursor == null || cursor.isBlank() || cursor.length() > MAX_CURSOR_LENGTH) {
            throw AuditQueryException.invalidCursor();
        }
        try {
            String[] parts = cursor.split("\\.", -1);
            if (parts.length != 2) {
                throw AuditQueryException.invalidCursor();
            }
            byte[] json = decodeCanonical(parts[0]);
            byte[] suppliedSignature = decodeCanonical(parts[1]);
            if (!MessageDigest.isEqual(sign(json), suppliedSignature)) {
                throw AuditQueryException.invalidCursor();
            }
            CursorPayload payload = objectMapper.readValue(json, CursorPayload.class);
            Instant now = clock.instant();
            if (payload.version() != VERSION
                    || payload.issuedAt() == null || payload.expiresAt() == null
                    || payload.snapshotAt() == null || payload.lastOccurredAt() == null
                    || payload.lastEventId() == null
                    || payload.issuedAt().isAfter(now.plusSeconds(5))
                    || !payload.expiresAt().isAfter(now)
                    || payload.expiresAt().isAfter(payload.issuedAt().plus(ttl).plusSeconds(1))
                    || !keyId.equals(payload.keyId())
                    || !MessageDigest.isEqual(bytes(expectedScopeHash), bytes(payload.scopeHash()))) {
                throw AuditQueryException.invalidCursor();
            }
            return payload;
        } catch (AuditQueryException exception) {
            throw exception;
        } catch (Exception exception) {
            throw AuditQueryException.invalidCursor();
        }
    }

    public void verifyFilterBinding(CursorPayload payload, String expectedFilterHash) {
        if (payload == null
                || !MessageDigest.isEqual(bytes(expectedFilterHash), bytes(payload.filterHash()))) {
            throw AuditQueryException.invalidCursor();
        }
    }

    private void requireConfigured() {
        if (secret.length < 32 || ttl.isNegative() || ttl.isZero() || ttl.compareTo(Duration.ofHours(24)) > 0) {
            throw AuditQueryException.unavailable();
        }
    }

    private byte[] sign(byte[] content) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        return mac.doFinal(content);
    }

    private static byte[] decodeCanonical(String encoded) {
        byte[] decoded = DECODER.decode(encoded);
        if (!ENCODER.encodeToString(decoded).equals(encoded)) {
            throw AuditQueryException.invalidCursor();
        }
        return decoded;
    }

    private static String hashBytes(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static byte[] bytes(String value) {
        return value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
    }

    public record CursorPayload(
            int version,
            Instant issuedAt,
            Instant expiresAt,
            Instant snapshotAt,
            Instant lastOccurredAt,
            UUID lastEventId,
            String filterHash,
            String scopeHash,
            String keyId
    ) {
    }
}
