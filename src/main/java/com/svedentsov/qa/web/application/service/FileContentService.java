package com.svedentsov.qa.web.application.service;

import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.assistant.contract.AssistantSourceFailureCode;
import com.svedentsov.qa.assistant.contract.AssistantSourceFailureFactory;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.source.FileReadGrantAuthorizer;
import com.svedentsov.qa.web.application.storage.ArtifactStorage;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@Slf4j
public class FileContentService {

    private final FileMetadataRepository fileMetadataRepository;
    private final SecurityContextAccessor securityContextAccessor;
    private final ContentExtractionService contentExtractionService;
    private final ArtifactStorage artifactStorage;
    private final AssistantSourceFailureFactory sourceFailures;
    private final FileReadGrantAuthorizer fileReadGrantAuthorizer;

    @Autowired
    public FileContentService(
            FileMetadataRepository fileMetadataRepository,
            SecurityContextAccessor securityContextAccessor,
            ContentExtractionService contentExtractionService,
            ArtifactStorage artifactStorage,
            AssistantSourceFailureFactory sourceFailures,
            FileReadGrantAuthorizer fileReadGrantAuthorizer
    ) {
        this.fileMetadataRepository = fileMetadataRepository;
        this.securityContextAccessor = securityContextAccessor;
        this.contentExtractionService = contentExtractionService;
        this.artifactStorage = artifactStorage;
        this.sourceFailures = sourceFailures;
        this.fileReadGrantAuthorizer = fileReadGrantAuthorizer;
    }

    /** Compatibility constructor for focused tests and non-Spring embedding. */
    public FileContentService(
            FileMetadataRepository fileMetadataRepository,
            SecurityContextAccessor securityContextAccessor,
            ContentExtractionService contentExtractionService,
            ArtifactStorage artifactStorage,
            AssistantSourceFailureFactory sourceFailures
    ) {
        this(
                fileMetadataRepository,
                securityContextAccessor,
                contentExtractionService,
                artifactStorage,
                sourceFailures,
                null
        );
    }

    /** Compatibility constructor for focused tests and non-Spring embedding. */
    public FileContentService(
            FileMetadataRepository fileMetadataRepository,
            SecurityContextAccessor securityContextAccessor,
            ContentExtractionService contentExtractionService,
            ArtifactStorage artifactStorage
    ) {
        this(
                fileMetadataRepository,
                securityContextAccessor,
                contentExtractionService,
                artifactStorage,
                AssistantSourceFailureFactory.standalone(),
                null
        );
    }

