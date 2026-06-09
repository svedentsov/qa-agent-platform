package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.indexing.IndexingRequest;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HexFormat;
import java.util.Set;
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
    private static final String SOURCE_FRAGMENT_TYPE_FULL_FILE = "FULL_FILE";
    private static final String SOURCE_FRAGMENT_ID_FULL_FILE = "full-file";
    private static final Set<String> ALLOWED_REQUIREMENT_TYPES = Set.of(
            "FUNCTIONAL",
            "NON_FUNCTIONAL",
            "BUSINESS_RULE",
            "CONSTRAINT",
            "SECURITY",
            "PERFORMANCE",
            "USABILITY",
            "AVAILABILITY"
    );
    private static final Set<String> ALLOWED_REQUIREMENT_PRIORITIES = Set.of(
            "CRITICAL",
            "HIGH",
            "MEDIUM",
            "LOW",
            "OPTIONAL"
    );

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
                    Map<String, Object> metadata = new HashMap<>();
                    metadata.put("source", page.getTitle());
                    metadata.put("page_id", page.getId().toString());
                    metadata.put("chunkId", "kb-" + page.getId());
                    metadata.put("doc_type", "knowledge_page");
                    if (page.getRequirementType() != null) {
                        metadata.put("requirement_type", page.getRequirementType());
                    }
                    if (page.getRequirementPriority() != null) {
                        metadata.put("requirement_priority", page.getRequirementPriority());
                    }
                    if (page.getClassificationConfidence() != null) {
                        metadata.put("classification_confidence", page.getClassificationConfidence());
                    }
                    if (page.getDecompositionCategoryId() != null) {
                        metadata.put("decomposition_category_id", page.getDecompositionCategoryId().toString());
                    }
                    if (page.getDecompositionCategoryKey() != null) {
                        metadata.put("decomposition_category_key", page.getDecompositionCategoryKey());
                    }
                    if (page.getArtifactPayloadJson() != null) {
                        metadata.put("artifact_payload_json", page.getArtifactPayloadJson().asString());
                    }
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
                page.setStatus(STATUS_PENDING);
                page.setErrorMessage(null);
                normalizeSourceMetadata(page);
                normalizeClassificationMetadata(page);
                normalizeCategoryMetadata(page);
                normalizeSourceContentHash(page);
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
                            existing.setStatus(STATUS_PENDING);
                            existing.setErrorMessage(null);
                            mergeSourceMetadata(existing, page);
                            mergeClassificationMetadata(existing, page);
                            mergeCategoryMetadata(existing, page);
                            normalizeSourceContentHash(existing);
                            if (page.getChangeDescription() != null) {
                                existing.setChangeDescription(page.getChangeDescription());
                            }
                            if (page.getSpaceId() != null) {
                                existing.setSpaceId(page.getSpaceId());
                            }
                            return existing;
                        });
            }

            return pageToSave
                    .flatMap(repository::save);
        });
    }

    private void normalizeSourceMetadata(KnowledgePage page) {
        if (page.getTestModelSource() == null) {
            page.setTestModelSource(false);
        }
        if (page.getSourceFileId() != null && page.getSourceFragmentType() == null) {
            page.setSourceFragmentType(SOURCE_FRAGMENT_TYPE_FULL_FILE);
        }
        if (SOURCE_FRAGMENT_TYPE_FULL_FILE.equals(page.getSourceFragmentType())) {
            if (page.getSourceFragmentId() == null) {
                page.setSourceFragmentId(SOURCE_FRAGMENT_ID_FULL_FILE);
            }
            if (page.getSourceOrder() == null) {
                page.setSourceOrder(0);
            }
        }
    }

    private void normalizeClassificationMetadata(KnowledgePage page) {
        page.setRequirementType(normalizeAllowed(page.getRequirementType(), ALLOWED_REQUIREMENT_TYPES));
        page.setRequirementPriority(normalizeAllowed(page.getRequirementPriority(), ALLOWED_REQUIREMENT_PRIORITIES));
        if (page.getClassificationConfidence() != null) {
            page.setClassificationConfidence(Math.max(0.0, Math.min(1.0, page.getClassificationConfidence())));
        }
        if (page.getClassificationReason() != null && page.getClassificationReason().isBlank()) {
            page.setClassificationReason(null);
        }
    }

    private void normalizeCategoryMetadata(KnowledgePage page) {
        if (page.getDecompositionCategoryKey() != null) {
            page.setDecompositionCategoryKey(normalizeCategoryKey(page.getDecompositionCategoryKey()));
        }
        if (page.getArtifactPayloadJson() == null && page.getDecompositionCategoryKey() != null) {
            page.setArtifactPayloadJson(Json.of("{}"));
        }
    }

    private void normalizeSourceContentHash(KnowledgePage page) {
        if (page == null || page.getContent() == null) {
            return;
        }
        page.setSourceContentHash(sha256(page.getContent()));
    }

    private void mergeSourceMetadata(KnowledgePage existing, KnowledgePage incoming) {
        if (!hasExplicitSourceMetadata(incoming)) {
            return;
        }

        normalizeSourceMetadata(incoming);
        existing.setSourceFileId(incoming.getSourceFileId());
        existing.setSourcePageId(incoming.getSourcePageId());
        existing.setSourceFragmentId(incoming.getSourceFragmentId());
        existing.setSourceFragmentType(incoming.getSourceFragmentType());
        existing.setSourcePath(incoming.getSourcePath());
        existing.setSourceOrder(incoming.getSourceOrder());
        if (incoming.getSourceContentHash() != null) {
            existing.setSourceContentHash(incoming.getSourceContentHash());
        }
        existing.setDecompositionRunId(incoming.getDecompositionRunId());
        existing.setTestModelSource(incoming.getTestModelSource());
    }

    private void mergeClassificationMetadata(KnowledgePage existing, KnowledgePage incoming) {
        if (!hasExplicitClassificationMetadata(incoming)) {
            return;
        }

        normalizeClassificationMetadata(incoming);
        existing.setRequirementType(incoming.getRequirementType());
        existing.setRequirementPriority(incoming.getRequirementPriority());
        existing.setClassificationConfidence(incoming.getClassificationConfidence());
        existing.setClassificationReason(incoming.getClassificationReason());
    }

    private void mergeCategoryMetadata(KnowledgePage existing, KnowledgePage incoming) {
        if (!hasExplicitCategoryMetadata(incoming)) {
            return;
        }

        normalizeCategoryMetadata(incoming);
        existing.setDecompositionCategoryId(incoming.getDecompositionCategoryId());
        existing.setDecompositionCategoryKey(incoming.getDecompositionCategoryKey());
        existing.setArtifactPayloadJson(incoming.getArtifactPayloadJson());
    }

    private boolean hasExplicitSourceMetadata(KnowledgePage page) {
        return page.getSourceFileId() != null
                || page.getSourcePageId() != null
                || page.getSourceFragmentId() != null
                || page.getSourceFragmentType() != null
                || page.getSourcePath() != null
                || page.getSourceOrder() != null
                || page.getSourceContentHash() != null
                || page.getDecompositionRunId() != null
                || page.getTestModelSource() != null;
    }

    private boolean hasExplicitClassificationMetadata(KnowledgePage page) {
        return page.getRequirementType() != null
                || page.getRequirementPriority() != null
                || page.getClassificationConfidence() != null
                || page.getClassificationReason() != null;
    }

    private boolean hasExplicitCategoryMetadata(KnowledgePage page) {
        return page.getDecompositionCategoryId() != null
                || page.getDecompositionCategoryKey() != null
                || page.getArtifactPayloadJson() != null;
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm is not available", e);
        }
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
        if (savedPage.getSourcePageId() != null) {
            metadata.put("source_page_id", savedPage.getSourcePageId().toString());
        }
        if (savedPage.getSourceFragmentId() != null) {
            metadata.put("source_fragment_id", savedPage.getSourceFragmentId());
        }
        if (savedPage.getSourceFragmentType() != null) {
            metadata.put("source_fragment_type", savedPage.getSourceFragmentType());
        }
        if (savedPage.getSourcePath() != null) {
            metadata.put("source_path", savedPage.getSourcePath());
        }
        if (savedPage.getSourceOrder() != null) {
            metadata.put("source_order", savedPage.getSourceOrder());
        }
        if (Boolean.TRUE.equals(savedPage.getTestModelSource())) {
            metadata.put("test_model_source", true);
        }
        if (savedPage.getRequirementType() != null) {
            metadata.put("requirement_type", savedPage.getRequirementType());
        }
        if (savedPage.getRequirementPriority() != null) {
            metadata.put("requirement_priority", savedPage.getRequirementPriority());
        }
        if (savedPage.getClassificationConfidence() != null) {
            metadata.put("classification_confidence", savedPage.getClassificationConfidence());
        }
        if (savedPage.getDecompositionCategoryId() != null) {
            metadata.put("decomposition_category_id", savedPage.getDecompositionCategoryId().toString());
        }
        if (savedPage.getDecompositionCategoryKey() != null) {
            metadata.put("decomposition_category_key", savedPage.getDecompositionCategoryKey());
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

    private String normalizeAllowed(String value, Set<String> allowedValues) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return allowedValues.contains(normalized) ? normalized : null;
    }

    private String normalizeCategoryKey(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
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
