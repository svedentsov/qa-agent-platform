package com.svedentsov.qa.orchestration.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.assistant.contract.AssistantModelTaskPort;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.assistant.contract.AssistantTaskSubmission;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.shared.exception.OllamaUnavailableException;
import com.svedentsov.qa.shared.llm.OllamaManagementService;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Flow;

/**
 * Описывает вложенный компонент Pull Model Handler, используемый в контуре маршрутизации намерений.
 */
@Slf4j
@Service
public class AssistantModelTaskService implements AssistantModelTaskPort {

    private final OllamaManagementService ollamaService;
    private final ObjectMapper objectMapper;
    private final TaskLifecycleService taskLifecycleService;
    private final AssistantTaskEventPort taskEventPort;
    private final BackgroundAuthorizationService backgroundAuthorizationService;
    private final Map<UUID, DownloadSnapshot> downloadSnapshots = new ConcurrentHashMap<>();

    @Autowired
    public AssistantModelTaskService(
            OllamaManagementService ollamaService,
            ObjectMapper objectMapper,
            TaskLifecycleService taskLifecycleService,
            AssistantTaskEventPort taskEventPort,
            BackgroundAuthorizationService backgroundAuthorizationService
    ) {
        this.ollamaService = ollamaService;
        this.objectMapper = objectMapper;
        this.taskLifecycleService = taskLifecycleService;
        this.taskEventPort = taskEventPort;
        this.backgroundAuthorizationService = backgroundAuthorizationService;
    }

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
    public Flow.Publisher<AssistantTaskSubmission> pull(
            String modelName,
            UUID sessionId,
            BackgroundAuthorizationSnapshot authorizationSnapshot
    ) {
        if (modelName == null || modelName.isBlank()) {
            throw new IllegalArgumentException("modelName is required");
        }
        if (sessionId == null) {
            throw new IllegalArgumentException("sessionId is required");
        }
        if (authorizationSnapshot == null) {
            throw new IllegalArgumentException("authorizationSnapshot is required");
        }
        if (backgroundAuthorizationService == null) {
            throw new IllegalStateException("Background authorization service is unavailable");
        }
        return JdkFlowAdapter.publisherToFlowPublisher(
                taskLifecycleService.submitAuthorizedTask(
                                sessionId,
                                authorizationSnapshot,
                                taskId -> execute(modelName, taskId, authorizationSnapshot))
                        .map(AssistantTaskSubmission::new));
    }

    private Mono<Void> execute(
            String modelName,
            UUID taskId,
            BackgroundAuthorizationSnapshot authorizationSnapshot
    ) {
        log.info("Запуск задачи скачивания модели: {} (ID задачи: {})", modelName, taskId);
        taskEventPort.emit(taskId, new AssistantStreamEvent.StatusUpdate("Подготовка: " + modelName));
        return backgroundAuthorizationService.authorizeStreamingSideEffect(
                        authorizationSnapshot,
                        () -> ollamaService.pullModel(modelName))
            .doOnNext(jsonChunk -> processProgressChunk(jsonChunk, taskId, modelName))
            .doOnCancel(() -> log.warn("Задача {} ({}): отменена пользователем.", taskId, modelName))
            .then(Mono.<Void>fromRunnable(() -> taskEventPort.emit(
                    taskId,
                    new AssistantStreamEvent.Done("Загрузка успешно завершена"))))
            .onErrorResume(e -> {
                if (e instanceof OllamaUnavailableException) {
                    log.error("Ollama недоступен при скачивании модели {}: {}",
                            modelName, AgentRuntimeLogSanitizer.errorSummary(e));
                    taskEventPort.emit(taskId, taskEventPort.error(
                            AssistantErrorCode.DEPENDENCY_UNAVAILABLE,
                            "Сервис модели временно недоступен."));
                } else {
                    log.error("Ошибка при скачивании модели {}: {}",
                            modelName, AgentRuntimeLogSanitizer.errorSummary(e));
                    taskEventPort.emit(taskId, taskEventPort.error(e));
                }
                return Mono.<Void>error(e);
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
                taskEventPort.emit(taskId, new AssistantStreamEvent.StatusUpdate(statusMessage));
            } else {
                String friendlyStatus = translateStatus(progress.status());
                taskEventPort.emit(taskId, new AssistantStreamEvent.StatusUpdate(modelName + ": " + friendlyStatus));
            }
        } catch (IOException e) {
            log.warn("Ошибка парсинга JSON прогресса от Ollama: {}",
                AgentRuntimeLogSanitizer.errorSummary(e));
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
}
