package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.indexing.IndexingRequest;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.application.service.FileContentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
    private final FileContentService fileContentService;
    private final SecurityContextAccessor securityContextAccessor;

    public Flux<KnowledgePage> getAllPages() {
        return repository.findAllByOrderByUpdatedAtDesc();
    }

    public Mono<KnowledgePage> getPage(UUID id) {
        return repository.findById(id);
    }

    public Flux<Document> getDocuments(List<UUID> pageIds) {
        return authorizeExplicitPages(pageIds)
                .flatMapMany(selection -> Flux.fromIterable(documents(selection)));
    }

    /**
     * Resolves explicit pages in request order and authorizes the complete selection before any
     * title or content is emitted. Standalone pages remain global. A page with private file
     * lineage is accessible only to its immutable owner snapshot, and live file links are also
     * checked through {@link FileContentService}.
     */
    public Mono<AuthorizedKnowledgePages> authorizeExplicitPages(List<UUID> pageIds) {
        if (pageIds == null || pageIds.isEmpty()) {
            return Mono.just(new AuthorizedKnowledgePages(null, List.of()));
        }
        List<UUID> requestedIds = new ArrayList<>(pageIds);
        if (requestedIds.stream().anyMatch(Objects::isNull)) {
            return Mono.error(new SourceResolutionException(SourceFailureCode.SOURCE_NOT_FOUND, null));
        }

        return loadPagesInOrder(requestedIds)
                .flatMap(initialPages -> authorizePageLineage(initialPages)
                        .flatMap(initialAuthorization -> loadPagesInOrder(requestedIds)
                                .flatMap(recheckedPages -> verifyStableLineage(initialPages, recheckedPages)
                                        .then(authorizePageLineage(recheckedPages))
                                        .flatMap(recheckedAuthorization -> Objects.equals(
                                                        initialAuthorization.owner(),
                                                        recheckedAuthorization.owner()
                                                )
                                                ? Mono.just(new AuthorizedKnowledgePages(
                                                        recheckedAuthorization.owner(),
                                                        recheckedPages
                                                ))
                                                : Mono.error(new SourceResolutionException(
                                                        SourceFailureCode.SOURCE_NOT_READY,
                                                        requestedIds.getFirst()
                                                ))))));
    }

    public List<Document> documents(AuthorizedKnowledgePages selection) {
        if (selection == null || selection.pages().isEmpty()) {
            return List.of();
        }
        return selection.pages().stream().map(this::toDocument).toList();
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
        boolean privateFileLineage = hasText(page.getSourceOwnerId()) || page.getSourceFileId() != null;
        metadata.put("doc_type", privateFileLineage ? "user_file" : "knowledge_page");
        metadata.put("index_status", page.getStatus());
        if (page.getSourceFileId() != null) {
            metadata.put("source_file_id", page.getSourceFileId().toString());
            metadata.put("file_id", page.getSourceFileId().toString());
        }
        if (hasText(page.getSourceOwnerId())) {
            metadata.put("source_owner_id", page.getSourceOwnerId().trim());
        }
        if (page.getArtifactPayloadJson() != null) {
            metadata.put("artifact_payload_json", page.getArtifactPayloadJson().asString());
        }
        return new Document(page.getContent(), metadata);
    }

    private Mono<List<KnowledgePage>> loadPagesInOrder(List<UUID> pageIds) {
        return Flux.fromIterable(pageIds)
                .concatMap(pageId -> Mono.defer(() -> repository.findById(pageId))
                        .switchIfEmpty(Mono.error(new SourceResolutionException(
                                SourceFailureCode.SOURCE_NOT_FOUND,
                                pageId
                        )))
                        .onErrorMap(error -> !(error instanceof SourceResolutionException),
                                error -> new SourceResolutionException(
                                        SourceFailureCode.SOURCE_NOT_READY,
                                        pageId,
                                        error
                                )))
                .collectList();
    }

    private Mono<PageAuthorization> authorizePageLineage(List<KnowledgePage> pages) {
        KnowledgePage inconsistent = pages.stream()
                .filter(page -> page.getSourceFileId() != null && !hasText(page.getSourceOwnerId()))
                .findFirst()
                .orElse(null);
        if (inconsistent != null) {
            return Mono.error(new SourceResolutionException(
                    SourceFailureCode.SOURCE_NOT_READY,
                    inconsistent.getId()
            ));
        }

        List<KnowledgePage> privatePages = pages.stream()
                .filter(page -> hasText(page.getSourceOwnerId()))
                .toList();
        if (privatePages.isEmpty()) {
            return Mono.just(new PageAuthorization(null));
        }

        UUID firstPrivatePageId = privatePages.getFirst().getId();
        return currentUsername(firstPrivatePageId)
                .flatMap(owner -> {
                    KnowledgePage foreignPage = privatePages.stream()
                            .filter(page -> !owner.equals(page.getSourceOwnerId().trim()))
                            .findFirst()
                            .orElse(null);
                    if (foreignPage != null) {
                        return Mono.error(new SourceResolutionException(
                                SourceFailureCode.SOURCE_FORBIDDEN,
                                foreignPage.getId()
                        ));
                    }

                    KnowledgePage gonePage = privatePages.stream()
                            .filter(page -> page.getSourceFileId() == null)
                            .findFirst()
                            .orElse(null);
                    if (gonePage != null) {
                        return Mono.error(new SourceResolutionException(
                                SourceFailureCode.SOURCE_GONE,
                                gonePage.getId()
                        ));
                    }

                    List<UUID> linkedFileIds = privatePages.stream()
                            .map(KnowledgePage::getSourceFileId)
                            .filter(Objects::nonNull)
                            .collect(Collectors.collectingAndThen(
                                    Collectors.toCollection(LinkedHashSet::new),
                                    ArrayList::new
                            ));
                    return fileContentService.authorizeExplicitFiles(linkedFileIds)
                            .flatMap(authorizedFiles -> owner.equals(authorizedFiles.owner())
                                            && authorizedFiles.fileIds().equals(linkedFileIds)
                                    ? Mono.just(new PageAuthorization(owner))
                                    : Mono.error(new SourceResolutionException(
                                            SourceFailureCode.SOURCE_FORBIDDEN,
                                            firstPrivatePageId
                                    )));
                });
    }

    private Mono<Void> verifyStableLineage(
            List<KnowledgePage> initialPages,
            List<KnowledgePage> recheckedPages
    ) {
        if (initialPages.size() != recheckedPages.size()) {
            UUID sourceId = initialPages.isEmpty() ? null : initialPages.getFirst().getId();
            return Mono.error(new SourceResolutionException(SourceFailureCode.SOURCE_NOT_READY, sourceId));
        }
        for (int index = 0; index < initialPages.size(); index++) {
            KnowledgePage initial = initialPages.get(index);
            KnowledgePage rechecked = recheckedPages.get(index);
            if (Objects.equals(initial.getId(), rechecked.getId())
                    && initial.getSourceFileId() != null
                    && rechecked.getSourceFileId() == null
                    && Objects.equals(normalizeOwner(initial.getSourceOwnerId()),
                    normalizeOwner(rechecked.getSourceOwnerId()))) {
                return Mono.error(new SourceResolutionException(
                        SourceFailureCode.SOURCE_GONE,
                        initial.getId()
                ));
            }
            if (!Objects.equals(initial.getId(), rechecked.getId())
                    || !Objects.equals(initial.getSourceFileId(), rechecked.getSourceFileId())
                    || !Objects.equals(normalizeOwner(initial.getSourceOwnerId()),
                    normalizeOwner(rechecked.getSourceOwnerId()))) {
                return Mono.error(new SourceResolutionException(
                        SourceFailureCode.SOURCE_NOT_READY,
                        initial.getId()
                ));
            }
        }
        return Mono.empty();
    }

    private Mono<String> currentUsername(UUID sourceId) {
        return Mono.defer(() -> {
                    Mono<String> username = securityContextAccessor.getCurrentUsername();
                    return username == null ? Mono.empty() : username;
                })
                .filter(this::hasText)
                .map(String::trim)
                .switchIfEmpty(Mono.error(new SourceResolutionException(
                        SourceFailureCode.SOURCE_FORBIDDEN,
                        sourceId
                )))
                .onErrorMap(error -> !(error instanceof SourceResolutionException),
                        error -> new SourceResolutionException(
                                SourceFailureCode.SOURCE_FORBIDDEN,
                                sourceId,
                                error
                        ));
    }

    private String normalizeOwner(String owner) {
        return hasText(owner) ? owner.trim() : null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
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

    private Mono<Void> indexPage(KnowledgePage savedPage) {
        String documentId = "kb::" + savedPage.getId();
        boolean sourcedFromFile = savedPage.getSourceFileId() != null || hasText(savedPage.getSourceOwnerId());
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("doc_type", sourcedFromFile ? "user_file" : "knowledge_page");
        metadata.put("source", savedPage.getTitle());
        metadata.put("page_id", savedPage.getId().toString());
        if (savedPage.getSourceFileId() != null) {
            metadata.put("source_file_id", savedPage.getSourceFileId().toString());
            metadata.put("file_id", savedPage.getSourceFileId().toString());
        }
        if (hasText(savedPage.getSourceOwnerId())) {
            metadata.put("source_owner_id", savedPage.getSourceOwnerId().trim());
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

        return indexingPipelineService.process(request)
                .then(repository.updateStatus(savedPage.getId(), STATUS_SUCCESS, null))
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> {
                    log.error("Indexing failed for page {}: {}", savedPage.getId(), e.getMessage());
                    return repository.updateStatus(savedPage.getId(), STATUS_FAILED, e.getMessage());
                })
                .then();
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
                            .concatMap(page -> indexPage(page).thenReturn(page));
                });
    }

    public record AuthorizedKnowledgePages(String owner, List<KnowledgePage> pages) {
        public AuthorizedKnowledgePages {
            owner = owner == null || owner.isBlank() ? null : owner.trim();
            pages = List.copyOf(pages == null ? List.of() : pages);
        }

        public List<UUID> pageIds() {
            return pages.stream().map(KnowledgePage::getId).toList();
        }
    }

    private record PageAuthorization(String owner) {
        private PageAuthorization {
            owner = owner == null || owner.isBlank() ? null : owner.trim();
        }
    }
}
