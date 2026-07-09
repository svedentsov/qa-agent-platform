package com.svedentsov.qa.orchestration.runtime.postrun;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Описывает вложенный компонент Post Run Review Diagnostics Service, используемый в контуре post-run анализа agent runtime.
 */
@Service
@RequiredArgsConstructor
public class PostRunReviewDiagnosticsService {

    private final PostRunReviewRepository repository;
    private final PostRunReviewProperties properties;
    private final PostRunReviewMetrics metrics;
    private final Clock clock = Clock.systemUTC();

    public Mono<PostRunReviewDiagnosticsSnapshot> snapshot() {
        Instant now = Instant.now(clock);
        Mono<Long> total = repository.count().defaultIfEmpty(0L);
        Mono<Long> queued = countStatus(PostRunReviewStatus.QUEUED);
        Mono<Long> running = countStatus(PostRunReviewStatus.RUNNING);
        Mono<Long> completed = countStatus(PostRunReviewStatus.COMPLETED);
        Mono<Long> skipped = countStatus(PostRunReviewStatus.SKIPPED);
        Mono<Long> failedRetryable = countStatus(PostRunReviewStatus.FAILED_RETRYABLE);
        Mono<Long> failedFinal = countStatus(PostRunReviewStatus.FAILED_FINAL);
        Mono<Long> overdueRetryable = repository.findByStatusOrderByCreatedAtDesc(PostRunReviewStatus.FAILED_RETRYABLE.name())
                .filter(record -> record.getNextRetryAt() != null && !record.getNextRetryAt().isAfter(now))
                .count();
        Mono<Long> noOp = countOutcome(PostRunReviewOutcome.NO_OP);
        Mono<Long> candidatesCreated = countOutcome(PostRunReviewOutcome.CANDIDATES_CREATED);
        Mono<Long> blockedBySafety = countOutcome(PostRunReviewOutcome.BLOCKED_BY_SAFETY);
        Mono<Long> skippedByPolicy = countOutcome(PostRunReviewOutcome.SKIPPED_BY_POLICY);
        Mono<Long> failed = countOutcome(PostRunReviewOutcome.FAILED);

        return Mono.zip(values -> build(
                        now,
                        (Long) values[0],
                        (Long) values[1],
                        (Long) values[2],
                        (Long) values[3],
                        (Long) values[4],
                        (Long) values[5],
                        (Long) values[6],
                        (Long) values[7],
                        (Long) values[8],
                        (Long) values[9],
                        (Long) values[10],
                        (Long) values[11],
                        (Long) values[12]
                ),
                total,
                queued,
                running,
                completed,
                skipped,
                failedRetryable,
                failedFinal,
                overdueRetryable,
                noOp,
                candidatesCreated,
                blockedBySafety,
                skippedByPolicy,
                failed)
                .doOnNext(metrics::updateGauges);
    }

    private PostRunReviewDiagnosticsSnapshot build(
            Instant now,
            long total,
            long queued,
            long running,
            long completed,
            long skipped,
            long failedRetryable,
            long failedFinal,
            long overdueRetryable,
            long noOp,
            long candidatesCreated,
            long blockedBySafety,
            long skippedByPolicy,
            long failed
    ) {
        PostRunReviewDiagnosticsSnapshot.QueueStats queue = new PostRunReviewDiagnosticsSnapshot.QueueStats(
                total,
                queued,
                running,
                completed,
                skipped,
                failedRetryable,
                failedFinal,
                overdueRetryable,
                properties.getMaxQueuedReviews(),
                properties.getMaxFailedRetryableReviews()
        );
        PostRunReviewDiagnosticsSnapshot.OutcomeStats outcomes = new PostRunReviewDiagnosticsSnapshot.OutcomeStats(
                noOp,
                candidatesCreated,
                blockedBySafety,
                skippedByPolicy,
                failed
        );
        List<PostRunReviewDiagnosticsSnapshot.DiagnosticItem> diagnostics = diagnostics(queue, outcomes);
        return new PostRunReviewDiagnosticsSnapshot(
                now,
                operationalState(queue, diagnostics),
                queue,
                outcomes,
                runtimePolicy(),
                qualityGates(),
                diagnostics,
                traceEvents(),
                auditEvents(),
                metricNames()
        );
    }

    private PostRunReviewDiagnosticsSnapshot.OperationalState operationalState(
            PostRunReviewDiagnosticsSnapshot.QueueStats queue,
            List<PostRunReviewDiagnosticsSnapshot.DiagnosticItem> diagnostics
    ) {
        boolean stop = diagnostics.stream().anyMatch(item -> "stop".equals(item.severity()));
        boolean warning = diagnostics.stream().anyMatch(item -> "warning".equals(item.severity()));
        if (stop) {
            return new PostRunReviewDiagnosticsSnapshot.OperationalState(
                    "STOP",
                    "Остановить rollout",
                    "Очередь или повторяемые ошибки требуют ручного разбора перед включением."
            );
        }
        if (warning) {
            return new PostRunReviewDiagnosticsSnapshot.OperationalState(
                    "WARNING",
                    "Нужен контроль",
                    "Есть накопленные ошибки, но post-run review может продолжать работать в безопасном режиме."
            );
        }
        if (!properties.isEnabled()) {
            return new PostRunReviewDiagnosticsSnapshot.OperationalState(
                    "DISABLED",
                    "Выключено",
                    "Feature flag выключен, основной runtime не затрагивается."
            );
        }
        return new PostRunReviewDiagnosticsSnapshot.OperationalState(
                "OK",
                "Работает штатно",
                "Очередь под контролем, автоматическое применение отключено."
        );
    }

