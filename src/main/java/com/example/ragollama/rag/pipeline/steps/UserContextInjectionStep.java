package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@Order(5)
@Slf4j
@RequiredArgsConstructor
public class UserContextInjectionStep implements RagPipelineStep {

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        log.debug("Шаг [05] User Context Injection: пропуск (логика перенесена в RetrievalStep).");
        return Mono.just(context);
    }
}
