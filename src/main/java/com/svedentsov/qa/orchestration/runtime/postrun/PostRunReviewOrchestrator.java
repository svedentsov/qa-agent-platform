package com.svedentsov.qa.orchestration.runtime.postrun;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Описывает вложенный компонент Post Run Review Orchestrator, используемый в контуре post-run анализа agent runtime.
 */
@Service
@RequiredArgsConstructor
public class PostRunReviewOrchestrator {

    private final PostRunReviewDispatcher dispatcher;
    private final PostRunReviewRunner runner;

    public Mono<PostRunReviewRecord> dispatchAndRun(PostRunReviewRequest request) {
        return dispatcher.dispatch(request)
                .flatMap(this::runIfQueued);
    }

    private Mono<PostRunReviewRecord> runIfQueued(PostRunReviewRecord record) {
        if (record == null || record.getId() == null) {
            return Mono.empty();
        }
        if (PostRunReviewStatus.QUEUED.name().equals(record.getStatus())) {
            return runner.run(record);
        }
        return Mono.just(record);
    }
}
