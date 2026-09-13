package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Internal stage boundary. The stage planner supplies an exact, blind request from frozen DB inputs. */
public interface PushGoldenReviewPacketPort {
    record Member(int ordinal, UUID assignmentId, UUID unitId, String caseId, String inputHash) { }

    record PreparedReview(UUID waveId, UUID initiatedByUserId, PushGoldenInferencePort.Request request,
                          List<Member> members) {
        public PreparedReview { members = List.copyOf(members); }
    }

    record Packet(UUID id, UUID projectId, UUID programId, UUID goldenDatasetId, UUID waveId,
                  String role, UUID principalGrantId, UUID initiatedByUserId, String contextHash,
                  UUID operationId, int attempt, List<Member> members, boolean applied, Instant createdAt) {
        public Packet { members = List.copyOf(members); }
    }

    /** Request, immutable membership and operation link commit together before dispatch. */
    Mono<Packet> prepare(PushGoldenInferencePort.Lease lease, PreparedReview review);
    Mono<Packet> find(UUID projectId, UUID packetId);

    /** Reads the saved, validated response; votes and application receipts commit atomically. */
    Mono<Packet> apply(PushGoldenInferencePort.Lease lease, UUID packetId);
}
