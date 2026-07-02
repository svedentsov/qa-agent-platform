package com.svedentsov.qa.shared.task;

import com.svedentsov.qa.shared.task.model.AsyncTask;
import org.springframework.data.domain.Sort;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface AsyncTaskRepository extends ReactiveCrudRepository<AsyncTask, UUID> {

    @Query("SELECT * FROM async_tasks WHERE session_id = :sessionId AND status = :status ORDER BY created_at ASC LIMIT 1")
    Mono<AsyncTask> findBySessionIdAndStatus(UUID sessionId, TaskStatus status);

    @Query("SELECT * FROM async_tasks WHERE status = 'RUNNING'")
    Flux<AsyncTask> findStuckTasks();

    Flux<AsyncTask> findAll(Sort sort);
}
