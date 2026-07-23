package com.svedentsov.qa.web.application.service;

import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.assistant.contract.AssistantFileSourceRegistration;
import com.svedentsov.qa.assistant.contract.AssistantSourceAccessContext;
import com.svedentsov.qa.assistant.contract.AssistantSourceRegistryPort;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.application.storage.ArtifactStorage;
import com.svedentsov.qa.web.application.storage.ArtifactWriteResult;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.adapter.JdkFlowAdapter;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class FileManagerService {

    private final FileMetadataRepository fileMetadataRepository;
    private final FileManagerProperties properties;
    private final DatabaseClient databaseClient;
    private final ContentExtractionService contentExtractionService;
    private final KnowledgeBaseService knowledgeBaseService;
    private final KnowledgePageRepository knowledgePageRepository;
    private final KnowledgePageTreeNodeRepository treeNodeRepository;
    private final SecurityContextAccessor securityContextAccessor;
    private final ArtifactStorage artifactStorage;
    private final AssistantSourceRegistryPort sourceRegistry;

    private static final Set<String> ALLOWED_SORT_COLUMNS =
            Set.of("id", "file_name", "file_size", "created_at", "updated_at");

    @PostConstruct
    public void init() {
        artifactStorage.initialize();
    }

    @Transactional
    public Mono<FileMetadata> uploadFile(FilePart filePart) {
        return uploadFile(filePart, null);
    }

    @Transactional
    public Mono<FileMetadata> uploadFile(FilePart filePart, UUID spaceId) {
        String originalFilename = validateOriginalFilename(filePart.filename());
        validateFile(filePart);

        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> createNewFile(filePart, username, originalFilename, spaceId));
    }

    private Mono<FileMetadata> createNewFile(FilePart filePart, String username, String originalFilename, UUID spaceId) {
        String storageLocation = allocateStorageLocation(originalFilename);
        FileMetadata metadata = FileMetadata.builder()
                .userName(username)
                .fileName(originalFilename)
                .filePath(storageLocation)
                .mimeType(filePart.headers().getContentType().toString())
                .spaceId(spaceId)
                .build();
        return saveFileAndSyncKnowledgePage(filePart, storageLocation, metadata);
    }

    private Mono<FileMetadata> saveFileAndSyncKnowledgePage(
            FilePart filePart,
            String storageLocation,
            FileMetadata metadata
    ) {
        String previousPath = metadata.getFilePath();
        Long previousSize = metadata.getFileSize();
        OffsetDateTime previousUpdatedAt = metadata.getUpdatedAt();

        return artifactStorage.create(storageLocation, filePart.content(), properties.getMaxFileSizeBytes())
                .flatMap(writeResult -> artifactStorage.read(
                                writeResult.storageLocation(),
                                path -> contentExtractionService.extractContent(path, metadata.getMimeType())
                        )
                        .map(fileContent -> new StoredFile(writeResult, fileContent)))
                .flatMap(storedFile -> persistStagedArtifact(
                        metadata,
                        storedFile.writeResult(),
                        storedFile.extractedContent()
                ))
                .doOnError(error -> log.error("Не удалось сохранить и зарегистрировать файл {}", metadata.getFileName(), error))
                .onErrorResume(error -> rollbackStagedArtifact(
                        storageLocation,
                        metadata,
                        previousPath,
                        previousSize,
                        previousUpdatedAt,
                        error
                ));
    }

    private Mono<KnowledgePage> upsertKnowledgePageFromFile(FileMetadata metadata, String fileContent) {
        return knowledgePageRepository.findBySourceFileId(metadata.getId())
                .map(existingPage -> {
                    existingPage.setTitle(metadata.getFileName());
                    existingPage.setContent(fileContent);
                    existingPage.setSourceFileId(metadata.getId());
                    existingPage.setSpaceId(metadata.getSpaceId());
                    return existingPage;
                })
                .switchIfEmpty(Mono.fromSupplier(() -> KnowledgePage.builder()
                        .title(metadata.getFileName())
                        .content(fileContent)
                        .sourceFileId(metadata.getId())
                        .spaceId(metadata.getSpaceId())
                        .changeDescription("Imported from file " + metadata.getFileName())
                        .build()))
                .flatMap(knowledgeBaseService::savePage)
                .doOnSuccess(page -> log.info("Создана/обновлена страница базы знаний {} для файла {}", page.getId(), metadata.getFileName()));
    }

    @Transactional(readOnly = true)
    public Mono<Page<FileMetadata>> getFilesForUser(Pageable pageable, String query) {
        String sortProperty = pageable.getSort().get()
                .map(org.springframework.data.domain.Sort.Order::getProperty)
                .findFirst()
                .orElse("createdAt");

        String safeSortProperty = ALLOWED_SORT_COLUMNS.contains(sortProperty) ? sortProperty : "created_at";
        String dbSortColumn = toSnakeCase(safeSortProperty);

        String sortDirection = pageable.getSort().get()
                .map(o -> o.getDirection().name())
                .findFirst()
                .orElse("DESC");

        String sql = String.format(
                "SELECT * FROM file_metadata WHERE user_name = :userName AND file_name ILIKE :query ORDER BY %s %s LIMIT :size OFFSET :offset",
                dbSortColumn, sortDirection
        );

        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> {
                    Flux<FileMetadata> filesFlux = databaseClient.sql(sql)
                .bind("userName", username)
                .bind("query", "%" + query + "%")
                .bind("size", pageable.getPageSize())
                .bind("offset", pageable.getOffset())
                .map(row -> FileMetadata.builder()
                        .id(row.get("id", UUID.class))
                        .userName(row.get("user_name", String.class))
                        .fileName(row.get("file_name", String.class))
                        .filePath(row.get("file_path", String.class))
                        .mimeType(row.get("mime_type", String.class))
                        .fileSize(row.get("file_size", Long.class))
                        .createdAt(row.get("created_at", OffsetDateTime.class))
                        .updatedAt(row.get("updated_at", OffsetDateTime.class))
                        .projectId(row.get("project_id", UUID.class))
                        .spaceId(row.get("space_id", UUID.class))
                        .build())
                            .all();

                    Mono<Long> countMono = fileMetadataRepository.countByUserNameWithFilter(username, "%" + query + "%");

                    return Mono.zip(filesFlux.collectList(), countMono)
                            .map(tuple -> new PageImpl<>(tuple.getT1(), pageable, tuple.getT2()));
                });
    }

    @Transactional
    public Mono<Void> deleteFiles(List<UUID> fileIds) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> fileMetadataRepository.findAllById(fileIds)
                .collectList()
                .flatMap(metadataList -> {
                    if (metadataList.stream().anyMatch(meta -> !meta.getUserName().equals(username))) {
                        return Mono.error(new AccessDeniedException("Доступ запрещен."));
                    }

                    Flux<Void> deleteFromDiskFlux = Flux.fromIterable(metadataList)
                            .flatMap(metadata -> artifactStorage.delete(metadata.getFilePath())
                                    .onErrorMap(error -> error instanceof IllegalArgumentException
                                            ? error
                                            : new ProcessingException("Ошибка удаления файла с диска", error)));

                    Mono<Void> deleteKnowledgePagesMono = Flux.fromIterable(fileIds)
                            .flatMap(this::deleteKnowledgePagesForFile)
                            .then();
                    AssistantSourceAccessContext sourceAccess = new AssistantSourceAccessContext(
                            username,
                            username,
                            List.of(),
                            List.of()
                    );
                    Mono<Void> retireSourcesMono = Flux.fromIterable(fileIds)
                            .concatMap(fileId -> JdkFlowAdapter.flowPublisherToFlux(
                                            sourceRegistry.retireFile(fileId, sourceAccess))
                                    .then())
                            .then();
                    Mono<Void> deleteFromDbMono = retireSourcesMono
                            .then(deleteKnowledgePagesMono)
                            .then(fileMetadataRepository.deleteAllByIdIn(fileIds));
                    Mono<Void> deleteFromTreeMono = Flux.fromIterable(fileIds)
                            .flatMap(fileId -> treeNodeRepository.deleteByItemTypeAndItemId("FILE", fileId))
                            .then();

                    return Mono.when(deleteFromDiskFlux, deleteFromDbMono, deleteFromTreeMono).then();
                }));
    }

    @Transactional(readOnly = true)
    public Mono<String> getFileContent(UUID fileId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> fileMetadataRepository.findById(fileId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Файл с ID " + fileId + " не найден.")))
                .flatMap(metadata -> {
                    if (!metadata.getUserName().equals(username)) {
                        return Mono.error(new AccessDeniedException("Доступ запрещен."));
                    }
                    return loadFileContent(metadata);
                }));
    }

    @Transactional
    public Mono<FileMetadata> updateFileContent(UUID fileId, String content) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> {
                    return fileMetadataRepository.findById(fileId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Файл с ID " + fileId + " не найден.")))
                .flatMap(metadata -> {
                    if (!metadata.getUserName().equals(username)) {
                        return Mono.error(new AccessDeniedException("Доступ запрещен."));
                    }
                    String previousPath = metadata.getFilePath();
                    Long previousSize = metadata.getFileSize();
                    OffsetDateTime previousUpdatedAt = metadata.getUpdatedAt();
                    String stagedLocation = allocateStorageLocation(metadata.getFileName());
                    return artifactStorage.createUtf8(
                                    stagedLocation,
                                    content,
                                    properties.getMaxFileSizeBytes()
                            )
                            .flatMap(writeResult -> persistStagedArtifact(
                                    metadata,
                                    writeResult,
                                    content
                            ))
                            .onErrorResume(error -> rollbackStagedArtifact(
                                    stagedLocation,
                                    metadata,
                                    previousPath,
                                    previousSize,
                                    previousUpdatedAt,
                                    error
                            ));
                });
        });
    }

    @Transactional
    public Mono<FileMetadata> updateFileSpace(UUID fileId, UUID spaceId) {
        return loadOwnedFile(fileId)
                .flatMap(metadata -> {
                    metadata.setSpaceId(spaceId);
                    metadata.setUpdatedAt(OffsetDateTime.now());
                    return fileMetadataRepository.save(metadata);
                })
                .flatMap(savedMetadata -> updateKnowledgePagesForFileSpace(fileId, spaceId)
                        .then(deleteTreeNodesForFileAndPages(fileId))
                        .thenReturn(savedMetadata));
    }

    @Transactional
    public Mono<FileMetadata> updateFileMimeType(UUID fileId, String mimeType) {
        validateMimeType(mimeType);
        return loadOwnedFile(fileId)
                .flatMap(metadata -> {
                    metadata.setMimeType(mimeType);
                    metadata.setUpdatedAt(OffsetDateTime.now());
                    return fileMetadataRepository.save(metadata);
                });
    }

    @Transactional
    public Mono<Void> reindexFile(UUID fileId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> {
                    return fileMetadataRepository.findById(fileId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Файл с ID " + fileId + " не найден.")))
                .flatMap(metadata -> {
                    if (!metadata.getUserName().equals(username)) {
                        return Mono.error(new AccessDeniedException("Доступ запрещен."));
                    }
                    return loadFileContent(metadata)
                            .flatMap(content -> {
                                log.info("Файл {} отправлен на переиндексацию через страницу базы знаний...", metadata.getFileName());
                                return upsertKnowledgePageFromFile(metadata, content)
                                        .flatMap(page -> knowledgeBaseService.reindexPages(List.of(page.getId())).then());
                            });
                })
                .then();
                })
                .then();
    }

    @Transactional
    public Mono<FileMetadata> linkFileToProject(UUID fileId, UUID projectId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> {
                    return fileMetadataRepository.findById(fileId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Файл с ID " + fileId + " не найден.")))
                .flatMap(metadata -> {
                    if (!metadata.getUserName().equals(username)) {
                        return Mono.error(new AccessDeniedException("Доступ запрещен."));
                    }
                    metadata.setProjectId(projectId);
                    log.info("Файл {} привязан к проекту {}", metadata.getFileName(), projectId);
                    return fileMetadataRepository.save(metadata);
                });
                });
    }

    @Transactional(readOnly = true)
    public Flux<FileMetadata> getFilesByProject(UUID projectId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMapMany(username -> fileMetadataRepository.findByProjectId(projectId)
                        .filter(metadata -> username.equals(metadata.getUserName())));
    }

    private Mono<String> loadFileContent(FileMetadata metadata) {
        return artifactStorage.read(
                        metadata.getFilePath(),
                        filePath -> contentExtractionService.extractContent(filePath, metadata.getMimeType())
                )
                .onErrorResume(error -> isMissingFileError(error)
                        ? loadCachedKnowledgePageContent(metadata, error)
                        : Mono.error(error));
    }

    private Mono<String> loadCachedKnowledgePageContent(FileMetadata metadata, Throwable originalError) {
        if (metadata.getId() == null) {
            return Mono.error(originalError);
        }

        return knowledgePageRepository.findBySourceFileId(metadata.getId())
                .flatMap(page -> Mono.justOrEmpty(page.getContent()))
                .doOnNext(content -> log.warn(
                        "File {} is missing on disk, using cached knowledge page content",
                        metadata.getFileName()
                ))
                .switchIfEmpty(Mono.error(originalError));
    }

    private boolean isMissingFileError(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof java.nio.file.NoSuchFileException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private Mono<FileMetadata> loadOwnedFile(UUID fileId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> fileMetadataRepository.findById(fileId)
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("File not found: " + fileId)))
                        .flatMap(metadata -> {
                            if (!metadata.getUserName().equals(username)) {
                                return Mono.error(new AccessDeniedException("Access denied."));
                            }
                            return Mono.just(metadata);
                        }));
    }

    private Mono<Void> updateKnowledgePagesForFileSpace(UUID fileId, UUID spaceId) {
        return knowledgePageRepository.findAllBySourceFileId(fileId)
                .flatMap(page -> {
                    page.setSpaceId(spaceId);
                    return knowledgePageRepository.save(page);
                })
                .then();
    }

    private Mono<Void> deleteTreeNodesForFileAndPages(UUID fileId) {
        Mono<Integer> deleteFileNode = treeNodeRepository.deleteByItemTypeAndItemId("FILE", fileId);
        Mono<Void> deletePageNodes = knowledgePageRepository.findAllBySourceFileId(fileId)
                .flatMap(page -> treeNodeRepository.deleteByItemTypeAndItemId("PAGE", page.getId()))
                .then();
        return deleteFileNode.then(deletePageNodes);
    }

    private void validateFile(FilePart filePart) {
        String mimeType = filePart.headers().getContentType() != null ? filePart.headers().getContentType().toString() : "";
        if (!properties.getAllowedMimeTypes().contains(mimeType)) {
            throw new IllegalArgumentException("Недопустимый тип файла: " + mimeType);
        }
    }

    private String validateOriginalFilename(String filename) {
        String normalized = filename == null ? "" : filename.trim();
        if (normalized.isBlank()
                || normalized.contains("/")
                || normalized.contains("\\")
                || normalized.contains("\0")) {
            throw new IllegalArgumentException("Небезопасное имя файла: " + filename);
        }
        return normalized;
    }

    private void validateMimeType(String mimeType) {
        if (mimeType == null || mimeType.isBlank() || !properties.getAllowedMimeTypes().contains(mimeType)) {
            throw new IllegalArgumentException("Неподдерживаемый тип файла: " + mimeType);
        }
    }

    private String allocateStorageLocation(String originalFilename) {
        String storedFileName = UUID.randomUUID() + "-" + validateOriginalFilename(originalFilename);
        return artifactStorage.allocate(storedFileName);
    }

    private Mono<FileMetadata> persistStagedArtifact(
            FileMetadata metadata,
            ArtifactWriteResult writeResult,
            String extractedContent
    ) {
        metadata.setFilePath(writeResult.storageLocation());
        metadata.setFileSize(writeResult.byteSize());
        metadata.setUpdatedAt(OffsetDateTime.now());

        // Do not delete the previous locator in this reactive transaction. Spring commits only
        // after the returned publisher completes; deleting it here would lose the last good raw
        // artifact if the database commit failed. A later durable GC/outbox flow may remove it.
        return fileMetadataRepository.save(metadata)
                .flatMap(savedMetadata -> upsertKnowledgePageFromFile(savedMetadata, extractedContent)
                        .flatMap(page -> JdkFlowAdapter.flowPublisherToFlux(
                                        sourceRegistry.register(new AssistantFileSourceRegistration(
                                        savedMetadata.getId(),
                                        page.getId(),
                                        savedMetadata.getUserName(),
                                        savedMetadata.getFileName(),
                                        savedMetadata.getMimeType(),
                                        savedMetadata.getProjectId(),
                                        savedMetadata.getSpaceId(),
                                        writeResult.storageUri(),
                                        writeResult.byteSize(),
                                        writeResult.sha256(),
                                        savedMetadata.getUpdatedAt().toInstant()
                                )))
                                .then(Mono.just(savedMetadata))))
                .doOnSuccess(savedMetadata ->
                        log.info("Файл {} сохранен. Страница базы знаний ожидает ручной переиндексации.", savedMetadata.getFileName()));
    }

    private <T> Mono<T> rollbackStagedArtifact(
            String stagedLocation,
            FileMetadata metadata,
            String previousPath,
            Long previousSize,
            OffsetDateTime previousUpdatedAt,
            Throwable originalError
    ) {
        metadata.setFilePath(previousPath);
        metadata.setFileSize(previousSize);
        metadata.setUpdatedAt(previousUpdatedAt);
        return artifactStorage.delete(stagedLocation)
                .onErrorResume(cleanupError -> {
                    originalError.addSuppressed(cleanupError);
                    log.warn("Не удалось удалить staged artifact после ошибки обновления", cleanupError);
                    return Mono.empty();
                })
                .then(Mono.error(originalError));
    }

    private Mono<Void> deleteKnowledgePagesForFile(UUID fileId) {
        return knowledgePageRepository.findAllBySourceFileId(fileId)
                .map(KnowledgePage::getId)
                .collectList()
                .flatMapMany(Flux::fromIterable)
                .flatMap(knowledgeBaseService::deletePage)
                .then();
    }

    private String toSnakeCase(String camelCase) {
        if (camelCase == null) return null;
        return camelCase.replaceAll("([a-z])([A-Z]+)", "$1_$2").toLowerCase();
    }

    private record StoredFile(ArtifactWriteResult writeResult, String extractedContent) {
    }
}
