package com.svedentsov.qa.schedule.infrastructure;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.JobHandler;
import com.svedentsov.qa.schedule.model.JobHandlerRegistry;
import com.svedentsov.qa.schedule.model.ScheduleDefaults;
import org.reactivestreams.Subscription;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class JobExecutor {

    private static final Logger log = LoggerFactory.getLogger(JobExecutor.class);
    private final Map<Long, Subscription> runningJobs = new ConcurrentHashMap<>();
    private final JobHandlerRegistry jobHandlerRegistry;

    public JobExecutor(JobHandlerRegistry jobHandlerRegistry) {
        this.jobHandlerRegistry = jobHandlerRegistry;
    }

    public Mono<JobExecutionResult> executeJob(ScheduledJob job) {
        long startTime = System.currentTimeMillis();
        long timeoutMs = job.getTimeoutMs() != null ? job.getTimeoutMs() : ScheduleDefaults.DEFAULT_TIMEOUT_MS;
        long maxRetries = job.getMaxRetries() != null ? job.getMaxRetries() : ScheduleDefaults.DEFAULT_MAX_RETRIES;
        AtomicLong attempts = new AtomicLong();

        return Mono.fromCallable(() -> {
                    attempts.incrementAndGet();
                    log.debug("Starting job execution: {}", job.getName());
                    Object handler = resolveHandler(job);

                    if (handler instanceof JobHandler jobHandler) {
                        jobHandler.execute(job);
                    } else if (handler instanceof Runnable runnable) {
                        runnable.run();
                    } else {
                        throw new IllegalStateException("Handler class must implement Runnable or JobHandler");
                    }

                    long duration = System.currentTimeMillis() - startTime;
                    return new JobExecutionResult(true, "Job completed successfully", null, duration,
                            attempts.get(), false, null);
                })
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(Duration.ofMillis(timeoutMs))
                .retryWhen(Retry.backoff(maxRetries, Duration.ofSeconds(1))
                        .doBeforeRetry(rs -> log.warn("Retrying job {} (attempt {} of {})",
                                job.getName(), rs.totalRetries() + 1, maxRetries)))
                .doOnNext(result -> log.info("Job {} completed successfully in {}ms",
                        job.getName(), result.durationMs()))
                .doOnError(error -> log.error("Job {} failed after retries", job.getName(), error))
                .doOnSubscribe(subscription -> {
                    if (job.getId() != null) {
                        runningJobs.put(job.getId(), subscription);
                    }
                })
                .doFinally(signalType -> {
                    if (job.getId() != null) {
                        runningJobs.remove(job.getId());
                    }
                })
                .onErrorResume(error -> {
                    long duration = System.currentTimeMillis() - startTime;
                    return Mono.just(new JobExecutionResult(false, error.getMessage(), error, duration,
                            Math.max(1L, attempts.get()), isTimeout(error), failureType(error)));
                });
    }

    private Object resolveHandler(ScheduledJob job) throws Exception {
        return jobHandlerRegistry.findHandler(job.getHandlerClass())
                .map(handler -> (Object) handler)
                .orElseGet(() -> instantiateHandler(job.getHandlerClass()));
    }

    private Object instantiateHandler(String handlerClassName) {
        try {
            Class<?> handlerClass = Class.forName(handlerClassName);
            return handlerClass.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot instantiate handler class: " + handlerClassName, e);
        }
    }

    public void cancelJob(Long jobId) {
        Subscription subscription = runningJobs.remove(jobId);
        if (subscription != null) {
            subscription.cancel();
            log.info("Job {} cancelled successfully", jobId);
        }
    }

    private boolean isTimeout(Throwable error) {
        return hasCause(error, TimeoutException.class);
    }

    private String failureType(Throwable error) {
        if (hasCause(error, TimeoutException.class)) {
            return "TIMEOUT";
        }
        if (hasCause(error, CancellationException.class)) {
            return "CANCELLED";
        }
        return "HANDLER_ERROR";
    }

    private boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        Throwable current = error;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
