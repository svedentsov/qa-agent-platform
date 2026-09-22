package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetEvaluatorCodeReadPort;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/**
 * Reuses the authoritative evaluator catalog rather than introducing a
 * dataset-local evaluator alias or direct mutable foreign-key lookup.
 */
@Component
public final class GlobalPushDatasetEvaluatorCodeReadAdapter
        implements PushDatasetEvaluatorCodeReadPort {

    private final PushGlobalEvaluatorPort evaluators;

    public GlobalPushDatasetEvaluatorCodeReadAdapter(
            PushGlobalEvaluatorPort evaluators
    ) {
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
    }

    @Override
    public Mono<Boolean> exists(String evaluatorCode) {
        return evaluators.findDefinition(evaluatorCode).hasElement();
    }
}
