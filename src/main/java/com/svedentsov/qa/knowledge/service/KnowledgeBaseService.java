package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.indexing.IndexingRequest;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeBaseService {

    private static final int MAX_PAGE_TITLE_LENGTH = 255;

    private final KnowledgePageRepository repository;
    private final KnowledgePageTreeNodeRepository treeNodeRepository;
    private final IndexingPipelineService indexingPipelineService;
    private final KnowledgeSpaceService knowledgeSpaceService;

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
        return Mono.defer(() -> {
            String normalizedTitle = normalizePageTitle(page.getTitle());
            Mono<KnowledgePage> pageToSave;
            if (page.getId() == null) {
                page.setTitle(normalizedTitle);
                page.setStatus("INDEXING");
                pageToSave = resolveSpaceId(page.getSpaceId())
                        .map(spaceId -> {
                            page.setSpaceId(spaceId);
                            return page;
                        });
            } else {
                pageToSave = repository.findById(page.getId())
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Page not found: " + page.getId())))
                        .map(existing -> {
                            existing.setTitle(normalizedTitle);
                            existing.setContent(page.getContent());
                            existing.setStatus("INDEXING");
                            existing.setErrorMessage(null);
                            existing.setSourceFileId(page.getSourceFileId());
                            if (page.getSpaceId() != null) {
                                existing.setSpaceId(page.getSpaceId());
                            }
                            return existing;
                        });
            }

            return pageToSave
                    .flatMap(repository::save)
                    .doOnSuccess(this::triggerBackgroundIndexing);
        });
    }

    @Transactional
    public Mono<KnowledgePage> updatePageTitle(UUID id, String title) {
        return Mono.defer(() -> {
            String normalizedTitle = normalizePageTitle(title);
            return repository.findById(id)
                    .switchIfEmpty(Mono.error(new ResourceNotFoundException("Page not found: " + id)))
                    .map(existing -> {
                        existing.setTitle(normalizedTitle);
                        existing.setStatus("INDEXING");
                        existing.setErrorMessage(null);
                        return existing;
                    })
                    .flatMap(repository::save)
                    .doOnSuccess(this::triggerBackgroundIndexing);
        });
    }

    private String normalizePageTitle(String title) {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Page title is required.");
        }

        String trimmedTitle = title.trim();
        if (trimmedTitle.length() > MAX_PAGE_TITLE_LENGTH) {
            throw new IllegalArgumentException("Page title must be 255 characters or fewer.");
        }

        return trimmedTitle;
    }

    private void triggerBackgroundIndexing(KnowledgePage savedPage) {
        String documentId = "kb::" + savedPage.getId();
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("doc_type", "knowledge_page");
        metadata.put("source", "Knowledge Base");
        metadata.put("page_id", savedPage.getId().toString());
        if (savedPage.getSourceFileId() != null) {
            metadata.put("source_file_id", savedPage.getSourceFileId().toString());
        }

        IndexingRequest request = new IndexingRequest(
                documentId,
                savedPage.getTitle(),
                savedPage.getContent(),
                metadata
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

    private Mono<UUID> resolveSpaceId(UUID requestedSpaceId) {
        if (requestedSpaceId != null) {
            return Mono.just(requestedSpaceId);
        }
        return knowledgeSpaceService.ensureDefaultSpace()
                .map(com.svedentsov.qa.knowledge.domain.KnowledgeSpace::getId);
    }

    @Transactional
    public Mono<Void> deletePage(UUID id) {
        String documentId = "kb::" + id;
        indexingPipelineService.cancelIndexing(documentId);
        return repository.deleteById(id)
                .then(treeNodeRepository.deleteByItemTypeAndItemId("PAGE", id))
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
