package com.svedentsov.qa.pushquality.evaluatorquality.application;

import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;

/** Platform-owned dispatch and replay. No shell, files or caller-supplied HTTP destination. */
@Service
public final class PushGoldenInferenceService {
    private final PushGoldenInferencePort journal;
    private final PushGoldenInferenceTransport transport;
    private final PushGoldenInferenceProtocol protocol;

    public PushGoldenInferenceService(PushGoldenInferencePort journal, PushGoldenInferenceTransport transport,
                                      PushGoldenInferenceProtocol protocol) {
        this.journal = journal;
        this.transport = transport;
        this.protocol = protocol;
    }

    public Mono<Operation> execute(Lease lease, Request request) {
        return Mono.defer(() -> {
            transport.requireSettings(request.settings());
            return journal.prepare(lease, request).then(dispatch(lease, request.operationId()));
        }).cache();
    }

    public Mono<Operation> dispatch(Lease lease, UUID operationId) {
        // Once subscribed, a disconnected API client cannot cancel result persistence.
        // A process crash is handled by the durable claim: it never permits redispatch.
        return Mono.defer(() -> journal.request(lease.projectId(), operationId)
            .doOnNext(request -> transport.requireSettings(request.settings()))
            .flatMap(request -> journal.claim(lease, operationId).flatMap(claim -> {
                if (!claim.acquired()) return journal.recover(lease, operationId);
                UUID token = claim.operation().dispatchToken();
                long started = System.nanoTime();
                return Mono.defer(() -> transport.exchange(request))
                    .map(exchange -> protocol.validateResponse(request, token, exchange.httpStatus(),
                        exchange.body(), exchange.durationMillis()))
                    .onErrorResume(error -> Mono.just(new Response(operationId, token, State.UNKNOWN,
                        "GOLDEN_INFERENCE_TRANSPORT_UNKNOWN", null, null, null,
                        Math.max(0, (System.nanoTime() - started) / 1_000_000))))
                    // A database failure must not be mistaken for permission to send again.
                    .flatMap(response -> journal.complete(lease.projectId(), response));
            }))).cache();
    }
}
