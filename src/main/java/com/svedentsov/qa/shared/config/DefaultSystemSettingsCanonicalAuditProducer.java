package com.svedentsov.qa.shared.config;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class DefaultSystemSettingsCanonicalAuditProducer implements SystemSettingsCanonicalAuditProducer {

    private final AuditOutboxWriter outboxWriter;
    private final AuditTrustedContextResolver contextResolver;

    public DefaultSystemSettingsCanonicalAuditProducer(
            AuditOutboxWriter outboxWriter,
            AuditTrustedContextResolver contextResolver
    ) {
        this.outboxWriter = outboxWriter;
        this.contextResolver = contextResolver;
    }

    @Override
    public Mono<Void> settingUpdated(
            UUID mutationId,
            Instant occurredAt,
            String settingKey,
            boolean existedBefore
    ) {
        return emit(
                requireMutationId(mutationId),
                requireOccurredAt(occurredAt),
                safeSettingKey(settingKey),
                existedBefore ? "CONFIGURED" : "UNSET",
                "CONFIGURED"
        );
    }

    @Override
    public Mono<Void> settingsReset(UUID mutationId, Instant occurredAt) {
        return emit(
                requireMutationId(mutationId),
                requireOccurredAt(occurredAt),
                "all",
                "CONFIGURED",
                "RESET"
        );
    }

    private Mono<Void> emit(
            UUID mutationId,
            Instant occurredAt,
            String safeKey,
            String before,
            String after
    ) {
        return Mono.defer(() -> {
            String sourceId = mutationId.toString();
            Map<String, Object> diff = new LinkedHashMap<>();
            diff.put("field", "policyState");
            diff.put("before", before);
            diff.put("after", after);
            AuditEventDraft draft = new AuditEventDraft(
                    "system.settings.updated",
                    (short) 1,
                    occurredAt,
                    AuditOutcome.SUCCESS,
                    null,
                    null,
                    new AuditTarget("SYSTEM_SETTING", safeKey, null),
                    new AuditSource(
                            "settings", "system_settings_mutation", sourceId, 0,
                            AuditProvenance.NATIVE
                    ),
                    List.of(Map.copyOf(diff)),
                    Map.of("configurationKeys", List.of(safeKey))
            );
            return contextResolver.currentIdentity(
                            AuditResourceScope.instance(),
                            new AuditCorrelation(
                                    null, sourceId, null, null, null, null,
                                    null, null, null, null, null, null, null, null, null
                            ),
                            null,
                            null
                    )
                    .flatMap(context -> outboxWriter.enqueue(draft, context));
        });
    }

    private String safeSettingKey(String value) {
        String normalized = value == null ? "unknown" : value.trim();
        if (normalized.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            return normalized;
        }
        return "sha256:" + sha256(normalized).substring(0, 32);
    }

    private UUID requireMutationId(UUID value) {
        if (value == null) {
            throw new IllegalArgumentException("A stable system-settings mutation id is required");
        }
        return value;
    }

    private Instant requireOccurredAt(Instant value) {
        if (value == null) {
            throw new IllegalArgumentException("System-settings mutation occurrence time is required");
        }
        return value;
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte item : digest) {
                result.append(String.format("%02x", item));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
