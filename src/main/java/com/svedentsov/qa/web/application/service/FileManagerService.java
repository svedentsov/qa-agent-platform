package com.svedentsov.qa.web.application.service;

import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageTreeNodeRepository;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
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
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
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
    private final IndexingPipelineService indexingPipelineService;
    private final DatabaseClient databaseClient;
    private final ContentExtractionService contentExtractionService;
    private final KnowledgeBaseService knowledgeBaseService;
    private final KnowledgePageRepository knowledgePageRepository;
    private final KnowledgePageTreeNodeRepository treeNodeRepository;
    private final SecurityContextAccessor securityContextAccessor;

    private Path rootLocation;
    private static final Set<String> ALLOWED_SORT_COLUMNS =
            Set.of("id", "file_name", "file_size", "created_at", "updated_at");

    @PostConstruct
    public void init() {
        try {
            rootLocation = Paths.get(properties.getUploadDir()).toAbsolutePath().normalize();
            Files.createDirectories(rootLocation);
            log.info("Директория для хранения файлов инициализирована: {}", rootLocation);
        } catch (IOException e) {
            log.error("Не удалось инициализировать директорию для хранения файлов: {}", properties.getUploadDir(), e);
            throw new RuntimeException("Could not initialize file storage location", e);
        }
    }

    @Transactional
    public Mono<FileMetadata> uploadFile(FilePart filePart) {
        return uploadFile(filePart, null);
    }

    @Transactional
    public Mono<FileMetadata> uploadFile(FilePart filePart, UUID spaceId) {
        String originalFilename = filePart.filename();
        validateFile(filePart);

        return securityContextAccessor.getCurrentUsername()
                .flatMap(username -> fileMetadataRepository.findByUserNameAndFileName(username, originalFilename)
                .flatMap(existingMetadata -> {
                    log.info("Обнаружен существующий файл '{}'. Выполняется обновление.", originalFilename);
                    if (spaceId != null) {
                        existingMetadata.setSpaceId(spaceId);
                    }
                    return updateExistingFile(filePart, existingMetadata);
                })
                .switchIfEmpty(Mono.defer(() -> {
                    log.info("Файл '{}' не найден. Выполняется создание нового файла.", originalFilename);
                    return createNewFile(filePart, username, originalFilename, spaceId);
                })));
    }

    private Mono<FileMetadata> updateExistingFile(FilePart filePart, FileMetadata metadata) {
        Path destinationFile = Paths.get(metadata.getFilePath());
        return saveFileAndSyncKnowledgePage(filePart, destinationFile, metadata);
    }

    private Mono<FileMetadata> createNewFile(FilePart filePart, String username, String originalFilename, UUID spaceId) {
        String storedFileName = UUID.randomUUID() + "-" + originalFilename;
        Path destinationFile = this.rootLocation.resolve(storedFileName).normalize();
        FileMetadata metadata = FileMetadata.builder()
                .userName(username)
                .fileName(originalFilename)
                .filePath(destinationFile.toString())
                .mimeType(filePart.headers().getContentType().toString())
                .spaceId(spaceId)
                .build();
        return saveFileAndSyncKnowledgePage(filePart, destinationFile, metadata);
    }

    private Mono<FileMetadata> saveFileAndSyncKnowledgePage(FilePart filePart, Path destination, FileMetadata metadata) {
        return filePart.transferTo(destination)
                .then(Mono.fromCallable(() -> contentExtractionService.extractContent(destination, metadata.getMimeType()))
                        .subscribeOn(Schedulers.boundedElastic())
                )
                .flatMap(fileContent -> {
                    try {
                        metadata.setFileSize(Files.size(destination));
                    } catch (IOException e) {
                        log.warn("Не удалось получить размер файла", e);
                        metadata.setFileSize(0L);
                    }

                    boolean existingFile = metadata.getId() != null;
                    return fileMetadataRepository.save(metadata)
                            .flatMap(savedMetadata -> {
                                Mono<Void> legacyCleanup = existingFile
                                        ? removeLegacyFileIndex(savedMetadata)
                                        : Mono.empty();
                                return legacyCleanup
                                        .then(upsertKnowledgePageFromFile(savedMetadata, fileContent))
                                        .thenReturn(savedMetadata);
                            })
                            .doOnSuccess(savedMetadata ->
                                    log.info("Файл {} сохранен. Страница базы знаний ожидает ручной индексации.", savedMetadata.getFileName()));
                });
    }

    private Mono<Void> removeLegacyFileIndex(FileMetadata metadata) {
        if (metadata.getId() == null) {
            return Mono.empty();
        }

        String documentId = metadata.getId().toString();
        return indexingPipelineService.delete(List.of(documentId))
                .doOnNext(deleted -> {
                    if (deleted > 0) {
                        log.info("Удалено {} устаревших файловых чанков для documentId={}", deleted, documentId);
                    }
                })
                .onErrorResume(error -> {
                    log.warn("Не удалось удалить устаревший файловый индекс для {}", metadata.getFileName(), error);
                    return Mono.empty();
                })
                .then();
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
                            .flatMap(metadata -> Mono.fromRunnable(() -> {
                                try {
                                    Files.deleteIfExists(Paths.get(metadata.getFilePath()));
                                } catch (IOException e) {
                                    throw new ProcessingException("Ошибка удаления файла с диска", e);
                                }
                            }).subscribeOn(Schedulers.boundedElastic()).then());

                    List<String> documentIds = metadataList.stream().map(m -> m.getId().toString()).toList();
                    Mono<Long> deleteFromVectorStoreMono = indexingPipelineService.delete(documentIds);

                    Mono<Void> deleteKnowledgePagesMono = Flux.fromIterable(fileIds)
                            .flatMap(this::deleteKnowledgePagesForFile)
                            .then();
                    Mono<Void> deleteFromDbMono = deleteKnowledgePagesMono
                            .then(fileMetadataRepository.deleteAllByIdIn(fileIds));
                    Mono<Void> deleteFromTreeMono = Flux.fromIterable(fileIds)
                            .flatMap(fileId -> treeNodeRepository.deleteByItemTypeAndItemId("FILE", fileId))
                            .then();

                    return Mono.when(deleteFromDiskFlux, deleteFromVectorStoreMono, deleteFromDbMono, deleteFromTreeMono).then();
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
                    return Mono.fromCallable(() -> {
                        Path filePath = Path.of(metadata.getFilePath());
                        Files.writeString(filePath, content);
                        long newSize = Files.size(filePath);
                        metadata.setFileSize(newSize);
                        metadata.setUpdatedAt(OffsetDateTime.now());
                        return metadata;
                    }).subscribeOn(Schedulers.boundedElastic());
                })
                .flatMap(fileMetadataRepository::save)
                .flatMap(updatedMetadata -> removeLegacyFileIndex(updatedMetadata)
                        .then(upsertKnowledgePageFromFile(updatedMetadata, content))
                        .thenReturn(updatedMetadata))
                .doOnSuccess(updatedMetadata ->
                        log.info("Файл {} обновлен. Страница базы знаний ожидает ручной переиндексации.", updatedMetadata.getFileName()));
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
                                return removeLegacyFileIndex(metadata)
                                        .then(upsertKnowledgePageFromFile(metadata, content))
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
        return fileMetadataRepository.findByProjectId(projectId);
    }

    private Mono<String> loadFileContent(FileMetadata metadata) {
        return extractContentFromDisk(metadata)
                .onErrorResume(error -> isMissingFileError(error)
                        ? loadCachedKnowledgePageContent(metadata, error)
                        : Mono.error(error));
    }

    private Mono<String> extractContentFromDisk(FileMetadata metadata) {
        return Mono.fromCallable(() ->
                        contentExtractionService.extractContent(Path.of(metadata.getFilePath()), metadata.getMimeType())
                )
                .subscribeOn(Schedulers.boundedElastic());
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

    private void validateMimeType(String mimeType) {
        if (mimeType == null || mimeType.isBlank() || !properties.getAllowedMimeTypes().contains(mimeType)) {
            throw new IllegalArgumentException("Unsupported file type: " + mimeType);
        }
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
}
