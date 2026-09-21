package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProjectOperationalObservation;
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

    Mono<Integer> purgeExpired(int limit);

}
