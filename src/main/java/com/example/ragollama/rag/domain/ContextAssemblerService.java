package com.example.ragollama.rag.domain;

import com.example.ragollama.rag.strategy.ContextArrangementStrategy;
import com.example.ragollama.shared.config.properties.AppProperties;
import com.example.ragollama.shared.tokenization.TokenizationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.List;

@Service
@Slf4j
public class ContextAssemblerService {

    private final TokenizationService tokenizationService;
    private final ContextArrangementStrategy arrangementStrategy;
    private final int maxContextTokens;

    private static final int SYSTEM_PROMPT_RESERVE = 500;

    public ContextAssemblerService(
            TokenizationService tokenizationService,
            ContextArrangementStrategy arrangementStrategy,
            AppProperties appProperties) {
        this.tokenizationService = tokenizationService;
        this.arrangementStrategy = arrangementStrategy;
        this.maxContextTokens = appProperties.context().maxTokens() - SYSTEM_PROMPT_RESERVE;
        log.info("ContextAssemblerService: эффективный лимит контекста документов: {}", maxContextTokens);
    }

    public Mono<List<Document>> assembleContext(List<Document> documents) {
        return Mono.fromCallable(() -> executeAssembly(documents))
                .subscribeOn(Schedulers.boundedElastic());
    }

    private List<Document> executeAssembly(List<Document> documents) {
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }
        List<Document> arrangedDocs = arrangementStrategy.arrange(documents);
        List<Document> resultDocs = new ArrayList<>();
        int currentTokens = 0;
        for (Document doc : arrangedDocs) {
            String text = doc.getText();
            int docTokens = tokenizationService.countTokens(text) + 20;
            if (currentTokens + docTokens <= maxContextTokens) {
                resultDocs.add(doc);
                currentTokens += docTokens;
            } else {
                int spaceLeft = maxContextTokens - currentTokens;
                if (spaceLeft > 50) {
                    log.debug("Документ {} усекается, чтобы влезть в окно (осталось {} токенов).", doc.getId(), spaceLeft);
                    String truncatedText = tokenizationService.truncate(text, spaceLeft - 25);
                    resultDocs.add(new Document(truncatedText, doc.getMetadata()));
                }
                break;
            }
        }

        log.debug("Контекст собран: {} документов, ~{} токенов.", resultDocs.size(), currentTokens);
        return resultDocs;
    }
}
