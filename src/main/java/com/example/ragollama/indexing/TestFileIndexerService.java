package com.example.ragollama.indexing;

import com.example.ragollama.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.UUID;
import java.util.stream.BaseStream;
import java.util.stream.Stream;

/**
 * Сервис-провайдер для индексации Java-файлов с тестами из файловой системы.
 * <p>
 * Реализует полностью реактивный конвейер сканирования и чтения файлов,
 * используя {@link Flux} для стриминга путей и {@link Schedulers#boundedElastic()}
 * для изоляции блокирующих операций ввода-вывода.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestFileIndexerService {

    private final IndexingPipelineService indexingPipelineService;

    @Value("${app.indexing.test-files.path:src/test/java}")
    private String testFilesPath;

    /**
     * Максимальное количество файлов, обрабатываемых параллельно.
     * Ограничиваем, чтобы не перегрузить БД и Vector Store.
     */
    private static final int INDEXING_CONCURRENCY = 4;

    /**
     * Асинхронно сканирует директорию с тестами и запускает индексацию для каждого найденного файла.
     *
     * @return {@link Mono} с количеством успешно отправленных на индексацию файлов.
     */
    public Mono<Long> indexAllTestFiles() {
        Path startPath = Paths.get(testFilesPath);
        if (!Files.exists(startPath)) {
            log.error("Директория для индексации тестов не найдена: {}", testFilesPath);
            return Mono.just(0L);
        }

        log.info("Начало реактивной индексации тест-кейсов из директории: {}", startPath);

        // Используем Flux.using для корректного закрытия Stream<Path> (AutoCloseable)
        return Flux.using(
                        () -> Files.walk(startPath),
                        Flux::fromStream,
                        BaseStream::close
                )
                .filter(Files::isRegularFile)
                .filter(path -> path.toString().endsWith(".java"))
                // Параллельная обработка файлов с ограничением конкурентности
                .flatMap(this::processFile, INDEXING_CONCURRENCY)
                .count()
                .doOnSuccess(count -> log.info("Индексация тест-кейсов завершена. Обработано {} файлов.", count))
                .doOnError(e -> log.error("Ошибка во время индексации тест-кейсов", e));
    }

    /**
     * Читает файл и отправляет его в конвейер индексации.
     * <p>
     * Блокирующая операция чтения файла вынесена на эластичный планировщик.
     *
     * @param path Путь к файлу.
     * @return {@link Mono<Void>} завершающийся после обработки файла.
     */
    private Mono<Void> processFile(Path path) {
        return Mono.fromCallable(() -> {
                    try {
                        return Files.readString(path);
                    } catch (IOException e) {
                        throw new ProcessingException("Ошибка чтения файла: " + path, e);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic()) // Изоляция блокирующего I/O
                .flatMap(content -> {
                    String fileName = path.getFileName().toString();
                    // Используем абсолютный путь как ID для идемпотентности
                    String documentId = path.toAbsolutePath().toString();
                    // Генерируем уникальное имя источника для RAG
                    String sourceName = "LocalTestRepo: " + fileName;

                    IndexingRequest request = new IndexingRequest(
                            documentId,
                            sourceName,
                            content,
                            Map.of(
                                    "doc_type", "test_case",
                                    "file_path", path.toString(),
                                    "file_name", fileName
                            )
                    );
                    return indexingPipelineService.process(request);
                })
                .onErrorResume(e -> {
                    log.error("Не удалось обработать файл теста: {}", path, e);
                    return Mono.empty(); // Продолжаем обработку других файлов
                });
    }
}
