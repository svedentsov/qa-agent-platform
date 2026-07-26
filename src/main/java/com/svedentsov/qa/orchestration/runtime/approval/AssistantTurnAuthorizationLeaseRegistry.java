package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import org.reactivestreams.Publisher;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;

/**
 * Keeps an already-authorized human lease available across the Java Flow boundary
 * while one durable assistant turn is executing in this process.
 *
 * <p>The lease is never persisted and is removed on completion, cancellation, or
 * failure. A second, different lease for the same client turn is rejected rather
 * than replacing the original authorization evidence.</p>
 */
@Component
public class AssistantTurnAuthorizationLeaseRegistry {

    private final ConcurrentMap<UUID, BackgroundAuthorizationLease> leases = new ConcurrentHashMap<>();

    public <T> Flux<T> withLease(
            UUID clientTurnId,
            BackgroundAuthorizationLease lease,
            Supplier<? extends Publisher<T>> work
    ) {
        Objects.requireNonNull(clientTurnId, "clientTurnId");
        Objects.requireNonNull(lease, "lease");
        Objects.requireNonNull(work, "work");
        return Flux.defer(() -> {
            BackgroundAuthorizationLease existing = leases.putIfAbsent(clientTurnId, lease);
            if (existing != null && !existing.equals(lease)) {
                return Flux.error(new IllegalStateException(
                        "A different authorization lease is already active for this assistant turn"
                ));
            }
            Publisher<T> publisher = Objects.requireNonNull(work.get(), "work result");
            return Flux.from(publisher).doFinally(ignored -> leases.remove(clientTurnId, lease));
        });
    }

    public Flux<BackgroundAuthorizationLease> find(UUID clientTurnId) {
        return Flux.defer(() -> clientTurnId == null
                ? Flux.empty()
                : Mono.justOrEmpty(leases.get(clientTurnId)).flux());
    }
}
