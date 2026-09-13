package com.svedentsov.qa.pushquality.evaluatorquality.application;

import org.springframework.stereotype.Service;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenReviewPacketPort.*;

/** Real native annotation stage: durable packet, one dispatch, and apply-only replay. */
@Service
public final class PushGoldenReviewPacketExecutor {
    private final PushGoldenReviewPacketPort packets;
    private final PushGoldenInferenceService inference;

    public PushGoldenReviewPacketExecutor(PushGoldenReviewPacketPort packets, PushGoldenInferenceService inference) {
        this.packets = packets;
        this.inference = inference;
    }

    public Mono<Packet> execute(Lease lease, PreparedReview review) {
        return packets.prepare(lease, review).flatMap(packet -> resume(lease, packet.id())).cache();
    }

    public Mono<Packet> resume(Lease lease, UUID packetId) {
        return packets.find(lease.projectId(), packetId)
            .switchIfEmpty(Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.NOT_FOUND, "GOLDEN_REVIEW_PACKET_NOT_FOUND")))
            .flatMap(packet -> {
            if (!packet.programId().equals(lease.programId()))
                return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, "GOLDEN_REVIEW_PACKET_SCOPE_INVALID"));
            if (packet.applied()) return Mono.just(packet);
            return inference.dispatch(lease, packet.operationId()).flatMap(operation ->
                operation.state() == State.SUCCEEDED ? packets.apply(lease, packetId) : Mono.just(packet));
        }).cache();
    }
}
