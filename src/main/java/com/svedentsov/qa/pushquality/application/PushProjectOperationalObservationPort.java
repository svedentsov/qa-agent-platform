package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain
        .PushProjectOperationalObservation;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Privacy-safe project operational observation sink.
 */
public interface PushProjectOperationalObservationPort {

    Mono<Void> record(
            UUID projectId,
            PushProjectOperationalObservation observation
    );

    default Mono<Integer> purgeExpired(int limit) {
        return Mono.just(0);
    }

    static PushProjectOperationalObservationPort noop() {
        return (projectId, observation) -> Mono.empty();
    }
}
