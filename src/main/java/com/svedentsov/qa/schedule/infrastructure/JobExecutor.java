package com.svedentsov.qa.schedule.infrastructure;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.JobHandler;
import org.reactivestreams.Subscription;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class JobExecutor {

    private static final Logger log = LoggerFactory.getLogger(JobExecutor.class);
    private final Map<Long, Subscription> runningJobs = new ConcurrentHashMap<>();

    public Mono<JobExecutionResult> executeJob(ScheduledJob job) {
        long startTime = System.currentTimeMillis();

        return Mono.fromCallable(() -> {
                    log.debug("Starting job execution: {}", job.getName());
                    Class<?> handlerClass = Class.forName(job.getHandlerClass());
                    Object handler = handlerClass.getDeclaredConstructor().newInstance();

                    if (handler instanceof JobHandler jobHandler) {
                        jobHandler.execute(job);
                    } else if (handler instanceof Runnable runnable) {
                        runnable.run();
                    } else {
                        throw new IllegalStateException("Handler class must implement Runnable or JobHandler");
                    }

                    long duration = System.currentTimeMillis() - startTime;
                    return new JobExecutionResult(true, "Job completed successfully", null, duration);
                })
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(Duration.ofMillis(job.getTimeoutMs() != null ? job.getTimeoutMs() : 300000))
                .retryWhen(Retry.backoff(job.getMaxRetries() != null ? job.getMaxRetries() : 3, Duration.ofSeconds(1))
                        .doBeforeRetry(rs -> log.warn("Retrying job {} (attempt {} of {})",
                                job.getName(), rs.totalRetries() + 1, job.getMaxRetries())))
                .doOnNext(result -> log.info("Job {} completed successfully in {}ms",
                        job.getName(), result.durationMs()))
                .doOnError(error -> log.error("Job {} failed after retries", job.getName(), error))
                .doOnSubscribe(subscription -> runningJobs.put(job.getId(), subscription))
                .doFinally(signalType -> runningJobs.remove(job.getId()))
                .onErrorResume(error -> {
                    long duration = System.currentTimeMillis() - startTime;
                    return Mono.just(new JobExecutionResult(false, error.getMessage(), error, duration));
                });
    }

    public void cancelJob(Long jobId) {
        Subscription subscription = runningJobs.remove(jobId);
        if (subscription != null) {
            subscription.cancel();
            log.info("Job {} cancelled successfully", jobId);
        }
    }
}
