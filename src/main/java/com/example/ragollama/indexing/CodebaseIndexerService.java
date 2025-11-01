package com.example.ragollama.indexing;

import com.example.ragollama.shared.config.properties.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Сервис-провайдер для индексации исходного кода самого AI-проекта.
 * <p>
 * Этот сервис отвечает за "интроспекцию" — создание в базе знаний представления
 * о собственной структуре, что является фундаментом для механизмов самосовершенствования.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.introspection.enabled", havingValue = "true")
public class CodebaseIndexerService {

    private final IndexingPipelineService indexingPipelineService;
    private final AppProperties appProperties;

    /**
     * Асинхронно сканирует директорию с исходным кодом проекта и запускает
     * индексацию для каждого найденного Java-файла.
     *
     * @return {@link Mono} с количеством обработанных файлов.
     */
    public Mono<Long> indexCodebaseAsync() {
        String projectRootDir = "."; // Корень текущего проекта
        Path startPath = Paths.get(projectRootDir, "src", "main", "java");
        log.info("Начало асинхронной интроспекции: индексация кодовой базы из '{}'", startPath);

        if (!Files.exists(startPath)) {
            log.error("Директория для интроспекции не найдена: {}", startPath);
            return Mono.just(0L);
        }

        return Mono.fromCallable(() -> {
                    try (Stream<Path> paths = Files.walk(startPath)) {
                        return paths
                                .filter(Files::isRegularFile)
                                .filter(path -> path.toString().endsWith(".java"))
                                .peek(this::processFile)
                                .count();
                    }
                })
                .subscribeOn(Schedulers.boundedElastic())
                .doOnSuccess(count -> log.info("Интроспекция завершена. Проиндексировано {} файлов исходного кода.", count))
                .doOnError(e -> log.error("Ошибка при сканировании кодовой базы.", e));
    }

    private void processFile(Path path) {
        try {
            String content = Files.readString(path);
            String documentId = "codebase:" + path.toString().replace('\\', '/');

            IndexingRequest request = new IndexingRequest(
                    documentId,
                    path.toString(),
                    content,
                    Map.of(
                            "doc_type", "source_code",
                            "doc_category", "system_internals" // Привилегированный домен знаний
                    )
            );

            // Запускаем индексацию, но не ждем ее завершения (fire-and-forget)
            indexingPipelineService.process(request).subscribe();
        } catch (IOException e) {
            log.error("Не удалось прочитать или обработать файл исходного кода: {}", path, e);
        }
    }
}
