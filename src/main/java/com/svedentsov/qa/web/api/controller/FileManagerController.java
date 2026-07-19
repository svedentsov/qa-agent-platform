package com.svedentsov.qa.web.api.controller;

import com.svedentsov.qa.web.api.dto.UpdateFileMimeTypeRequest;
import com.svedentsov.qa.web.api.dto.UpdateFileSpaceRequest;
import com.svedentsov.qa.web.api.dto.FileResponse;
import com.svedentsov.qa.web.api.dto.FileResponseAssembler;
import com.svedentsov.qa.web.application.service.FileManagerService;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/files")
@RequiredArgsConstructor
@Tag(name = "File Manager API", description = "API для загрузки и управления файлами")
public class FileManagerController {

    private final FileManagerService fileManagerService;
    private final FileResponseAssembler fileResponseAssembler;
    @GetMapping
    @Operation(summary = "Получить список файлов с пагинацией, сортировкой и поиском")
    public Mono<Page<FileResponse>> listFiles(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sort,
            @RequestParam(defaultValue = "DESC") Sort.Direction direction,
            @RequestParam(defaultValue = "") String query
    ) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(direction, sort));
        return fileManagerService.getFilesForUser(pageable, query)
                .flatMap(files -> mapPage(files, pageable));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Загрузить новый файл")
    public Mono<ResponseEntity<FileResponse>> uploadFile(
            @RequestPart("file") Mono<FilePart> filePart,
            @RequestParam(required = false) UUID spaceId) {
        return filePart
                .flatMap(part -> fileManagerService.uploadFile(part, spaceId))
                .flatMap(fileResponseAssembler::toResponse)
                .map(metadata -> ResponseEntity.status(HttpStatus.CREATED).body(metadata));
    }

    @DeleteMapping
    @Operation(summary = "Удалить несколько файлов")
    public Mono<ResponseEntity<Void>> deleteFiles(@RequestBody List<UUID> fileIds) {
        return fileManagerService.deleteFiles(fileIds)
                .thenReturn(ResponseEntity.noContent().build());
    }

    @GetMapping(value = "/{fileId}/content", produces = MediaType.TEXT_PLAIN_VALUE)
    @Operation(summary = "Получить содержимое файла")
    public Mono<ResponseEntity<String>> getFileContent(@PathVariable UUID fileId) {
        return fileManagerService.getFileContent(fileId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PutMapping(value = "/{fileId}/content", consumes = MediaType.TEXT_PLAIN_VALUE)
    @Operation(summary = "Обновить содержимое файла")
    public Mono<ResponseEntity<FileResponse>> updateFileContent(
            @PathVariable UUID fileId,
            @RequestBody String content) {
        return fileManagerService.updateFileContent(fileId, content)
                .flatMap(fileResponseAssembler::toResponse)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PatchMapping("/{fileId}/space")
    @Operation(summary = "Обновить пространство файла")
    public Mono<ResponseEntity<FileResponse>> updateFileSpace(
            @PathVariable UUID fileId,
            @RequestBody(required = false) UpdateFileSpaceRequest request) {
        UUID spaceId = request == null ? null : request.spaceId();
        return fileManagerService.updateFileSpace(fileId, spaceId)
                .flatMap(fileResponseAssembler::toResponse)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PatchMapping("/{fileId}/mime-type")
    @Operation(summary = "Обновить тип файла")
    public Mono<ResponseEntity<FileResponse>> updateFileMimeType(
            @PathVariable UUID fileId,
            @RequestBody UpdateFileMimeTypeRequest request) {
        return fileManagerService.updateFileMimeType(fileId, request == null ? null : request.mimeType())
                .flatMap(fileResponseAssembler::toResponse)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PostMapping("/{fileId}/reindex")
    @Operation(summary = "Переиндексировать файл")
    public Mono<ResponseEntity<Void>> reindexFile(@PathVariable UUID fileId) {
        return fileManagerService.reindexFile(fileId)
                .thenReturn(ResponseEntity.ok().build());
    }

    @PutMapping("/{fileId}/project")
    @Operation(summary = "Привязать файл к проекту тест-кейсов")
    public Mono<ResponseEntity<FileResponse>> linkFileToProject(
            @PathVariable UUID fileId,
            @RequestBody(required = false) UUID projectId) {
        return fileManagerService.linkFileToProject(fileId, projectId)
                .flatMap(fileResponseAssembler::toResponse)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @GetMapping("/by-project/{projectId}")
    @Operation(summary = "Получить файлы, привязанные к проекту")
    public Mono<ResponseEntity<List<FileResponse>>> getFilesByProject(@PathVariable UUID projectId) {
        return fileManagerService.getFilesByProject(projectId)
                .concatMap(fileResponseAssembler::toResponse)
                .collectList()
                .map(ResponseEntity::ok);
    }

    private Mono<Page<FileResponse>> mapPage(Page<FileMetadata> files, Pageable pageable) {
        return Flux.fromIterable(files.getContent())
                .concatMap(fileResponseAssembler::toResponse)
                .collectList()
                .map(content -> new PageImpl<>(content, pageable, files.getTotalElements()));
    }
}
