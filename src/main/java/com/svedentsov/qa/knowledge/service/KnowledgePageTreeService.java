package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.domain.KnowledgePageTreeNode;
import com.svedentsov.qa.knowledge.dto.CreatePageTreeNodeRequest;
import com.svedentsov.qa.knowledge.dto.KnowledgePageTreeNodeDto;
import com.svedentsov.qa.knowledge.dto.MovePageTreeNodeRequest;
import com.svedentsov.qa.knowledge.dto.ReorderPageTreeRequest;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class KnowledgePageTreeService {

    public static final String TYPE_PAGE = "PAGE";
    public static final String TYPE_FILE = "FILE";
    public static final String TYPE_FOLDER = "FOLDER";

    private final KnowledgePageTreeNodeRepository treeRepository;
    private final KnowledgePageRepository pageRepository;
    private final FileMetadataRepository fileRepository;
    private final KnowledgeSpaceService spaceService;

    @Transactional
    public Flux<KnowledgePageTreeNodeDto> getTree(UUID spaceId) {
        return syncTree(spaceId)
                .thenMany(loadNodes(spaceId).collectList().flatMapMany(this::toTreeDtos));
    }

    @Transactional
    public Mono<KnowledgePageTreeNodeDto> createNode(CreatePageTreeNodeRequest request) {
        String itemType = normalizeItemType(request.getItemType());
        validateCreateRequest(itemType, request);

        return resolveSpaceId(request.getSpaceId())
                .flatMap(spaceId -> validateParent(spaceId, request.getParentId())
                        .then(resolveSortOrder(spaceId, request.getParentId(), request.getSortOrder()))
                        .flatMap(sortOrder -> treeRepository.save(KnowledgePageTreeNode.builder()
                                .spaceId(spaceId)
                                .parentId(request.getParentId())
                                .itemType(itemType)
                                .itemId(request.getItemId())
                                .title(request.getTitle())
                                .sortOrder(sortOrder)
                                .build())))
                .flatMap(this::toSingleDto);
    }

    @Transactional
    public Mono<Void> moveNode(UUID id, MovePageTreeNodeRequest request) {
        return treeRepository.findById(id)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Tree node not found: " + id)))
                .flatMap(node -> validateParent(node.getSpaceId(), request.getParentId())
                        .then(ensureNoCycle(node.getId(), request.getParentId()))
                        .then(resolveSortOrder(node.getSpaceId(), request.getParentId(), request.getSortOrder()))
                        .flatMap(sortOrder -> request.getParentId() == null
                                ? treeRepository.moveNodeToRoot(id, sortOrder)
                                : treeRepository.moveNode(id, request.getParentId(), sortOrder)))
                .then();
    }

    @Transactional
    public Mono<Void> reorderNodes(ReorderPageTreeRequest request) {
        if (request == null || request.getNodeIds() == null || request.getNodeIds().isEmpty()) {
            return Mono.empty();
        }

        return Flux.fromIterable(request.getNodeIds())
                .index()
                .concatMap(tuple -> treeRepository.updateSortOrder(
                        tuple.getT2(),
                        Math.toIntExact(tuple.getT1() * 10L)))
                .then();
    }

    @Transactional
    public Mono<Void> deleteNode(UUID id) {
        return treeRepository.deleteById(id);
    }

    private Mono<Void> syncTree(UUID spaceId) {
        if (spaceId != null) {
            return Mono.when(
                    syncPageNodes(pageRepository.findBySpaceIdOrderByUpdatedAtDesc(spaceId)),
                    syncFileNodes(fileRepository.findBySpaceIdOrderByCreatedAtDesc(spaceId))
            ).then();
        }

        return Mono.when(
                syncPageNodes(pageRepository.findAllByOrderByUpdatedAtDesc()),
                syncFileNodes(fileRepository.findAllByOrderByCreatedAtDesc())
        ).then();
    }

    private Mono<Void> syncPageNodes(Flux<KnowledgePage> pages) {
        return pages.concatMap(this::syncPageNode)
                .then();
    }

    private Mono<Void> syncPageNode(KnowledgePage page) {
        return resolveSpaceId(page.getSpaceId())
                .flatMap(spaceId -> resolveSourceParentNode(spaceId, page)
                        .flatMap(parent -> parent
                                .map(parentNode -> ensureChildItemNode(
                                        spaceId,
                                        TYPE_PAGE,
                                        page.getId(),
                                        page.getTitle(),
                                        parentNode.getId(),
                                        page.getSourceOrder()))
                                .orElseGet(() -> ensureItemNodeRecord(
                                        spaceId,
                                        TYPE_PAGE,
                                        page.getId(),
                                        page.getTitle())))
                        .then());
    }

    private Mono<Void> syncFileNodes(Flux<FileMetadata> files) {
        return files.concatMap(file -> resolveSpaceId(file.getSpaceId())
                        .flatMap(spaceId -> ensureItemNode(spaceId, TYPE_FILE, file.getId(), file.getFileName())))
                .then();
    }

    private Mono<Void> ensureItemNode(UUID spaceId, String itemType, UUID itemId, String title) {
        return ensureItemNodeRecord(spaceId, itemType, itemId, title).then();
    }

    private Mono<KnowledgePageTreeNode> ensureItemNodeRecord(UUID spaceId, String itemType, UUID itemId, String title) {
        return treeRepository.findBySpaceIdAndItemTypeAndItemId(spaceId, itemType, itemId)
                .switchIfEmpty(resolveSortOrder(spaceId, null, null)
                        .flatMap(sortOrder -> treeRepository.save(KnowledgePageTreeNode.builder()
                                .spaceId(spaceId)
                                .itemType(itemType)
                                .itemId(itemId)
                                .title(title)
                                .sortOrder(sortOrder)
                                .build())));
    }

    private Mono<KnowledgePageTreeNode> ensureChildItemNode(
            UUID spaceId,
            String itemType,
            UUID itemId,
            String title,
            UUID parentId,
            Integer requestedSortOrder) {

        return treeRepository.findBySpaceIdAndItemTypeAndItemId(spaceId, itemType, itemId)
                .flatMap(existing -> {
                    if (Objects.equals(existing.getParentId(), parentId)) {
                        return Mono.just(existing);
                    }
                    return resolveSortOrder(spaceId, parentId, requestedSortOrder)
                            .flatMap(sortOrder -> treeRepository.moveNode(existing.getId(), parentId, sortOrder)
                                    .thenReturn(existing))
                            .map(moved -> {
                                moved.setParentId(parentId);
                                return moved;
                            });
                })
                .switchIfEmpty(resolveSortOrder(spaceId, parentId, requestedSortOrder)
                        .flatMap(sortOrder -> treeRepository.save(KnowledgePageTreeNode.builder()
                                .spaceId(spaceId)
                                .parentId(parentId)
                                .itemType(itemType)
                                .itemId(itemId)
                                .title(title)
                                .sortOrder(sortOrder)
                                .build())));
    }

    private Mono<Optional<KnowledgePageTreeNode>> resolveSourceParentNode(UUID spaceId, KnowledgePage page) {
        if (page.getSourcePageId() != null && !page.getSourcePageId().equals(page.getId())) {
            return pageRepository.findById(page.getSourcePageId())
                    .flatMap(parentPage -> syncPageNode(parentPage)
                            .then(treeRepository.findBySpaceIdAndItemTypeAndItemId(
                                    spaceId,
                                    TYPE_PAGE,
                                    parentPage.getId())))
                    .map(Optional::of)
                    .defaultIfEmpty(Optional.<KnowledgePageTreeNode>empty());
        }

        if (page.getSourceFileId() != null) {
            return fileRepository.findById(page.getSourceFileId())
                    .flatMap(file -> ensureItemNodeRecord(spaceId, TYPE_FILE, file.getId(), file.getFileName()))
                    .map(Optional::of)
                    .defaultIfEmpty(Optional.<KnowledgePageTreeNode>empty());
        }

        return Mono.just(Optional.<KnowledgePageTreeNode>empty());
    }

    private Flux<KnowledgePageTreeNode> loadNodes(UUID spaceId) {
        if (spaceId != null) {
            return treeRepository.findBySpaceIdOrderByParentIdAscSortOrderAscTitleAsc(spaceId);
        }
        return treeRepository.findAllByOrderBySpaceIdAscParentIdAscSortOrderAscTitleAsc();
    }

    private Flux<KnowledgePageTreeNodeDto> toTreeDtos(List<KnowledgePageTreeNode> nodes) {
        if (nodes.isEmpty()) {
            return Flux.empty();
        }

        Set<UUID> pageIds = nodes.stream()
                .filter(node -> TYPE_PAGE.equals(node.getItemType()))
                .map(KnowledgePageTreeNode::getItemId)
                .filter(id -> id != null)
                .collect(Collectors.toSet());
        Set<UUID> fileIds = nodes.stream()
                .filter(node -> TYPE_FILE.equals(node.getItemType()))
                .map(KnowledgePageTreeNode::getItemId)
                .filter(id -> id != null)
                .collect(Collectors.toSet());

        Mono<Map<UUID, KnowledgePage>> pages = pageIds.isEmpty()
                ? Mono.just(Collections.emptyMap())
                : pageRepository.findAllById(pageIds).collectMap(KnowledgePage::getId);
        Mono<Map<UUID, FileMetadata>> files = fileIds.isEmpty()
                ? Mono.just(Collections.emptyMap())
                : fileRepository.findAllById(fileIds).collectMap(FileMetadata::getId);

        return Mono.zip(pages, files)
                .flatMapMany(tuple -> {
                    List<KnowledgePageTreeNode> sortedNodes = nodes.stream()
                            .sorted(treeNodeComparator())
                            .toList();
                    Map<UUID, KnowledgePageTreeNodeDto> dtoById = new LinkedHashMap<>();

                    for (KnowledgePageTreeNode node : sortedNodes) {
                        dtoById.put(node.getId(), toDto(node, tuple.getT1(), tuple.getT2()));
                    }

                    List<KnowledgePageTreeNodeDto> roots = new ArrayList<>();
                    for (KnowledgePageTreeNode node : sortedNodes) {
                        KnowledgePageTreeNodeDto dto = dtoById.get(node.getId());
                        KnowledgePageTreeNodeDto parent = node.getParentId() == null
                                ? null
                                : dtoById.get(node.getParentId());
                        if (parent == null) {
                            roots.add(dto);
                        } else {
                            parent.getChildren().add(dto);
                        }
                    }

                    return Flux.fromIterable(roots);
                });
    }

    private Mono<KnowledgePageTreeNodeDto> toSingleDto(KnowledgePageTreeNode node) {
        Mono<Map<UUID, KnowledgePage>> page = TYPE_PAGE.equals(node.getItemType()) && node.getItemId() != null
                ? pageRepository.findById(node.getItemId())
                        .map(found -> Map.of(found.getId(), found))
                        .defaultIfEmpty(Collections.emptyMap())
                : Mono.just(Collections.emptyMap());
        Mono<Map<UUID, FileMetadata>> file = TYPE_FILE.equals(node.getItemType()) && node.getItemId() != null
                ? fileRepository.findById(node.getItemId())
                        .map(found -> Map.of(found.getId(), found))
                        .defaultIfEmpty(Collections.emptyMap())
                : Mono.just(Collections.emptyMap());

        return Mono.zip(page, file)
                .map(tuple -> toDto(node, tuple.getT1(), tuple.getT2()));
    }

    private KnowledgePageTreeNodeDto toDto(
            KnowledgePageTreeNode node,
            Map<UUID, KnowledgePage> pages,
            Map<UUID, FileMetadata> files
    ) {
        KnowledgePage page = TYPE_PAGE.equals(node.getItemType()) ? pages.get(node.getItemId()) : null;
        FileMetadata file = TYPE_FILE.equals(node.getItemType()) ? files.get(node.getItemId()) : null;

        String title = node.getTitle();
        String status = null;
        String errorMessage = null;
        Long size = 0L;
        UUID sourceFileId = null;
        UUID sourcePageId = null;
        String sourceFragmentType = null;
        Boolean testModelSource = null;
        String requirementType = null;
        String requirementPriority = null;
        Double classificationConfidence = null;

        if (page != null) {
            title = page.getTitle();
            status = page.getStatus();
            errorMessage = page.getErrorMessage();
            size = page.getContent() == null ? 0L : (long) page.getContent().length();
            sourceFileId = page.getSourceFileId();
            sourcePageId = page.getSourcePageId();
            sourceFragmentType = page.getSourceFragmentType();
            testModelSource = page.getTestModelSource();
            requirementType = page.getRequirementType();
            requirementPriority = page.getRequirementPriority();
            classificationConfidence = page.getClassificationConfidence();
        } else if (file != null) {
            title = file.getFileName();
            status = "SUCCESS";
            size = file.getFileSize();
        }

        return KnowledgePageTreeNodeDto.builder()
                .id(node.getId())
                .spaceId(node.getSpaceId())
                .parentId(node.getParentId())
                .itemType(node.getItemType())
                .itemId(node.getItemId())
                .title(title)
                .status(status)
                .errorMessage(errorMessage)
                .sortOrder(node.getSortOrder())
                .size(size)
                .sourceFileId(sourceFileId)
                .sourcePageId(sourcePageId)
                .sourceFragmentType(sourceFragmentType)
                .testModelSource(testModelSource)
                .requirementType(requirementType)
                .requirementPriority(requirementPriority)
                .classificationConfidence(classificationConfidence)
                .createdAt(node.getCreatedAt())
                .updatedAt(node.getUpdatedAt())
                .children(new ArrayList<>())
                .build();
    }

    private Comparator<KnowledgePageTreeNode> treeNodeComparator() {
        return Comparator
                .comparing((KnowledgePageTreeNode node) -> node.getSpaceId() == null ? "" : node.getSpaceId().toString())
                .thenComparing(node -> node.getSortOrder() == null ? Integer.MAX_VALUE : node.getSortOrder())
                .thenComparing(node -> node.getTitle() == null ? "" : node.getTitle(), String.CASE_INSENSITIVE_ORDER);
    }

    private Mono<UUID> resolveSpaceId(UUID requestedSpaceId) {
        if (requestedSpaceId != null) {
            return Mono.just(requestedSpaceId);
        }
        return spaceService.ensureDefaultSpace()
                .map(space -> space.getId());
    }

    private Mono<Integer> resolveSortOrder(UUID spaceId, UUID parentId, Integer requestedSortOrder) {
        if (requestedSortOrder != null) {
            return Mono.just(requestedSortOrder);
        }
        Mono<Integer> maxSortOrder = parentId == null
                ? treeRepository.findMaxRootSortOrder(spaceId)
                : treeRepository.findMaxChildSortOrder(spaceId, parentId);
        return maxSortOrder
                .defaultIfEmpty(-10)
                .map(value -> value + 10);
    }

    private Mono<Void> validateParent(UUID spaceId, UUID parentId) {
        if (parentId == null) {
            return Mono.empty();
        }

        return treeRepository.findById(parentId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Parent tree node not found: " + parentId)))
                .flatMap(parent -> {
                    if (!spaceId.equals(parent.getSpaceId())) {
                        return Mono.error(new IllegalArgumentException("Parent tree node belongs to another space."));
                    }
                    return Mono.empty();
                });
    }

    private Mono<Void> ensureNoCycle(UUID nodeId, UUID parentId) {
        if (parentId == null) {
            return Mono.empty();
        }
        if (nodeId.equals(parentId)) {
            return Mono.error(new IllegalArgumentException("Tree node cannot be moved under itself."));
        }

        return treeRepository.findById(parentId)
                .expand(parent -> parent.getParentId() == null
                        ? Mono.empty()
                        : treeRepository.findById(parent.getParentId()))
                .any(parent -> nodeId.equals(parent.getId()))
                .flatMap(hasCycle -> hasCycle
                        ? Mono.error(new IllegalArgumentException("Tree node cannot be moved under its own descendant."))
                        : Mono.empty());
    }

    private String normalizeItemType(String itemType) {
        if (itemType == null || itemType.isBlank()) {
            return TYPE_FOLDER;
        }
        return itemType.trim().toUpperCase(Locale.ROOT);
    }

    private void validateCreateRequest(String itemType, CreatePageTreeNodeRequest request) {
        if (!Set.of(TYPE_PAGE, TYPE_FILE, TYPE_FOLDER).contains(itemType)) {
            throw new IllegalArgumentException("Unsupported tree item type: " + itemType);
        }
        if (TYPE_FOLDER.equals(itemType)) {
            if (request.getItemId() != null) {
                throw new IllegalArgumentException("Folder tree node cannot reference an item.");
            }
            if (request.getTitle() == null || request.getTitle().isBlank()) {
                throw new IllegalArgumentException("Folder tree node title is required.");
            }
            return;
        }
        if (request.getItemId() == null) {
            throw new IllegalArgumentException("Tree item reference is required for " + itemType + " node.");
        }
    }
}
