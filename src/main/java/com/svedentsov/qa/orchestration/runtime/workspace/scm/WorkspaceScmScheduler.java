package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;

/**
 * Выделенный ограниченный планировщик для файловых и SCM-операций.
 */
@Component
public class WorkspaceScmScheduler implements AutoCloseable {

    private static final String THREAD_PREFIX = "workspace-scm";

    private final Scheduler scheduler;

    public WorkspaceScmScheduler(AgentTaskWorkspaceScmProperties properties) {
        AgentTaskWorkspaceScmProperties safe = properties == null
            ? new AgentTaskWorkspaceScmProperties()
            : properties;
        int threads = bounded(safe.getSchedulerThreads(), 1, 32, 4);
        int queueCapacity = bounded(safe.getSchedulerQueueCapacity(), 16, 100_000, 256);
        this.scheduler = Schedulers.newBoundedElastic(threads, queueCapacity, THREAD_PREFIX);
    }

    public <T> Mono<T> submit(Callable<T> operation) {
        if (operation == null) {
            return Mono.error(new IllegalArgumentException("SCM operation is required"));
        }
        return Mono.fromCallable(operation).subscribeOn(scheduler);
    }

    /**
     * Совместимая блокирующая обёртка. Новые вызывающие стороны должны использовать {@link #submit(Callable)}.
     */
    public <T> T await(Callable<T> operation) {
        try {
            return submit(operation).toFuture().get();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("SCM operation was interrupted", error);
        } catch (ExecutionException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("SCM operation failed", cause);
        }
    }

    @Override
    @PreDestroy
    public void close() {
        scheduler.dispose();
    }

    private int bounded(int value, int minimum, int maximum, int fallback) {
        return value < minimum || value > maximum ? fallback : value;
    }
}
