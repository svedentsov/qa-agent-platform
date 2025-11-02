package com.example.ragollama.indexing;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Асинхронный воркер, отвечающий за обработку и индексацию одного файла
 * исходного кода. Выполняется в отдельном, изолированном пуле потоков.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class CodebaseProcessingWorker {

    private final IndexingPipelineService indexingPipelineService;

    /**
     * Асинхронно обрабатывает один файл: читает его содержимое и отправляет на индексацию.
     *
     * <p>Аннотация {@code @Async("indexingTaskExecutor")} гарантирует, что этот метод
     * будет выполнен в выделенном пуле потоков, не блокируя основной event loop
     * WebFlux и не мешая обработке пользовательских запросов.
     *
     * @param path Путь к файлу для обработки.
     */
    @Async("indexingTaskExecutor")
    public void processFile(Path path) {
        try {
            String content = Files.readString(path);
            // Используем относительный путь для консистентности ID
            String documentId = "codebase:" + path.toString().replace('\\', '/');

            IndexingRequest request = new IndexingRequest(
                    documentId,
                    path.toString(),
                    content,
                    Map.of(
                            "doc_type", "source_code",
                            "doc_category", "system_internals"
                    )
            );

            // Запускаем конвейер индексации и подписываемся на результат
            indexingPipelineService.process(request).subscribe(
                    null, // onNext - не требуется
                    error -> log.error("Ошибка при фоновой индексации файла {}", path, error)
            );
        } catch (IOException e) {
            log.error("Не удалось прочитать или обработать файл исходного кода: {}", path, e);
        }
    }
}
