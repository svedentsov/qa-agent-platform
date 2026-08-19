package com.svedentsov.qa.iam.application;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Typed IAM-to-canonical-Audit boundary used inside the IAM transaction. */
public interface IamCanonicalAuditProducer {

    Mono<Void> userCreated(UUID legacyAuditId, UUID userId, Instant occurredAt);

    Mono<Void> userProfileUpdated(
            UUID legacyAuditId,
            UUID userId,
            Instant occurredAt,
            Set<String> changedFields,
            String beforeStatus,
            String afterStatus
    );

    Mono<Void> userAccessReplaced(
            UUID legacyAuditId,
            UUID userId,
            Instant occurredAt,
            Set<String> beforeRoles,
            Set<String> afterRoles,
            Set<String> beforePermissions,
            Set<String> afterPermissions
    );

    Mono<Void> temporaryPasswordReset(UUID legacyAuditId, UUID userId, Instant occurredAt);

    Mono<Void> userPasswordChanged(UUID legacyAuditId, UUID userId, Instant occurredAt);

    Mono<Void> userSessionsRevoked(UUID legacyAuditId, UUID userId, Instant occurredAt);

    Mono<Void> rolePermissionsReplaced(
            UUID legacyAuditId,
            UUID roleId,
            Instant occurredAt,
            Set<String> beforePermissions,
            Set<String> afterPermissions
    );

    Mono<Void> projectMembershipGranted(
            UUID legacyAuditId,
            UUID membershipId,
            UUID projectId,
            UUID userId,
            Instant occurredAt
    );

    Mono<Void> projectMembershipRevoked(
            UUID legacyAuditId,
            UUID membershipId,
            UUID projectId,
            UUID userId,
            Instant occurredAt
    );

    Mono<Void> bootstrapCompleted(UUID legacyAuditId, UUID userId, Instant occurredAt);

    Mono<Void> recoveryCompleted(
            UUID legacyAuditId,
            UUID userId,
            Instant occurredAt,
            String stableOperatorId
    );

    static IamCanonicalAuditProducer failClosedUnconfigured() {
        return new IamCanonicalAuditProducer() {
            private <T> Mono<T> failure() {
                return Mono.error(new IllegalStateException(
                        "Canonical IAM Audit producer is required for critical IAM mutation"
                ));
            }

            @Override
            public Mono<Void> userCreated(UUID legacyAuditId, UUID userId, Instant occurredAt) {
                return failure();
            }

            @Override
            public Mono<Void> userProfileUpdated(
                    UUID legacyAuditId, UUID userId, Instant occurredAt, Set<String> changedFields,
                    String beforeStatus, String afterStatus
            ) {
                return failure();
            }

            @Override
            public Mono<Void> userAccessReplaced(
                    UUID legacyAuditId, UUID userId, Instant occurredAt,
                    Set<String> beforeRoles, Set<String> afterRoles,
                    Set<String> beforePermissions, Set<String> afterPermissions
            ) {
                return failure();
            }

            @Override
            public Mono<Void> temporaryPasswordReset(UUID legacyAuditId, UUID userId, Instant occurredAt) {
                return failure();
            }

            @Override
            public Mono<Void> userPasswordChanged(UUID legacyAuditId, UUID userId, Instant occurredAt) {
                return failure();
            }

            @Override
            public Mono<Void> userSessionsRevoked(UUID legacyAuditId, UUID userId, Instant occurredAt) {
                return failure();
            }

            @Override
            public Mono<Void> rolePermissionsReplaced(
                    UUID legacyAuditId, UUID roleId, Instant occurredAt,
                    Set<String> beforePermissions, Set<String> afterPermissions
            ) {
                return failure();
            }

            @Override
            public Mono<Void> projectMembershipGranted(
                    UUID legacyAuditId, UUID membershipId, UUID projectId,
                    UUID userId, Instant occurredAt
            ) {
                return failure();
            }

            @Override
            public Mono<Void> projectMembershipRevoked(
                    UUID legacyAuditId, UUID membershipId, UUID projectId,
                    UUID userId, Instant occurredAt
            ) {
                return failure();
            }

            @Override
            public Mono<Void> bootstrapCompleted(UUID legacyAuditId, UUID userId, Instant occurredAt) {
                return failure();
            }

            @Override
            public Mono<Void> recoveryCompleted(
                    UUID legacyAuditId, UUID userId, Instant occurredAt, String stableOperatorId
            ) {
                return failure();
            }
        };
    }
}
