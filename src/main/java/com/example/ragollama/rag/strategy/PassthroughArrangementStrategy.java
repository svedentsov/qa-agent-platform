package com.example.ragollama.rag.strategy;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@ConditionalOnProperty(name = "app.rag.arrangement-strategy", havingValue = "passthrough", matchIfMissing = true)
public class PassthroughArrangementStrategy implements ContextArrangementStrategy {

    public PassthroughArrangementStrategy() {
        log.info("Активирована стратегия компоновки контекста: PassthroughArrangementStrategy (по умолчанию)");
    }

    @Override
    public List<Document> arrange(List<Document> documents) {
        log.debug("Стратегия 'passthrough' применена. Порядок документов не изменен.");
        return documents;
    }
}
