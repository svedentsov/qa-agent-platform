package com.example.ragollama.rag.strategy;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
@ConditionalOnProperty(name = "app.rag.arrangement-strategy", havingValue = "sandwich")
public class SandwichArrangementStrategy implements ContextArrangementStrategy {

    public SandwichArrangementStrategy() {
        log.info("Активирована стратегия компоновки контекста: SandwichArrangementStrategy");
    }

    @Override
    public List<Document> arrange(List<Document> sortedDocs) {
        if (sortedDocs == null || sortedDocs.size() < 3) {
            return sortedDocs;
        }

        List<Document> reordered = new ArrayList<>();
        int left = 0;
        int right = sortedDocs.size() - 1;

        while (left <= right) {
            if (left <= right) {
                reordered.add(sortedDocs.get(left++));
            }
            if (left <= right) {
                reordered.add(sortedDocs.get(right--));
            }
        }
        log.debug("Документы переупорядочены для стратегии 'Сэндвич'. Исходный размер: {}, итоговый: {}.",
                sortedDocs.size(), reordered.size());
        return reordered;
    }
}
