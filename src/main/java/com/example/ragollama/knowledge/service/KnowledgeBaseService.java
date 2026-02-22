package com.example.ragollama.knowledge.service;

import com.example.ragollama.indexing.IndexingPipelineService;
import com.example.ragollama.indexing.IndexingRequest;
import com.example.ragollama.knowledge.domain.KnowledgePage;
import com.example.ragollama.knowledge.repository.KnowledgePageRepository;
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
import java.util.stream.Collectors;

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

        return repository.findAllById(pageIds)
                .map(page -> {
                    Map<String, Object> metadata = Map.of(
                            "source", page.getTitle(),
                            "page_id", page.getId().toString(),
                            "chunkId", "kb-" + page.getId(),
                            "doc_type", "knowledge_page"
                    );
                    return new Document(page.getContent(), metadata);
                });
    }

    @Transactional
    public Mono<KnowledgePage> savePage(KnowledgePage page) {
        Mono<KnowledgePage> pageToSave;
        if (page.getId() == null) {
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

        indexingPipelineService.process(request)
                .then(repository.updateStatus(savedPage.getId(), "SUCCESS", null))
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> {
                    log.error("Indexing failed for page {}: {}", savedPage.getId(), e.getMessage());
                    return repository.updateStatus(savedPage.getId(), "FAILED", e.getMessage());
                })
                .subscribe();
    }

    @Transactional
    public Mono<Void> deletePage(UUID id) {
        String documentId = "kb::" + id;
        indexingPipelineService.cancelIndexing(documentId);
        return repository.deleteById(id)
                .then(indexingPipelineService.delete(List.of(documentId)))
                .then();
    }

    @Transactional
    public Flux<KnowledgePage> reindexPages(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Flux.empty();
        }
        return repository.findAllById(ids)
                .collectList()
                .flatMapMany(pages -> {
                    List<Mono<KnowledgePage>> updateMonos = pages.stream()
                            .map(page -> {
                                page.setStatus("INDEXING");
                                page.setErrorMessage(null);
                                return repository.save(page);
                            })
                            .collect(Collectors.toList());

                    return Flux.concat(updateMonos)
                            .doOnNext(this::triggerBackgroundIndexing);
                });
    }
}
