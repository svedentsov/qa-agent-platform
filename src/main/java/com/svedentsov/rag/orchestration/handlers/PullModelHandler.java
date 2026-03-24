package com.svedentsov.rag.orchestration.handlers;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.routing.QueryIntent;
import com.svedentsov.rag.orchestration.dto.UniversalRequest;
import com.svedentsov.rag.orchestration.dto.UniversalResponse;
import com.svedentsov.rag.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.rag.shared.exception.OllamaUnavailableException;
import com.svedentsov.rag.shared.llm.OllamaManagementService;
import com.svedentsov.rag.shared.task.TaskLifecycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class PullModelHandler implements IntentHandler {

    private final OllamaManagementService ollamaService;
    private final ObjectMapper objectMapper;
    private final TaskLifecycleService taskLifecycleService;

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record OllamaProgressResponse(
            String status,
            String digest,
            Long total,
            Long completed
    ) {
    }

    @Override
    public QueryIntent canHandle() {
        return null;
    }

    @Override
    public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        String modelName = request.query();
        log.info("Запуск задачи скачивания модели: {} (Task ID: {})", modelName, taskId);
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
                            "Ollama сервис недоступен. Убедитесь, что Ollama запущен на localhost:11434"));
                    return Mono.just(new UniversalSyncResponse(
                            null, null, null, null, null, null, null, null, null,
                            null, null, "Ollama сервис недоступен"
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
                });
    }

    private void processProgressChunk(String jsonChunk, UUID taskId, String modelName) {
        try {
            OllamaProgressResponse progress = objectMapper.readValue(jsonChunk, OllamaProgressResponse.class);
            if (progress.total() != null && progress.completed() != null && progress.total() > 0) {
                int percent = (int) ((progress.completed() * 100) / progress.total());
                String statusMessage = String.format("%s | %d%%", modelName, percent);
                taskLifecycleService.emitEvent(taskId, new UniversalResponse.StatusUpdate(statusMessage));
            } else {
                String friendlyStatus = translateStatus(progress.status());
                taskLifecycleService.emitEvent(taskId, new UniversalResponse.StatusUpdate(modelName + ": " + friendlyStatus));
            }
        } catch (IOException e) {
            log.warn("Ошибка парсинга JSON прогресса от Ollama: {}", e.getMessage());
        }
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
