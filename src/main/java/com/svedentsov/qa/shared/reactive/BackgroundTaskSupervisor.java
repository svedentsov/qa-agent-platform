package com.svedentsov.qa.shared.reactive;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;

/**
 * Neutral boundary for imperative framework callbacks that must hand reactive work to an
 * explicitly owned background lifecycle.
 */
public interface BackgroundTaskSupervisor {

    UUID launch(String operation, Mono<Void> work);

    /**
     * Requests cancellation of work previously handed to this supervisor.
     *
     * <p>The default keeps existing implementations source-compatible. Production
     * supervisors should override it when callers need to stop detached work on
     * replacement or deletion of its owner.</p>
     */
    default boolean cancel(UUID handleId) {
        return false;
    }

    <T> T await(String operation, Mono<T> work, Duration timeout);
}
