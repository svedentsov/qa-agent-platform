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
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_INDEXING = "INDEXING";
    private static final String STATUS_SUCCESS = "SUCCESS";
    private static final String STATUS_FAILED = "FAILED";

    private final KnowledgePageRepository repository;
    private final KnowledgePageTreeNodeRepository treeNodeRepository;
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
                .map(this::toDocument);
    }

    public Flux<Document> searchDocumentsByTitle(String titlePattern, int limit) {
        if (titlePattern == null || titlePattern.isBlank() || limit <= 0) {
            return Flux.empty();
        }
        return repository.searchByTitle(titlePattern)
                .take(limit)
                .map(this::toDocument);
    }

    private Document toDocument(KnowledgePage page) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("source", page.getTitle());
        metadata.put("page_id", page.getId().toString());
        metadata.put("chunkId", "kb-" + page.getId());
        metadata.put("doc_type", "knowledge_page");
        metadata.put("index_status", page.getStatus());
        if (page.getArtifactPayloadJson() != null) {
            metadata.put("artifact_payload_json", page.getArtifactPayloadJson().asString());
        }
        return new Document(page.getContent(), metadata);
    }

    @Transactional
    public Mono<KnowledgePage> savePage(KnowledgePage page) {
        return Mono.defer(() -> {
            String normalizedTitle = normalizePageTitle(page.getTitle());
            Mono<KnowledgePage> pageToSave;
            if (page.getId() == null) {
                page.setTitle(normalizedTitle);
                page.setStatus(STATUS_PENDING);
                page.setErrorMessage(null);
                pageToSave = Mono.just(page);
            } else {
                pageToSave = repository.findById(page.getId())
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Page not found: " + page.getId())))
                        .map(existing -> {
                            existing.setTitle(normalizedTitle);
                            existing.setContent(page.getContent());
                            existing.setStatus(STATUS_PENDING);
                            existing.setErrorMessage(null);
                            if (page.getChangeDescription() != null) {
                                existing.setChangeDescription(page.getChangeDescription());
                            }
                            if (page.getSourceFileId() != null) {
                                existing.setSourceFileId(page.getSourceFileId());
                            }
                            if (page.getSpaceId() != null) {
                                existing.setSpaceId(page.getSpaceId());
                            }
                            if (page.getArtifactPayloadJson() != null) {
                                existing.setArtifactPayloadJson(page.getArtifactPayloadJson());
                            }
                            return existing;
                        });
            }

            return pageToSave
                    .flatMap(repository::save);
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
                        existing.setStatus(STATUS_PENDING);
                        existing.setErrorMessage(null);
                        return existing;
                    })
                    .flatMap(repository::save);
        });
    }

    @Transactional
    public Mono<KnowledgePage> updatePageSpace(UUID id, UUID spaceId) {
        return repository.findById(id)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Page not found: " + id)))
                .flatMap(existing -> {
                    existing.setSpaceId(spaceId);
                    return repository.save(existing);
                })
                .flatMap(saved -> treeNodeRepository.deleteByItemTypeAndItemId("PAGE", id)
                        .thenReturn(saved));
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
        boolean sourcedFromFile = savedPage.getSourceFileId() != null;
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("doc_type", sourcedFromFile ? "user_file" : "knowledge_page");
        metadata.put("source", savedPage.getTitle());
        metadata.put("page_id", savedPage.getId().toString());
        if (sourcedFromFile) {
            metadata.put("source_file_id", savedPage.getSourceFileId().toString());
            metadata.put("file_id", savedPage.getSourceFileId().toString());
        }
        if (savedPage.getArtifactPayloadJson() != null) {
            metadata.put("artifact_payload_json", savedPage.getArtifactPayloadJson().asString());
        }

        IndexingRequest request = new IndexingRequest(
                documentId,
                savedPage.getTitle(),
                savedPage.getContent(),
                metadata
        );

        indexingPipelineService.process(request)
                .then(repository.updateStatus(savedPage.getId(), STATUS_SUCCESS, null))
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> {
                    log.error("Indexing failed for page {}: {}", savedPage.getId(), e.getMessage());
                    return repository.updateStatus(savedPage.getId(), STATUS_FAILED, e.getMessage());
                })
                .subscribe();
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
                                page.setStatus(STATUS_INDEXING);
                                page.setErrorMessage(null);
                                return repository.save(page);
                            })
                            .collect(Collectors.toList());

                    return Flux.concat(updateMonos)
                            .doOnNext(this::triggerBackgroundIndexing);
                });
    }
}
