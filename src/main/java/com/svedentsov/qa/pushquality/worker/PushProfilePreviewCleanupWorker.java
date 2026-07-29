package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application
        .PushProfilePreviewArtifactPort;
import com.svedentsov.qa.pushquality.application.PushProfilePreviewPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Crash-recovery cleanup for private preview artifacts retained past TTL. */
@Component
@ConditionalOnProperty(
        prefix = "app.pushquality.profile-preview-cleanup",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public final class PushProfilePreviewCleanupWorker {

    private static final int BATCH_SIZE = 100;

    private final PushProfilePreviewPort previews;
    private final PushProfilePreviewArtifactPort artifacts;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean();

    public PushProfilePreviewCleanupWorker(
            PushProfilePreviewPort previews,
            PushProfilePreviewArtifactPort artifacts,
            Clock clock
    ) {
        this.previews = Objects.requireNonNull(previews, "previews");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Scheduled(
            fixedDelayString = "${app.pushquality."
                    + "profile-preview-cleanup.poll-delay:PT1M}",
            initialDelayString = "${app.pushquality."
                    + "profile-preview-cleanup.initial-delay:PT1M}"
    )
    Mono<Void> cleanup() {
        return Mono.defer(() -> {
            if (!running.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return previews.findExpired(clock.instant(), BATCH_SIZE)
                    .concatMap(expired -> artifacts.delete(
                                    expired.coordinate(),
                                    expired.artifact()
                            )
                            .then(previews.markExpired(
                                    expired.previewId(),
                                    clock.instant()
                            ))
                            .onErrorResume(ignored -> Mono.empty()))
                    .then()
                    .doFinally(ignored -> running.set(false));
        });
    }
}
