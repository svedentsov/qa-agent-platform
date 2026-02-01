package com.example.ragollama.shared.task;

import com.example.ragollama.shared.task.model.AsyncTask;
import org.springframework.data.domain.Sort;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface AsyncTaskRepository extends ReactiveCrudRepository<AsyncTask, UUID> {

    Mono<AsyncTask> findBySessionIdAndStatus(UUID sessionId, TaskStatus status);

    @Query("SELECT * FROM async_tasks WHERE status = 'RUNNING'")
    Flux<AsyncTask> findStuckTasks();

    Flux<AsyncTask> findAll(Sort sort);
}
