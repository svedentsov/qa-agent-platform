package com.example.ragollama.knowledge.service;

import com.example.ragollama.indexing.IndexingPipelineService;
import com.example.ragollama.indexing.IndexingRequest;
import com.example.ragollama.knowledge.domain.KnowledgePage;
import com.example.ragollama.knowledge.domain.KnowledgePageRepository;
import com.example.ragollama.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeBaseService {

    private final KnowledgePageRepository repository;
    private final IndexingPipelineService indexingPipelineService;

    public Flux<KnowledgePage> getAllPages() {
        return repository.findAllByOrderByUpdatedAtDesc();
    }

    public Mono<KnowledgePage> getPage(UUID id) {
        return repository.findById(id);
    }

    public Flux<Document> getDocuments(List<UUID> pageIds) {
        if (pageIds == null || pageIds.isEmpty()) {
            return Flux.empty();
        }
        log.debug("KnowledgeBaseService: Запрос документов с IDs: {}", pageIds);

        return repository.findAllById(pageIds)
                .map(page -> {
                    log.debug("KnowledgeBaseService: Найдена страница '{}' ({})", page.getTitle(), page.getId());
                    Map<String, Object> metadata = Map.of(
                            "source", page.getTitle(),
                            "page_id", page.getId().toString(),
                            "chunkId", "kb-" + page.getId(),
                            "doc_type", "knowledge_page"
                    );
                    return new Document(page.getContent(), metadata);
                })
                .doOnComplete(() -> log.debug("KnowledgeBaseService: Поиск завершен."));
    }

    @Transactional
    public Mono<KnowledgePage> savePage(KnowledgePage page) {
        Mono<KnowledgePage> pageToSave;
        if (page.getId() == null) {
            page.setCreatedBy("default-user");
            page.setStatus("INDEXING");
            pageToSave = Mono.just(page);
        } else {
            pageToSave = repository.findById(page.getId())
                    .switchIfEmpty(Mono.error(new ResourceNotFoundException("Page not found: " + page.getId())))
                    .map(existing -> {
                        existing.setTitle(page.getTitle());
                        existing.setContent(page.getContent());
                        existing.setStatus("INDEXING");
                        existing.setErrorMessage(null);
                        return existing;
                    });
        }

        return pageToSave
                .flatMap(repository::save)
                .doOnSuccess(this::triggerBackgroundIndexing);
    }

    private void triggerBackgroundIndexing(KnowledgePage savedPage) {
        String documentId = "kb::" + savedPage.getId();
        IndexingRequest request = new IndexingRequest(
                documentId,
                savedPage.getTitle(),
                savedPage.getContent(),
                Map.of("doc_type", "knowledge_page", "source", "Knowledge Base")
        );

        indexingPipelineService.delete(List.of(documentId))
                .then(indexingPipelineService.process(request))
                .then(repository.updateStatus(savedPage.getId(), "SUCCESS", null))
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> {
                    log.error("Indexing failed for {}: {}", savedPage.getId(), e.getMessage());
                    return repository.updateStatus(savedPage.getId(), "FAILED", e.getMessage());
                })
                .subscribe();
    }

    @Transactional
    public Mono<Void> deletePage(UUID id) {
        return repository.deleteById(id)
                .then(indexingPipelineService.delete(List.of("kb::" + id)))
                .then();
    }
}
