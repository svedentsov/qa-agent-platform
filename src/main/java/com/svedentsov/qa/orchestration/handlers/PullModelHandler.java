package com.svedentsov.qa.orchestration.handlers;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.qa.shared.exception.OllamaUnavailableException;
import com.svedentsov.qa.shared.llm.OllamaManagementService;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Описывает вложенный компонент Pull Model Handler, используемый в контуре маршрутизации намерений.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PullModelHandler implements IntentHandler {

    private final OllamaManagementService ollamaService;
    private final ObjectMapper objectMapper;
    private final TaskLifecycleService taskLifecycleService;
    private final Map<UUID, DownloadSnapshot> downloadSnapshots = new ConcurrentHashMap<>();

    /**
     * Хранит компактный набор данных Download Snapshot, передаваемый внутри контура маршрутизации намерений.
     */
    private record DownloadSnapshot(String digest, long completedBytes, long sampleNanos) {
    }

    /**
     * Хранит компактный набор данных Ollama Progress Response, передаваемый внутри контура маршрутизации намерений.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record OllamaProgressResponse(
            String status,
            String digest,
            Long total,
            Long completed,
            String error
    ) {
    }

    @Override
    public QueryIntent canHandle() {
        return null;
    }

    @Override
    public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        String modelName = request.query();
        log.info("Запуск задачи скачивания модели: {} (ID задачи: {})", modelName, taskId);
        taskLifecycleService.emitEvent(taskId, new UniversalResponse.StatusUpdate("Подготовка: " + modelName));
        return ollamaService.pullModel(modelName)
                .doOnNext(jsonChunk -> processProgressChunk(jsonChunk, taskId, modelName))
                .doOnCancel(() -> log.warn("Задача {} ({}): отменена пользователем.", taskId, modelName))
                .then(Mono.fromCallable(() -> {
                    taskLifecycleService.emitEvent(taskId, new UniversalResponse.Done("Загрузка успешно завершена"));
                    return new UniversalSyncResponse(
                            "Модель " + modelName + " успешно загружена.",
                            null, null, null, null, null, null, null, null,
                            null, null, null
                    );
                }))
                .onErrorResume(OllamaUnavailableException.class, e -> {
                    log.error("Ollama недоступен при скачивании модели {}: {}", modelName, e.getMessage());
                    taskLifecycleService.emitEvent(taskId, new UniversalResponse.Error(
                            "Сервис Ollama недоступен. Убедитесь, что Ollama запущен на localhost:11434"));
                    return Mono.just(new UniversalSyncResponse(
                            null, null, null, null, null, null, null, null, null,
                            null, null, "Сервис Ollama недоступен"
                    ));
                })
                .onErrorResume(Exception.class, e -> {
                    log.error("Ошибка при скачивании модели {}: {}", modelName, e.getMessage());
                    taskLifecycleService.emitEvent(taskId, new UniversalResponse.Error(
                            "Ошибка при скачивании модели: " + e.getMessage()));
                    return Mono.just(new UniversalSyncResponse(
                            null, null, null, null, null, null, null, null, null,
                            null, null, "Ошибка: " + e.getMessage()
                    ));
                })
                .doFinally(signalType -> downloadSnapshots.remove(taskId));
    }

    private void processProgressChunk(String jsonChunk, UUID taskId, String modelName) {
        try {
            OllamaProgressResponse progress = objectMapper.readValue(jsonChunk, OllamaProgressResponse.class);
            if (progress.error() != null && !progress.error().isBlank()) {
                throw new IllegalStateException("Скачивание модели Ollama завершилось ошибкой для " + modelName + ": " + progress.error());
            }
            if (progress.total() != null && progress.completed() != null && progress.total() > 0) {
                long bytesPerSecond = calculateDownloadSpeed(taskId, progress);
                int percent = (int) ((progress.completed() * 100) / progress.total());
                String statusMessage = String.format(
                        "%s | %d%% | %s | %d | %d",
                        modelName,
                        percent,
                        formatBytesPerSecond(bytesPerSecond),
                        progress.completed(),
                        progress.total()
                );
                taskLifecycleService.emitEvent(taskId, new UniversalResponse.StatusUpdate(statusMessage));
            } else {
                String friendlyStatus = translateStatus(progress.status());
                taskLifecycleService.emitEvent(taskId, new UniversalResponse.StatusUpdate(modelName + ": " + friendlyStatus));
            }
        } catch (IOException e) {
            log.warn("Ошибка парсинга JSON прогресса от Ollama: {}", e.getMessage());
        }
    }

    private long calculateDownloadSpeed(UUID taskId, OllamaProgressResponse progress) {
        long now = System.nanoTime();
        DownloadSnapshot previous = downloadSnapshots.put(
                taskId,
                new DownloadSnapshot(progress.digest(), progress.completed(), now)
        );

        if (previous == null
                || !Objects.equals(previous.digest(), progress.digest())
                || progress.completed() < previous.completedBytes()
                || now <= previous.sampleNanos()) {
            return 0;
        }

        long deltaBytes = progress.completed() - previous.completedBytes();
        double deltaSeconds = (now - previous.sampleNanos()) / 1_000_000_000.0;
        if (deltaSeconds <= 0) {
            return 0;
        }
        return Math.max(0, Math.round(deltaBytes / deltaSeconds));
    }

    private String formatBytesPerSecond(long bytesPerSecond) {
        if (bytesPerSecond < 1024) {
            return bytesPerSecond + " B/s";
        }

        double value = bytesPerSecond;
        String[] units = {"KB/s", "MB/s", "GB/s", "TB/s"};
        int unitIndex = -1;
        while (value >= 1024 && unitIndex < units.length - 1) {
            value /= 1024;
            unitIndex++;
        }
        return String.format("%.1f %s", value, units[unitIndex]);
    }

    private String translateStatus(String rawStatus) {
        if (rawStatus == null) return "";
        String lower = rawStatus.toLowerCase();
        if (lower.startsWith("pulling")) return "Загрузка слоев";
        if (lower.contains("verifying")) return "Проверка хеша";
        if (lower.contains("writing")) return "Запись на диск";
        if (lower.equals("success")) return "Готово";
        return rawStatus;
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return Flux.empty();
    }
}
