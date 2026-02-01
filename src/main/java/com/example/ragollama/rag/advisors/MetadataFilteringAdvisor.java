package com.example.ragollama.rag.advisors;

import com.example.ragollama.rag.pipeline.RagFlowContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Optional;

@Slf4j
@Component
@Order(20)
public class MetadataFilteringAdvisor implements RagAdvisor {

    @Override
    public Mono<RagFlowContext> advise(RagFlowContext context) {
        final String query = context.originalQuery().toLowerCase();
        Optional<String> mentionedSource = context.rerankedDocuments().stream()
                .map(doc -> (String) doc.getMetadata().get("source"))
                .filter(sourceName -> sourceName != null && query.contains(sourceName.toLowerCase()))
                .findFirst();

        if (mentionedSource.isPresent()) {
            String sourceName = mentionedSource.get();
            String instruction = String.format(
                    "При ответе на вопрос удели особое внимание информации из источника '%s'.", sourceName
            );
            context.promptModel().put("priority_source_instruction", instruction);
            log.info("MetadataFilteringAdvisor: найден приоритетный источник '{}'. Добавлена инструкция в промпт.", sourceName);
        } else {
            context.promptModel().put("priority_source_instruction", "");
        }

        return Mono.just(context);
    }
}
