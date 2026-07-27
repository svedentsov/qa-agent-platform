package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.indexing.IndexingRequest;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceFileRetirementService;
import com.svedentsov.qa.orchestration.runtime.source.SourceGrantService;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.orchestration.runtime.source.SourceTombstoneLookupService;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.application.service.FileContentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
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
    private static final String EDIT_CONFLICT_MESSAGE =
            "Страница была изменена в другой вкладке. Ваши изменения не сохранены. "
                    + "Обновите страницу и повторите сохранение.";

    private final KnowledgePageRepository repository;
    private final KnowledgePageTreeNodeRepository treeNodeRepository;
    private final IndexingPipelineService indexingPipelineService;
    private final FileContentService fileContentService;
    private final SecurityContextAccessor securityContextAccessor;
    private final SourceGrantService sourceGrantService;
    private final SourceFileRetirementService sourceRetirementService;
    private final SourceTombstoneLookupService sourceTombstoneLookupService;

    public Flux<KnowledgePage> getAllPages() {
        return currentUiAccess()
                .flatMapMany(access -> repository.findAllByOrderByUpdatedAtDesc()
                        .filterWhen(page -> canReadPage(access, page)));
    }

    public Mono<KnowledgePage> getPage(UUID id) {
        return currentUiAccess()
                .flatMap(access -> repository.findById(id)
                        .filterWhen(page -> canReadPage(access, page))
                        .switchIfEmpty(pageNotFound(id)));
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
        return currentUiAccess()
                .flatMapMany(access -> repository.searchByTitle(titlePattern)
                        .filterWhen(page -> canReadPage(access, page))
                        .take(limit)
                        .map(this::toDocument));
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
                        .switchIfEmpty(sourceTombstoneLookupService
                                .classifyMissingKnowledgePage(pageId)
                                .flatMap(code -> Mono.error(new SourceResolutionException(code, pageId))))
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
                .filter(page -> page.getOwnerUserId() != null || hasText(page.getSourceOwnerId()))
                .toList();
        if (privatePages.isEmpty()) {
            return Mono.just(new PageAuthorization(null));
        }

        UUID firstPrivatePageId = privatePages.getFirst().getId();
        return currentUiAccessForSource(firstPrivatePageId)
                .flatMap(access -> Flux.fromIterable(privatePages)
                        .concatMap(page -> canReadPage(access, page)
                                .filter(Boolean::booleanValue)
                                .switchIfEmpty(Mono.error(new SourceResolutionException(
                                        SourceFailureCode.SOURCE_FORBIDDEN,
                                        page.getId()
                                )))
                                .thenReturn(page))
                        .then(Mono.defer(() -> {
                            KnowledgePage gonePage = privatePages.stream()
                                    .filter(page -> hasText(page.getSourceOwnerId()))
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
                                    .flatMap(authorizedFiles -> authorizedFiles.fileIds().equals(linkedFileIds)
                                            ? Mono.just(new PageAuthorization(access.username()))
                                            : Mono.error(new SourceResolutionException(
                                                    SourceFailureCode.SOURCE_FORBIDDEN,
                                                    firstPrivatePageId
                                            )));
                        })));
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
                    normalizeOwner(rechecked.getSourceOwnerId()))
                    || !Objects.equals(initial.getOwnerUserId(), rechecked.getOwnerUserId())) {
                return Mono.error(new SourceResolutionException(
                        SourceFailureCode.SOURCE_NOT_READY,
                        initial.getId()
                ));
            }
        }
        return Mono.empty();
    }

    private Mono<UiAccess> currentUiAccessForSource(UUID sourceId) {
        return currentUiAccess()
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
        return currentUiAccess().flatMap(access -> Mono.defer(() -> {
            String normalizedTitle = normalizePageTitle(page.getTitle());
            Mono<KnowledgePage> pageToSave;
            if (page.getId() == null) {
                page.setTitle(normalizedTitle);
                page.setOwnerUserId(UUID.fromString(access.userId()));
                page.setStatus(STATUS_PENDING);
                page.setErrorMessage(null);
                pageToSave = Mono.just(page);
            } else {
                pageToSave = repository.findById(page.getId())
                        .switchIfEmpty(pageNotFound(page.getId()))
                        .flatMap(existing -> requireWriteAccess(access, existing).thenReturn(existing))
                        .map(existing -> {
                            requireCurrentEditRevision(page, existing);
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
                    .flatMap(repository::save)
                    .flatMap(saved -> registerManualSource(saved, access).thenReturn(saved));
        })).onErrorMap(
                OptimisticLockingFailureException.class,
                error -> editConflict()
        );
    }

    @Transactional
    public Mono<KnowledgePage> updatePageTitle(UUID id, String title) {
        return currentUiAccess().flatMap(access -> Mono.defer(() -> {
            String normalizedTitle = normalizePageTitle(title);
            return repository.findById(id)
                    .switchIfEmpty(pageNotFound(id))
                    .flatMap(existing -> requireWriteAccess(access, existing).thenReturn(existing))
                    .map(existing -> {
                        existing.setTitle(normalizedTitle);
                        existing.setStatus(STATUS_PENDING);
                        existing.setErrorMessage(null);
                        return existing;
                    })
                    .flatMap(repository::save)
                    .flatMap(saved -> registerManualSource(saved, access).thenReturn(saved));
        })).onErrorMap(
                OptimisticLockingFailureException.class,
                error -> editConflict()
        );
    }

    private Mono<Void> registerManualSource(KnowledgePage page, UiAccess access) {
        if (page == null
                || page.getId() == null
                || page.getOwnerUserId() == null
                || page.getSourceFileId() != null
                || hasText(page.getSourceOwnerId())) {
            return Mono.empty();
        }
        return sourceGrantService.registerManualKnowledgePageSource(
                page.getId(),
                access.userId(),
                access.username()
        );
    }

    @Transactional
    public Mono<KnowledgePage> updatePageSpace(UUID id, UUID spaceId) {
        return currentUiAccess()
                .flatMap(access -> repository.findById(id)
                        .switchIfEmpty(pageNotFound(id))
                        .flatMap(existing -> requireWriteAccess(access, existing).thenReturn(existing))
                        .flatMap(existing -> {
                            existing.setSpaceId(spaceId);
                            return repository.save(existing);
                        })
                        .flatMap(saved -> sourceGrantService.syncKnowledgePageSpace(
                                        id,
                                        spaceId,
                                        access.username()
                                )
                                .then(treeNodeRepository.deleteByItemTypeAndItemId("PAGE", id))
                                .thenReturn(saved)))
                .onErrorMap(
                        OptimisticLockingFailureException.class,
                        error -> editConflict()
                );
    }

    private void requireCurrentEditRevision(KnowledgePage requested, KnowledgePage existing) {
        if (requested.getEditRevision() == null
                || !Objects.equals(requested.getEditRevision(), existing.getEditRevision())) {
            throw editConflict();
        }
    }

    private ResponseStatusException editConflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, EDIT_CONFLICT_MESSAGE);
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
        return currentUiAccess()
                .flatMap(access -> repository.findById(id)
                        .switchIfEmpty(pageNotFound(id))
                        .flatMap(existing -> requireWriteAccess(access, existing)
                                .then(retireManualPageSource(existing, access)))
                        .then(Mono.defer(() -> {
                            String documentId = "kb::" + id;
                            indexingPipelineService.cancelIndexing(documentId);
                            return repository.deleteById(id)
                                    .then(treeNodeRepository.deleteByItemTypeAndItemId("PAGE", id))
                                    .then(indexingPipelineService.delete(List.of(documentId)))
                                    .then();
                        })));
    }

    private Mono<Void> retireManualPageSource(KnowledgePage page, UiAccess access) {
        if (page.getSourceFileId() != null) {
            return Mono.empty();
        }
        RequestIdentity identity = RequestIdentity.authenticated(
                access.username(),
                access.userId(),
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );
        return sourceRetirementService.retireKnowledgePage(page.getId(), identity);
    }

    @Transactional
    public Flux<KnowledgePage> reindexPages(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Flux.empty();
        }
        return currentUiAccess()
                .flatMapMany(access -> Flux.fromIterable(ids)
                        .concatMap(id -> repository.findById(id)
                                .switchIfEmpty(pageNotFound(id))
                                .flatMap(page -> requireWriteAccess(access, page).thenReturn(page)))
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
                        }));
    }

    public Mono<Boolean> canEditPage(KnowledgePage page) {
        return currentUiAccess().map(access -> hasWriteAccess(access, page));
    }

    public Mono<Boolean> canManagePageGrants(KnowledgePage page) {
        if (page == null || page.getId() == null) {
            return Mono.just(false);
        }
        return currentUiAccess()
                .flatMap(access -> sourceGrantService.canManageKnowledgePage(page.getId(), access.username()));
    }

    public Flux<SourceGrantService.SourceGrantView> listPageGrants(UUID pageId) {
        return currentUiAccess()
                .flatMapMany(access -> repository.findById(pageId)
                        .switchIfEmpty(pageNotFound(pageId))
                        .flatMap(page -> requireGrantManagement(access, page).thenReturn(page))
                        .flatMapMany(page -> sourceGrantService.listKnowledgePageGrants(
                                pageId,
                                access.username()
                        )));
    }

    public Mono<SourceGrantService.SourceGrantView> grantPageRead(UUID pageId, String granteeUsername) {
        return currentUiAccess()
                .flatMap(access -> repository.findById(pageId)
                        .switchIfEmpty(pageNotFound(pageId))
                        .flatMap(page -> requireGrantManagement(access, page).thenReturn(page))
                        .flatMap(page -> sourceGrantService.grantKnowledgePageRead(
                                pageId,
                                access.username(),
                                access.userId(),
                                granteeUsername
                        )));
    }

    public Mono<Void> revokePageRead(UUID pageId, UUID granteeUserId) {
        return currentUiAccess()
                .flatMap(access -> repository.findById(pageId)
                        .switchIfEmpty(pageNotFound(pageId))
                        .flatMap(page -> requireGrantManagement(access, page).thenReturn(page))
                        .flatMap(page -> sourceGrantService.revokeKnowledgePageRead(
                                pageId,
                                access.username(),
                                access.userId(),
                                granteeUserId
                        )));
    }

    public Mono<SourceGrantService.OwnershipTransferView> transferPageOwnership(
            UUID pageId,
            String targetUsername
    ) {
        return currentUiAccess()
                .flatMap(access -> repository.findById(pageId)
                        .switchIfEmpty(pageNotFound(pageId))
                        .flatMap(page -> requireWriteAccess(access, page)
                                .then(requireGrantManagement(access, page))
                                .thenReturn(page))
                        .flatMap(page -> sourceGrantService.transferKnowledgePageOwnership(
                                pageId,
                                access.username(),
                                access.userId(),
                                targetUsername
                        )));
    }

    private Mono<Boolean> canReadPage(UiAccess access, KnowledgePage page) {
        if (page == null) {
            return Mono.just(false);
        }
        UUID ownerUserId = page.getOwnerUserId();
        String sourceOwner = normalizeOwner(page.getSourceOwnerId());
        if (ownerUserId == null && sourceOwner == null) {
            return Mono.just(true);
        }
        if (ownerUserId != null && ownerUserId.toString().equals(access.userId())) {
            return Mono.just(true);
        }
        if (sourceOwner != null && sourceOwner.equals(access.username())) {
            return Mono.just(true);
        }
        return sourceGrantService.canReadKnowledgePage(page.getId(), access.userId());
    }

    private Mono<Void> requireWriteAccess(UiAccess access, KnowledgePage page) {
        return hasWriteAccess(access, page) ? Mono.empty() : pageNotFound(page == null ? null : page.getId());
    }

    private boolean hasWriteAccess(UiAccess access, KnowledgePage page) {
        if (access == null || page == null) {
            return false;
        }
        if (page.getOwnerUserId() != null) {
            return page.getOwnerUserId().toString().equals(access.userId());
        }
        String sourceOwner = normalizeOwner(page.getSourceOwnerId());
        if (sourceOwner != null) {
            return sourceOwner.equals(access.username());
        }
        return access.admin();
    }

    private Mono<Void> requireGrantManagement(UiAccess access, KnowledgePage page) {
        return sourceGrantService.canManageKnowledgePage(page.getId(), access.username())
                .filter(Boolean::booleanValue)
                .switchIfEmpty(pageNotFound(page.getId()))
                .then();
    }

    private boolean hasAdminRole(List<String> roles) {
        return roles != null && roles.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .anyMatch(role -> role.equalsIgnoreCase("ADMIN") || role.equalsIgnoreCase("ROLE_ADMIN"));
    }

    private Mono<UiAccess> currentUiAccess() {
        return Mono.zip(
                        securityContextAccessor.getCurrentUsername().filter(this::hasText).map(String::trim),
                        securityContextAccessor.getCurrentUserId().filter(this::hasText).map(String::trim),
                        securityContextAccessor.getCurrentRoles().defaultIfEmpty(List.of())
                )
                .map(tuple -> new UiAccess(
                        tuple.getT1(),
                        tuple.getT2(),
                        hasAdminRole(tuple.getT3())
                ));
    }

    private <T> Mono<T> pageNotFound(UUID id) {
        return Mono.error(new ResourceNotFoundException("Page not found: " + id));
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

    private record UiAccess(String username, String userId, boolean admin) {
    }
}
