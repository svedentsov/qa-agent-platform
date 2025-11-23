package com.example.ragollama.indexing;

import com.example.ragollama.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Реактивный воркер для обработки файлов исходного кода.
 * <p>
 * Выполняет чтение файла в неблокирующем стиле (через эластичный пул)
 * и инициирует процесс индексации через конвейер.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class CodebaseProcessingWorker {

    private final IndexingPipelineService indexingPipelineService;

    /**
     * Асинхронно обрабатывает один файл: читает его содержимое и отправляет на индексацию.
     *
     * @param path Путь к файлу для обработки.
     * @return {@link Mono<Void>} который завершается после успешной отправки в пайплайн.
     */
    public Mono<Void> processFile(Path path) {
        return Mono.fromCallable(() -> readFileContent(path))
                .subscribeOn(Schedulers.boundedElastic()) // Изолируем блокирующий I/O
                .flatMap(content -> {
                    // Используем относительный путь для стабильности ID документа
                    String documentId = "codebase:" + path.toString().replace('\\', '/');
                    String sourceName = path.getFileName().toString();

                    IndexingRequest request = new IndexingRequest(
                            documentId,
                            sourceName,
                            content,
                            Map.of(
                                    "doc_type", "source_code",
                                    "doc_category", "system_internals",
                                    "file_path", path.toAbsolutePath().toString()
                            )
                    );

                    // Возвращаем Mono от пайплайна, чтобы вызывающий сервис мог отследить завершение
                    return indexingPipelineService.process(request);
                })
                .onErrorResume(e -> {
                    log.error("Ошибка при обработке файла кодовой базы: {}", path, e);
                    return Mono.empty(); // Пропускаем ошибочный файл, не прерывая весь процесс
                });
    }

    private String readFileContent(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException e) {
            throw new ProcessingException("Не удалось прочитать файл: " + path, e);
        }
    }
}
