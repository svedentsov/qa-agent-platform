package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.web.application.service.FileContentService;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Resolves explicit conversation attachments only after their authoritative ACL checks pass.
 * Returned lists and maps are immutable snapshots suitable for durable USER messages.
 */
@Service
class ConversationAttachmentResolver {

    private final FileMetadataRepository fileMetadataRepository;
    private final FileContentService fileContentService;
    private final KnowledgeBaseService knowledgeBaseService;

    public ConversationAttachmentResolver(
            FileMetadataRepository fileMetadataRepository,
            FileContentService fileContentService,
            KnowledgeBaseService knowledgeBaseService
    ) {
        this.fileMetadataRepository = Objects.requireNonNull(
                fileMetadataRepository,
                "fileMetadataRepository"
        );
        this.fileContentService = Objects.requireNonNull(fileContentService, "fileContentService");
        this.knowledgeBaseService = Objects.requireNonNull(
                knowledgeBaseService,
                "knowledgeBaseService"
        );
    }

    /** Resolves files first and pages second, preserving the existing persisted attachment shape. */
    public Mono<List<Map<String, String>>> resolve(
            List<UUID> fileIds,
            List<UUID> knowledgePageIds
    ) {
        return Mono.zip(resolveFiles(fileIds), resolvePages(knowledgePageIds))
                .map(resolved -> {
                    List<Map<String, String>> attachments = new ArrayList<>(
                            resolved.getT1().size() + resolved.getT2().size()
                    );
                    attachments.addAll(resolved.getT1());
                    attachments.addAll(resolved.getT2());
                    return List.copyOf(attachments);
                });
    }

    public Mono<List<Map<String, String>>> resolveFiles(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Mono.just(List.of());
        }
        List<UUID> requestedIds = Collections.unmodifiableList(new ArrayList<>(ids));
        return Mono.defer(() -> fileContentService.authorizeExplicitFiles(requestedIds))
                .flatMap(authorized -> Flux.fromIterable(authorized.fileIds())
                        .concatMap(fileId -> authorizedMetadata(fileId, authorized.owner()))
                        .map(file -> attachment(
                                file.getId(),
                                file.getFileName(),
                                "FILE"
                        ))
                        .collectList()
                        .map(List::copyOf));
    }

    public Mono<List<Map<String, String>>> resolvePages(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Mono.just(List.of());
        }
        List<UUID> requestedIds = Collections.unmodifiableList(new ArrayList<>(ids));
        return Mono.defer(() -> knowledgeBaseService.authorizeExplicitPages(requestedIds))
                .map(selection -> selection.pages().stream()
                        .map(page -> attachment(page.getId(), page.getTitle(), "KNOWLEDGE"))
                        .toList());
    }

    private Mono<FileMetadata> authorizedMetadata(UUID fileId, String authorizedOwner) {
        return Mono.defer(() -> {
                    Mono<FileMetadata> lookup = fileMetadataRepository.findById(fileId);
                    return lookup == null ? Mono.empty() : lookup;
                })
                .switchIfEmpty(Mono.error(new SourceResolutionException(
                        SourceFailureCode.SOURCE_NOT_FOUND,
                        fileId
                )))
                .onErrorMap(
                        error -> !(error instanceof SourceResolutionException),
                        error -> new SourceResolutionException(
                                SourceFailureCode.SOURCE_NOT_READY,
                                fileId,
                                error
                        )
                )
                .flatMap(file -> Objects.equals(authorizedOwner, file.getUserName())
                        ? Mono.just(file)
                        : Mono.error(new SourceResolutionException(
                                SourceFailureCode.SOURCE_FORBIDDEN,
                                file.getId()
                        )));
    }

    private static Map<String, String> attachment(UUID id, String name, String type) {
        return Map.of(
                "id", id.toString(),
                "name", name,
                "type", type
        );
    }
}
