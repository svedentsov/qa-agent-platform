package com.example.ragollama.rag.advisors;

import com.example.ragollama.rag.pipeline.RagFlowContext;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

@Component
@Order(10)
public class CurrentDateAdvisor implements RagAdvisor {

    @Override
    public Mono<RagFlowContext> advise(RagFlowContext context) {
        context.promptModel()
                .put("current_date", LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE));
        return Mono.just(context);
    }
}