    /**
     * Resolves and authorizes every selected file before an indexed or raw-content read starts.
     * The returned ids retain the exact request order.
     */
    public Mono<AuthorizedFiles> authorizeExplicitFiles(List<UUID> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) {
            return Mono.just(new AuthorizedFiles(null, List.of()));
        }
        return resolveAuthorizedFiles(fileIds)
                .map(resolved -> new AuthorizedFiles(
                        resolved.owner(),
                        resolved.files().stream().map(FileMetadata::getId).toList()
                ));
    }

    public Flux<Document> getDocuments(List<UUID> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) {
            return Flux.empty();
        }
        return resolveAuthorizedFiles(fileIds)
                .flatMapMany(resolved -> Flux.fromIterable(resolved.files())
                        .concatMap(this::readDocument));
    }

    private Mono<ResolvedFiles> resolveAuthorizedFiles(List<UUID> fileIds) {
        List<UUID> requestedIds = new ArrayList<>(fileIds);
        if (requestedIds.stream().anyMatch(Objects::isNull)) {
            return Mono.error(sourceFailures.failure(AssistantSourceFailureCode.SOURCE_NOT_FOUND, null));
        }

        return currentAccess()
                .flatMap(access -> Flux.fromIterable(requestedIds)
                        .concatMap(fileId -> authorizedMetadata(fileId, access))
                        .collectList()
                        .map(files -> new ResolvedFiles(access.username(), files)));
    }

    private Mono<FileAccess> currentAccess() {
        Mono<String> username = Mono.defer(() -> {
            Mono<String> current = securityContextAccessor.getCurrentUsername();
            return current == null ? Mono.empty() : current;
        }).filter(value -> !value.isBlank()).map(String::trim);
        return username.flatMap(currentUsername -> Mono.defer(() -> {
                    Mono<String> current = securityContextAccessor.getCurrentUserId();
                    return current == null ? Mono.empty() : current;
                })
                .filter(value -> !value.isBlank())
                .map(String::trim)
                .defaultIfEmpty(currentUsername)
                .map(userId -> new FileAccess(currentUsername, userId)))
                .switchIfEmpty(Mono.error(sourceFailures.failure(AssistantSourceFailureCode.SOURCE_FORBIDDEN, null)))
                .onErrorMap(error -> !sourceFailures.isSourceFailure(error),
                        error -> sourceFailures.failure(AssistantSourceFailureCode.SOURCE_FORBIDDEN, null, error));
    }

    private Mono<FileMetadata> authorizedMetadata(UUID fileId, FileAccess access) {
        return Mono.defer(() -> {
                    Mono<FileMetadata> lookup = fileMetadataRepository.findById(fileId);
                    return lookup == null ? Mono.empty() : lookup;
                })
                .switchIfEmpty(Mono.error(sourceFailures.failure(AssistantSourceFailureCode.SOURCE_NOT_FOUND, fileId)))
                .flatMap(metadata -> {
                    if (Objects.equals(access.username(), metadata.getUserName())) {
                        return Mono.just(metadata);
                    }
                    Mono<Boolean> granted = fileReadGrantAuthorizer == null
                            ? Mono.just(false)
                            : fileReadGrantAuthorizer.canReadFile(fileId, access.userId());
                    return granted.filter(Boolean::booleanValue)
                            .map(ignored -> metadata)
                            .switchIfEmpty(Mono.error(sourceFailures.failure(
                                    AssistantSourceFailureCode.SOURCE_FORBIDDEN,
                                    fileId
                            )));
                })
                .onErrorMap(error -> !sourceFailures.isSourceFailure(error),
                        error -> sourceFailures.failure(AssistantSourceFailureCode.SOURCE_NOT_READY, fileId, error));
    }

    private Mono<Document> readDocument(FileMetadata metadata) {
        UUID fileId = metadata.getId();
        return Mono.defer(() -> artifactStorage.read(
                        metadata.getFilePath(),
                        path -> {
                            try {
                                return contentExtractionService.extractContent(path, metadata.getMimeType());
                            } catch (RuntimeException error) {
                                log.error("Failed to read selected file {}", path.getFileName(), error);
                                throw error;
                            }
                        }
                ))
                .switchIfEmpty(Mono.error(sourceFailures.failure(AssistantSourceFailureCode.EXTRACTION_FAILED, fileId)))
                .map(content -> {
                    Map<String, Object> documentMetadata = Map.of(
                            "source", metadata.getFileName(),
                            "file_name", metadata.getFileName(),
                            "file_id", fileId.toString(),
                            "source_file_id", fileId.toString(),
                            "chunkId", "file-" + fileId,
                            "doc_type", "user_file",
                            "file_size", metadata.getFileSize() == null ? 0L : metadata.getFileSize(),
                            "content_chars", content.length()
                    );
                    return new Document(content, documentMetadata);
                })
                .onErrorMap(error -> !sourceFailures.isSourceFailure(error),
                        error -> sourceFailures.failure(AssistantSourceFailureCode.EXTRACTION_FAILED, fileId, error));
    }

    public record AuthorizedFiles(String owner, List<UUID> fileIds) {
        public AuthorizedFiles {
            owner = owner == null || owner.isBlank() ? null : owner.trim();
            fileIds = List.copyOf(fileIds == null ? List.of() : fileIds);
        }
    }

    private record ResolvedFiles(String owner, List<FileMetadata> files) {
        private ResolvedFiles {
            files = List.copyOf(files);
        }
    }

    private record FileAccess(String username, String userId) {
    }
}
