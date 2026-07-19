package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.domain.AuditEventCatalog;
import com.svedentsov.qa.audit.domain.AuditEventDefinition;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditEventEnvelope;
import com.svedentsov.qa.audit.domain.AuditRedactionStatus;
import com.svedentsov.qa.audit.domain.AuditValidationException;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.shared.privacy.SensitiveValueRedactor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

@Component
public class AuditEventFactory {

    public static final int MAX_CANONICAL_BYTES = 64 * 1024;
    private static final Pattern ENVIRONMENT = Pattern.compile("[a-z][a-z0-9_-]{0,39}");

    private final AuditEventValidator validator;
    private final AuditPayloadSanitizer sanitizer;
    private final AuditCanonicalJson canonicalJson;
    private final Clock clock;
    private final Supplier<UUID> eventIds;
    private final String environment;

    @Autowired
    public AuditEventFactory(
            ObjectMapper objectMapper,
            @Value("${app.audit.environment:local}") String environment
    ) {
        this(objectMapper, environment, Clock.systemUTC(), UUID::randomUUID);
    }

    AuditEventFactory(
            ObjectMapper objectMapper,
            String environment,
            Clock clock,
            Supplier<UUID> eventIds
    ) {
        this.validator = new AuditEventValidator();
        this.sanitizer = new AuditPayloadSanitizer();
        this.canonicalJson = new AuditCanonicalJson(objectMapper);
        this.clock = clock;
        this.eventIds = eventIds;
        this.environment = normalizeEnvironment(environment);
    }

    public AuditEventEnvelope materialize(AuditEventDraft draft, TrustedAuditContext trustedContext) {
        Instant recordedAt = clock.instant();
        return materialize(draft, trustedContext, eventIds.get(), recordedAt, recordedAt);
    }

    /**
     * Materializes a historical projection deterministically so rerunning the
     * same bounded backfill produces byte-identical canonical content.
     */
    public AuditEventEnvelope materializeBackfill(
            AuditEventDraft draft,
            TrustedAuditContext trustedContext
    ) {
        if (draft == null || draft.source() == null || draft.source().provenance() == null
                || draft.source().provenance() == com.svedentsov.qa.audit.domain.AuditProvenance.NATIVE) {
            throw new AuditValidationException(
                    "AUDIT_BACKFILL_PROVENANCE_REQUIRED",
                    "Deterministic backfill materialization requires non-native provenance"
            );
        }
        Instant projectionTime = draft.occurredAt();
        return materialize(
                draft,
                trustedContext,
                deterministicSourceId(draft, "audit-backfill-v1"),
                projectionTime,
                projectionTime
        );
    }

    /**
     * Materializes a deterministic projection from an immutable native source.
     * A projector can therefore crash after the canonical insert and safely
     * retry the same source record without manufacturing a second event.
     */
    public AuditEventEnvelope materializeProjection(
            AuditEventDraft draft,
            TrustedAuditContext trustedContext
    ) {
        if (draft == null || draft.source() == null || draft.source().provenance() == null) {
            throw new AuditValidationException(
                    "AUDIT_PROJECTION_SOURCE_REQUIRED",
                    "Deterministic projection materialization requires a durable source identity"
            );
        }
        Instant projectionTime = draft.occurredAt();
        return materialize(
                draft,
                trustedContext,
                deterministicSourceId(draft, "audit-projection-v1"),
                projectionTime,
                projectionTime
        );
    }