    private List<PostRunReviewDiagnosticsSnapshot.DiagnosticItem> diagnostics(
            PostRunReviewDiagnosticsSnapshot.QueueStats queue,
            PostRunReviewDiagnosticsSnapshot.OutcomeStats outcomes
    ) {
        List<PostRunReviewDiagnosticsSnapshot.DiagnosticItem> items = new ArrayList<>();
        if (queue.queued() >= Math.max(1, queue.maxQueuedReviews())) {
            items.add(item(
                    "queue_backpressure",
                    "Очередь достигла лимита",
                    "stop",
                    "Новые review должны останавливаться circuit breaker, пока очередь не разгрузится."
            ));
        } else if (queue.queued() > Math.max(1, queue.maxQueuedReviews() / 2)) {
            items.add(item(
                    "queue_pressure",
                    "Очередь растет",
                    "warning",
                    "Проверьте скорость reviewer и ретраи, если очередь продолжит расти."
            ));
        }
        if (queue.failedRetryable() >= Math.max(1, queue.maxFailedRetryableReviews())) {
            items.add(item(
                    "failure_circuit_open",
                    "Много повторяемых ошибок",
                    "stop",
                    "Circuit breaker должен остановить новые review до разбора причины."
            ));
        } else if (queue.failedRetryable() > 0 || queue.failedFinal() > 0) {
            items.add(item(
                    "review_failures_present",
                    "Есть ошибки review",
                    "warning",
                    "Откройте failed/retryable записи и проверьте failure type."
            ));
        }
        if (queue.overdueRetryable() > 0) {
            items.add(item(
                    "retry_overdue",
                    "Есть просроченные повторы",
                    "warning",
                    "Повторите записи вручную или проверьте фонового обработчика retry."
            ));
        }
        if (outcomes.blockedBySafety() > 0) {
            items.add(item(
                    "safety_blocked",
                    "Safety gate блокировал кандидаты",
                    "warning",
                    "Это штатный защитный сигнал: проверьте evidence refs и rationale."
            ));
        }
        if (!properties.isEnabled()) {
            items.add(item(
                    "feature_disabled",
                    "Post-run review выключен",
                    "info",
                    "Функция не влияет на основной runtime, пока feature flag выключен."
            ));
        }
        if (items.isEmpty()) {
            items.add(item(
                    "no_findings",
                    "Критичных сигналов нет",
                    "info",
                    "Диагностика не видит backpressure, safety-stop или просроченных retry."
            ));
        }
        return List.copyOf(items);
    }

    private PostRunReviewDiagnosticsSnapshot.RuntimePolicy runtimePolicy() {
        return new PostRunReviewDiagnosticsSnapshot.RuntimePolicy(
                properties.isEnabled(),
                properties.isAsyncEnabled(),
                properties.isShadowMode(),
                properties.isCreateCandidatesInShadow(),
                properties.isAutoPromote(),
                properties.isAiReviewerEnabled(),
                properties.getRetryLimit(),
                properties.getReviewerVersion()
        );
    }

    private PostRunReviewDiagnosticsSnapshot.QualityGates qualityGates() {
        return new PostRunReviewDiagnosticsSnapshot.QualityGates(
                "Кандидаты не применяются напрямую и проходят Learning Gate.",
                "Memory candidate остается draft до отдельной активации.",
                "Skill proposal требует approval, dry-run, canary и rollback-контур.",
                "Policy recommendation требует отдельного admin approval.",
                "Повторный review переиспользует существующий candidate по trajectory/type/targetRef.",
                properties.isShadowMode() ? "Shadow mode включен: результат наблюдается без rollout." : "Shadow mode выключен.",
                properties.isAutoPromote() ? "Внимание: autoPromote включен в настройках." : "Auto-apply выключен по умолчанию."
        );
    }

    private List<String> traceEvents() {
        return List.of(
                "post_run_review_queued",
                "post_run_review_running",
                "post_run_review_completed",
                "post_run_review_failed",
                "post_run_review_retry_queued",
                "post_run_review_replay_requested"
        );
    }

    private List<String> auditEvents() {
        return List.of(
                "QUEUED",
                "RUNNING",
                "EVIDENCE_ATTACHED",
                "COMPLETED",
                "SKIPPED",
                "FAILED",
                "RETRY_QUEUED",
                "REPLAY_DRY_RUN",
                "REPLAY_QUEUED"
        );
    }

    private List<String> metricNames() {
        return List.of(
                "agent_post_run_review_events_total",
                "agent_post_run_review_retry_total",
                "agent_post_run_review_replay_total",
                "agent_post_run_review_duration",
                "agent_post_run_review_queue_size",
                "agent_post_run_review_running_size",
                "agent_post_run_review_failed_retryable_size",
                "agent_post_run_review_total_size"
        );
    }

    private Mono<Long> countStatus(PostRunReviewStatus status) {
        return repository.countByStatus(status.name()).defaultIfEmpty(0L);
    }

    private Mono<Long> countOutcome(PostRunReviewOutcome outcome) {
        return repository.countByOutcome(outcome.name()).defaultIfEmpty(0L);
    }

    private PostRunReviewDiagnosticsSnapshot.DiagnosticItem item(String code, String label, String severity, String help) {
        return new PostRunReviewDiagnosticsSnapshot.DiagnosticItem(code, label, severity, help);
    }
}
