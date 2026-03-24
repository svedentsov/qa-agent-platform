package com.svedentsov.rag.monitoring;

import com.svedentsov.rag.monitoring.domain.KnowledgeGapRepository;
import com.svedentsov.rag.monitoring.model.KnowledgeGap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Service
@Slf4j
@RequiredArgsConstructor
public class KnowledgeGapService {

    private final KnowledgeGapRepository repository;

    @Transactional
    public Mono<Void> recordGap(String query) {
        log.warn("Обнаружен пробел в знаниях для запроса: '{}'. Запись сохраняется.", query);
        KnowledgeGap gap = KnowledgeGap.builder()
                .queryText(query)
                .build();
        return repository.save(gap).then();
    }
}