    private AuditEventEnvelope materialize(
            AuditEventDraft draft,
            TrustedAuditContext trustedContext,
            UUID eventId,
            Instant observedAt,
            Instant recordedAt
    ) {
        AuditEventDefinition definition = AuditEventCatalog.require(draft == null ? null : draft.eventType());
        validator.validate(draft, trustedContext, definition);
        AuditPayloadSanitizer.SanitizedPayload payload = sanitizer.sanitize(
                draft.changes(), draft.metadata(), definition
        );
        String safeUserAgent = trustedContext.userAgent() == null
                ? null
                : SensitiveValueRedactor.redactText(trustedContext.userAgent());
        boolean scalarRedacted = !Objects.equals(trustedContext.userAgent(), safeUserAgent);
        AuditEventEnvelope withoutHash = new AuditEventEnvelope(
                eventId,
                definition.eventType(),
                definition.schemaVersion(),
                definition.category(),
                draft.occurredAt(),
                observedAt,
                recordedAt,
                environment,
                definition.action(),
                draft.outcome(),
                definition.severity(),
                definition.summaryCode(),
                draft.reasonCode(),
                draft.diagnosticRef(),
                trustedContext.actor(),
                trustedContext.initiator(),
                trustedContext.parentActor(),
                trustedContext.impersonatorUserId(),
                trustedContext.authType(),
                trustedContext.tokenFingerprint(),
                trustedContext.remoteAddress(),
                safeUserAgent,
                draft.target(),
                trustedContext.scope(),
                trustedContext.correlation(),
                draft.source(),
                payload.changes(),
                payload.metadata(),
                definition.dataClassification(),
                payload.redacted() || scalarRedacted
                        ? AuditRedactionStatus.REDACTED
                        : AuditRedactionStatus.NOT_REQUIRED,
                definition.retentionClass(),
                null
        );
        String integrityHash = canonicalJson.integrityHash(withoutHash);
        AuditEventEnvelope envelope = withHash(withoutHash, integrityHash);
        int size = canonicalJson.bytes(envelope).length;
        if (size > MAX_CANONICAL_BYTES) {
            throw new AuditValidationException(
                    "AUDIT_EVENT_TOO_LARGE",
                    "Canonical Audit event exceeds " + MAX_CANONICAL_BYTES + " bytes"
            );
        }
        return envelope;
    }

    private UUID deterministicSourceId(AuditEventDraft draft, String namespace) {
        String identity = String.join("\u0000",
                namespace,
                environment,
                draft.eventType(),
                Short.toString(draft.schemaVersion()),
                draft.source().system(),
                draft.source().recordType(),
                draft.source().recordId(),
                Long.toString(draft.source().sequence())
        );
        return UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8));
    }

    public boolean hasValidIntegrityHash(AuditEventEnvelope envelope) {
        if (envelope == null || envelope.integrityHash() == null) {
            return false;
        }
        byte[] expected = canonicalJson.integrityHash(envelope).getBytes(StandardCharsets.US_ASCII);
        byte[] actual = envelope.integrityHash().getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, actual);
    }

    public String serialize(AuditEventEnvelope envelope) {
        return canonicalJson.string(envelope);
    }

    public String integrityPayload(AuditEventEnvelope envelope) {
        return canonicalJson.integrityPayload(envelope);
    }

    private AuditEventEnvelope withHash(AuditEventEnvelope source, String integrityHash) {
        return new AuditEventEnvelope(
                source.eventId(), source.eventType(), source.schemaVersion(), source.category(),
                source.occurredAt(), source.observedAt(), source.recordedAt(), source.environment(),
                source.action(), source.outcome(), source.severity(), source.summaryCode(),
                source.reasonCode(), source.diagnosticRef(), source.actor(), source.initiator(),
                source.parentActor(), source.impersonatorUserId(), source.authType(),
                source.tokenFingerprint(), source.remoteAddress(), source.userAgent(), source.target(),
                source.scope(), source.correlation(), source.source(), source.changes(), source.metadata(),
                source.dataClassification(), source.redactionStatus(), source.retentionClass(), integrityHash
        );
    }

    private String normalizeEnvironment(String value) {
        String normalized = value == null ? "local" : value.trim().toLowerCase(Locale.ROOT);
        if (!ENVIRONMENT.matcher(normalized).matches()) {
            throw new IllegalArgumentException("Invalid app.audit.environment");
        }
        return normalized;
    }
}
