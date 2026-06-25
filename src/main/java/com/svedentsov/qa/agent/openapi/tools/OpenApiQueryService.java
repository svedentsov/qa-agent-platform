package com.svedentsov.qa.agent.openapi.tools;

import com.svedentsov.qa.agent.openapi.api.dto.OpenApiSourceRequest;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import io.swagger.v3.oas.models.OpenAPI;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class OpenApiQueryService {

    private final OpenApiSpecParser specParser;
    private final OpenApiChunker chunker;
    private final EmbeddingModel embeddingModel;
    private final LlmClient llmClient;
    private final PromptService promptService;

    public Mono<String> querySpec(OpenApiSourceRequest source, String query) {
        log.info("Парсинг OpenAPI спецификации из источника типа: {}", source.getClass().getSimpleName());
        return Mono.fromCallable(() -> specParser.parse(source))
                .flatMap(openAPI -> executeRagPipeline(openAPI, query));
    }

    private Mono<String> executeRagPipeline(OpenAPI openApi, String query) {
        List<Document> chunks = chunker.split(openApi);
        if (chunks.isEmpty()) {
            return Mono.error(new ProcessingException("Не удалось извлечь контент из OpenAPI спецификации."));
        }
        log.debug("Спецификация разделена на {} чанков.", chunks.size());
        return Mono.fromCallable(() -> {
            VectorStore inMemoryVectorStore = SimpleVectorStore.builder(embeddingModel).build();
            inMemoryVectorStore.add(chunks);
            return inMemoryVectorStore;
        }).flatMap(inMemoryVectorStore -> {
            SearchRequest searchRequest = SearchRequest.builder()
                    .query(query)
                    .topK(5)
                    .build();
            List<Document> similarDocs = inMemoryVectorStore.similaritySearch(searchRequest);
            String structuredContext = similarDocs.stream()
                    .map(doc -> String.format("<doc id=\"%s\">%s</doc>", doc.getId(), doc.getText()))
                    .collect(Collectors.joining("\n\n"));
            log.debug("Найдено {} релевантных чанков для запроса.", similarDocs.size());
            return promptService.renderAsync("ragPrompt", Map.of(
                    "documents", similarDocs,
                    "structuredContext", structuredContext,
                    "question", query,
                    "history_summary", "No previous conversation.",
                    "history", "Нет истории."
            )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED));
        }).map(tuple -> tuple.getT1());
    }
}
