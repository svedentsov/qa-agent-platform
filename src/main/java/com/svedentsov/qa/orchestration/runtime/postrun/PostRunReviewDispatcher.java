package com.svedentsov.qa.orchestration.runtime.postrun;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Описывает вложенный компонент Post Run Review Dispatcher, используемый в контуре post-run анализа agent runtime.
 */
@Service
@RequiredArgsConstructor
public class PostRunReviewDispatcher {

    private final PostRunReviewService reviewService;
    private final PostRunReviewBackpressureGuard backpressureGuard;

    public Mono<PostRunReviewRecord> dispatch(PostRunReviewRequest request) {
        return backpressureGuard.check()
                .then(Mono.defer(() -> reviewService.queue(request)));
    }
}
