package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.knowledge.service.KnowledgeBaseService;
import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import com.example.ragollama.web.FileContentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
@Order(5)
@Slf4j
@RequiredArgsConstructor
public class UserContextInjectionStep implements RagPipelineStep {

    private final FileContentService fileContentService;
    private final KnowledgeBaseService knowledgeBaseService;

    @Override
    @SuppressWarnings("unchecked")
    public Mono<RagFlowContext> process(RagFlowContext context) {
        Object fileIdsObject = context.promptModel().get("fileIds");
        Object pageIdsObject = context.promptModel().get("knowledgePageIds");

        List<UUID> fileUuids = (fileIdsObject instanceof List) ?
                ((List<?>) fileIdsObject).stream().map(id -> UUID.fromString(id.toString())).toList() : List.of();

        List<UUID> pageUuids = (pageIdsObject instanceof List) ?
                ((List<?>) pageIdsObject).stream().map(id -> UUID.fromString(id.toString())).toList() : List.of();

        if (fileUuids.isEmpty() && pageUuids.isEmpty()) {
            return Mono.just(context);
        }

        log.info("Шаг [05] User Context Injection: файлов: {}, страниц знаний: {}", fileUuids.size(), pageUuids.size());

        Mono<String> filesContentMono = fileContentService.getAggregatedContent(fileUuids).defaultIfEmpty("");

        Mono<String> pagesContentMono = !pageUuids.isEmpty() ?
                knowledgeBaseService.getAllPages()
                        .filter(p -> pageUuids.contains(p.getId()))
                        .map(p -> String.format("<knowledge_page title=\"%s\">\n%s\n</knowledge_page>", p.getTitle(), p.getContent()))
                        .collect(Collectors.joining("\n\n"))
                : Mono.just("");

        return Mono.zip(filesContentMono, pagesContentMono)
                .map(tuple -> {
                    String files = tuple.getT1();
                    String pages = tuple.getT2();
                    StringBuilder sb = new StringBuilder();
                    if (!files.isEmpty()) sb.append(files).append("\n\n");
                    if (!pages.isEmpty()) sb.append(pages);
                    return sb.toString();
                })
                .filter(s -> !s.isEmpty())
                .map(context::withUserProvidedContext)
                .defaultIfEmpty(context);
    }
}
