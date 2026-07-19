package com.svedentsov.qa.integrations.service;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

public interface IntegrationCanonicalAuditProducer {

    Mono<Void> configurationUpdated(
            UUID mutationId, Instant occurredAt, UUID integrationId,
            String integrationType, boolean before, boolean after
    );

    Mono<Void> deliveryCompleted(
            UUID attemptId, Instant occurredAt, UUID integrationId, String integrationType
    );

    Mono<Void> deliveryFailed(
            UUID attemptId, Instant occurredAt, UUID integrationId,
            String integrationType, String failureCode
    );

    static IntegrationCanonicalAuditProducer noop() {
        return new IntegrationCanonicalAuditProducer() {
            @Override
            public Mono<Void> configurationUpdated(
                    UUID mutationId, Instant occurredAt, UUID integrationId,
                    String integrationType, boolean before, boolean after
            ) {
                return Mono.empty();
            }

            @Override
            public Mono<Void> deliveryCompleted(
                    UUID attemptId, Instant occurredAt, UUID integrationId, String integrationType
            ) {
                return Mono.empty();
            }

            @Override
            public Mono<Void> deliveryFailed(
                    UUID attemptId, Instant occurredAt, UUID integrationId,
                    String integrationType, String failureCode
            ) {
                return Mono.empty();
            }
        };
    }
}
