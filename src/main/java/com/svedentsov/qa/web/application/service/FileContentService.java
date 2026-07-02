package com.svedentsov.qa.web.application.service;

import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class FileContentService {

    private final FileMetadataRepository fileMetadataRepository;
    private final SecurityContextAccessor securityContextAccessor;
    private final ContentExtractionService contentExtractionService;

    public Flux<Document> getDocuments(List<UUID> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) {
            return Flux.empty();
        }
        return securityContextAccessor.getCurrentUsername()
                .flatMapMany(username -> {
                    return Flux.fromIterable(fileIds)
                .flatMap(fileId -> fileMetadataRepository.findById(fileId)
                        .flatMap(metadata -> {
                            if (!metadata.getUserName().equals(username)) {
                                log.warn("Доступ к файлу {} запрещен для пользователя {}", fileId, username);
                                return Mono.empty(); // Пропускаем файл без доступа
                            }
                            return readFileContent(Path.of(metadata.getFilePath()), metadata.getMimeType())
                                    .map(content -> {
                                        Map<String, Object> meta = Map.of(
                                                "source", metadata.getFileName(),
                                                "file_name", metadata.getFileName(),
                                                "file_id", metadata.getId().toString(),
                                                "source_file_id", metadata.getId().toString(),
                                                "chunkId", "file-" + metadata.getId(), // Для цитирования
                                                "doc_type", "user_file",
                                                "file_size", metadata.getFileSize() == null ? 0L : metadata.getFileSize(),
                                                "content_chars", content.length()
                                        );
                                        return new Document(content, meta);
                                    })
                                    .onErrorResume(e -> {
                                        log.warn("Не удалось прочитать файл {}: {}", fileId, e.getMessage());
                                        return Mono.empty(); // Пропускаем файл с ошибкой чтения
                                    });
                        })
                        .switchIfEmpty(Mono.fromRunnable(() ->
                                log.warn("Файл с ID {} не найден в базе данных", fileId))));
        });
    }

    private Mono<String> readFileContent(Path path, String mimeType) {
        return Mono.fromCallable(() -> {
            try {
                return contentExtractionService.extractContent(path, mimeType);
            } catch (RuntimeException e) {
                log.error("Не удалось прочитать файл: {}", path, e);
                throw new RuntimeException("Ошибка чтения файла: " + path.getFileName(), e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

}
