package com.svedentsov.qa.orchestration.runtime.workspace.testdata.local;

import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Страхующая очистка просроченных наборов; она не изображает успешный итог J6. */
@Component
@ConditionalOnBean(J6LocalTestDataControl.class)
public final class J6RetentionCleanupScheduler {
    private final J6LocalTestDataControl control;
    private final BackgroundTaskSupervisor backgroundSupervisor;
    private final AtomicBoolean running = new AtomicBoolean();

    public J6RetentionCleanupScheduler(
            J6LocalTestDataControl control,
            BackgroundTaskSupervisor backgroundSupervisor
    ) {
        this.control = Objects.requireNonNull(control, "control");
        this.backgroundSupervisor = Objects.requireNonNull(backgroundSupervisor, "backgroundSupervisor");
    }

    @Scheduled(fixedDelayString = "${qa.orchestration.j6.retention-cleanup-delay-ms:30000}")
    public void cleanupExpired() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        backgroundSupervisor.launch(
                "j6-retention-cleanup",
                control.cleanupExpired(50)
                        .then()
                        .doFinally(ignored -> running.set(false)));
    }
}
