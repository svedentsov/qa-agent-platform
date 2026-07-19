package com.svedentsov.qa.shared.config;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

public interface SystemSettingsCanonicalAuditProducer {

    Mono<Void> settingUpdated(
            UUID mutationId,
            Instant occurredAt,
            String settingKey,
            boolean existedBefore
    );

    Mono<Void> settingsReset(UUID mutationId, Instant occurredAt);

    static SystemSettingsCanonicalAuditProducer noop() {
        return new SystemSettingsCanonicalAuditProducer() {
            @Override
            public Mono<Void> settingUpdated(
                    UUID mutationId,
                    Instant occurredAt,
                    String settingKey,
                    boolean existedBefore
            ) {
                return Mono.empty();
            }

            @Override
            public Mono<Void> settingsReset(UUID mutationId, Instant occurredAt) {
                return Mono.empty();
            }
        };
    }
}
