package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Durable, vendor-neutral authority for machine-operated Golden workflows.
 */
public interface PushGoldenAiAuthorityPort {

    record Principal(
        UUID principalUserId,
        UUID principalGrantId,
        String workflowRole,
        String provider,
        String model,
        String agentProfileHash,
        String instructionHash
    ) {
    }

    record ConfigureAuthority(
        UUID eventId,
        UUID projectId,
        UUID goldenDatasetId,
        long expectedDatasetRevision,
        JsonNode authorityManifest,
        String authorityManifestHash,
        List<Principal> principals,
        Map<UUID, String> instructions,
        String grantReason,
        String actorId,
        UUID actorUserId,
        String requestFingerprint,
        String idempotencyKeyHash,
        UUID correlationId,
        Instant occurredAt
    ) {
        public ConfigureAuthority {
            principals = List.copyOf(principals);
            instructions = Map.copyOf(instructions);
        }
    }

    record ConfiguredAuthority(
        UUID projectId,
        UUID goldenDatasetId,
        String evaluatorCode,
        String authorityModel,
        String authorityManifestHash,
        List<Principal> principals,
        long aggregateRevision,
        Instant configuredAt,
        boolean idempotentReplay
    ) {
        public ConfiguredAuthority {
            principals = List.copyOf(principals);
        }

        public ConfiguredAuthority replayed() {
            return new ConfiguredAuthority(
                projectId, goldenDatasetId, evaluatorCode, authorityModel,
                authorityManifestHash, principals, aggregateRevision,
                configuredAt, true
            );
        }
    }

    Mono<ConfiguredAuthority> configure(ConfigureAuthority command);

    /** Exact database text; absence is not permission to infer or load an instruction from a file. */
    Mono<String> instruction(UUID projectId, UUID principalGrantId);
}
