package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory.ReadyManifest;
import reactor.core.publisher.Mono;

import java.util.Objects;

/**
 * Persists one exact, immutable ready-manifest. Callers provide a manifest
 * already built from a specific draft revision; this port has no latest or
 * legacy snapshot resolver.
 */
public interface PushDatasetReadyManifestPort {

    Mono<PublishedManifest> publish(ReadyManifest manifest);

    /**
     * Distinguishes the first immutable write from an exact replay so callers
     * can keep publish-side effects idempotent as well.
     */
    record PublishedManifest(ReadyManifest manifest, boolean created) {
        public PublishedManifest {
            Objects.requireNonNull(manifest, "manifest");
        }
    }
}
