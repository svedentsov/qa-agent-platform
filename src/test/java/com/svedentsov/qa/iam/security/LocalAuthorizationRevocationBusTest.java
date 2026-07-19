package com.svedentsov.qa.iam.security;

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.UUID;

class LocalAuthorizationRevocationBusTest {

    @Test
    void userSignalDoesNotAffectAnotherUser() {
        LocalAuthorizationRevocationBus bus = new LocalAuthorizationRevocationBus();
        UUID expected = UUID.randomUUID();

        StepVerifier.create(bus.nextFor(expected))
                .then(() -> bus.revokeUser(UUID.randomUUID()))
                .expectNoEvent(Duration.ofMillis(20))
                .then(() -> bus.revokeUser(expected))
                .expectNext(expected)
                .verifyComplete();
    }

    @Test
    void globalSignalReachesEveryCurrentSubscriber() {
        LocalAuthorizationRevocationBus bus = new LocalAuthorizationRevocationBus();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        StepVerifier.create(reactor.core.publisher.Mono.zip(bus.nextFor(first), bus.nextFor(second)))
                .then(bus::revokeAll)
                .expectNextMatches(result -> result.getT1().equals(first) && result.getT2().equals(second))
                .verifyComplete();
    }
}
