package com.example.ragollama.indexing;

import com.example.ragollama.web.FileManagerProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.stream.BaseStream;

/**
 * Сервис-провайдер для индексации исходного кода самого AI-проекта.
 * <p>
 * Реализует реактивное сканирование файловой системы с контролем конкурентности (Backpressure),
 * предотвращая перегрузку ресурсов при обработке большого количества файлов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.introspection.enabled", havingValue = "true")
public class CodebaseIndexerService {

    private final CodebaseProcessingWorker processingWorker;
    private final FileManagerProperties fileManagerProperties;

    /**
     * Максимальное количество файлов, обрабатываемых и индексируемых одновременно.
     */
    private static final int INTROSPECTION_CONCURRENCY = 4;

    /**
     * Асинхронно сканирует директорию с исходным кодом проекта и запускает
     * индексацию для каждого найденного Java-файла.
     *
     * @return {@link Mono} с количеством успешно обработанных файлов.
     */
    public Mono<Long> indexCodebaseAsync() {
        // Используем FileManagerProperties для получения корневой директории
        String projectRootDir = fileManagerProperties.getProjectRootDir();
        Path startPath = Paths.get(projectRootDir, "src", "main", "java").toAbsolutePath().normalize();

        log.info("Начало реактивной интроспекции: сканирование кодовой базы из '{}'", startPath);

        if (!Files.exists(startPath)) {
            log.error("Директория для интроспекции не найдена: {}", startPath);
            return Mono.just(0L);
        }

        // Используем Flux.using для корректного управления ресурсом Stream (закрытие файлового дескриптора)
        return Flux.using(
                        () -> Files.walk(startPath),
                        Flux::fromStream,
                        BaseStream::close
                )
                .filter(Files::isRegularFile)
                .filter(path -> path.toString().endsWith(".java"))
                // Контролируемая параллельная обработка: не более N файлов одновременно
                .flatMap(processingWorker::processFile, INTROSPECTION_CONCURRENCY)
                .count()
                .doOnSuccess(count -> log.info("Интроспекция завершена. Проиндексировано {} файлов кодовой базы.", count))
                .doOnError(e -> log.error("Критическая ошибка в процессе интроспекции.", e));
    }
}
