package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.RollbackCommand;

/** Повторяет сохранённые команды, которые не получили квитанцию завершения. */
@Component
final class CanaryRollbackRecoveryWorker {

    private final CanaryRepository repository;
    private final CanaryService canaryService;

    CanaryRollbackRecoveryWorker(CanaryRepository repository, CanaryService canaryService) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.canaryService = Objects.requireNonNull(canaryService, "canaryService");
    }

    Mono<RecoveryReport> recoverOnce(
            String ownerId,
            int batchSize,
            Duration leaseDuration
    ) {
        return repository.claimPendingRollbacks(ownerId, batchSize, leaseDuration)
                .concatMap(command -> recover(command)
                        .onErrorReturn(new RecoveryItem(command, false)))
                .collectList()
                .map(this::report);
    }

    private Mono<RecoveryItem> recover(RollbackCommand command) {
        return canaryService.recoverRollback(command)
                .map(ignored -> new RecoveryItem(command, true));
    }

    private RecoveryReport report(List<RecoveryItem> items) {
        int completed = (int) items.stream().filter(RecoveryItem::completed).count();
        return new RecoveryReport(items.size(), completed, items.size() - completed);
    }

    record RecoveryReport(int claimed, int completed, int failed) {
    }

    private record RecoveryItem(RollbackCommand command, boolean completed) {
    }
}
