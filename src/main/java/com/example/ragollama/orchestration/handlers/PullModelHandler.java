package com.example.ragollama.orchestration.handlers;

import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.dto.UniversalSyncResponse;
import com.example.ragollama.shared.llm.OllamaManagementService;
import com.example.ragollama.shared.task.TaskLifecycleService;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Обработчик намерения для скачивания моделей (Ollama Pull).
 * <p>
 * Отвечает за оркестрацию процесса скачивания, парсинг событий прогресса от Ollama API
 * и трансляцию их в унифицированные события системы для UI.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PullModelHandler implements IntentHandler {

    private final OllamaManagementService ollamaService;
    private final ObjectMapper objectMapper;
    private final TaskLifecycleService taskLifecycleService;

    /**
     * Внутренний DTO для типизированного парсинга JSON-стрима от Ollama.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record OllamaProgressResponse(
            String status,
            String digest,
            Long total,
            Long completed
    ) {
    }

    /**
     * Этот обработчик не вызывается через NLP-маршрутизатор, а используется напрямую.
     * Поэтому возвращаем null.
     */
    @Override
    public QueryIntent canHandle() {
        return null;
    }

    /**
     * Выполняет синхронную (блокирующую для клиента, но асинхронную внутри) задачу скачивания.
     *
     * @param request Запрос, где query содержит имя модели.
     * @param taskId  ID задачи для публикации событий.
     * @return CompletableFuture с результатом.
     */
    @Override
    public CompletableFuture<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        String modelName = request.query();
        log.info("Запуск задачи скачивания модели: {} (Task ID: {})", modelName, taskId);

        taskLifecycleService.emitEvent(taskId, new UniversalResponse.StatusUpdate("Инициализация загрузки..."));

        return ollamaService.pullModel(modelName)
                .doOnNext(jsonChunk -> processProgressChunk(jsonChunk, taskId))
                .doOnCancel(() -> handleCancellation(modelName, taskId))
                .doOnError(e -> handleError(modelName, taskId, e))
                .then(Mono.fromCallable(() -> {
                    taskLifecycleService.emitEvent(taskId, new UniversalResponse.Done("Загрузка успешно завершена"));
                    return new UniversalSyncResponse(
                            "Модель " + modelName + " успешно загружена и готова к использованию.",
                            null, null, null, null, null, null, null, null
                    );
                }))
                .toFuture();
    }

    /**
     * Обрабатывает один JSON-фрагмент из потока Ollama.
     */
    private void processProgressChunk(String jsonChunk, UUID taskId) {
        try {
            OllamaProgressResponse progress = objectMapper.readValue(jsonChunk, OllamaProgressResponse.class);
            String statusDisplay = translateStatus(progress.status());

            if (progress.total() != null && progress.completed() != null && progress.total() > 0) {
                int percent = (int) ((progress.completed() * 100) / progress.total());
                taskLifecycleService.emitEvent(taskId, new UniversalResponse.StatusUpdate(
                        String.format("%s %d%%", statusDisplay, percent)
                ));
            } else {
                taskLifecycleService.emitEvent(taskId, new UniversalResponse.StatusUpdate(statusDisplay));
            }
        } catch (IOException e) {
            log.warn("Ошибка парсинга прогресса от Ollama: {}", e.getMessage());
        }
    }

    /**
     * Переводит технические статусы Ollama на понятный язык.
     */
    private String translateStatus(String rawStatus) {
        if (rawStatus == null) return "";
        return switch (rawStatus.toLowerCase()) {
            case "pulling manifest" -> "Получение манифеста";
            case "pulling" -> "Скачивание слоя";
            case "verifying sha256 digest" -> "Проверка целостности";
            case "writing manifest" -> "Запись на диск";
            case "removing unused layers" -> "Очистка";
            case "success" -> "Успех";
            default -> rawStatus;
        };
    }

    private void handleCancellation(String modelName, UUID taskId) {
        log.warn("Скачивание модели {} отменено пользователем.", modelName);
        taskLifecycleService.emitEvent(taskId, new UniversalResponse.Error("Скачивание отменено пользователем"));
    }

    private void handleError(String modelName, UUID taskId, Throwable e) {
        log.error("Ошибка при скачивании модели {}: {}", modelName, e.getMessage());
        taskLifecycleService.emitEvent(taskId, new UniversalResponse.Error("Ошибка скачивания: " + e.getMessage()));
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        // Данный метод не используется для этой задачи, так как поток событий управляется через TaskLifecycleService
        return Flux.empty();
    }
}
