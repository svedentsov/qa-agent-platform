package com.example.ragollama.orchestration;

import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.shared.task.TaskSubmissionResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/**
 * Высокоуровневый фасад, являющийся единой точкой входа для всех универсальных запросов.
 * <p>
 * Этот сервис оркестрирует процесс обработки запроса, координируя работу
 * специализированных компонентов: {@link IntentRouter} для определения намерения
 * и {@link TaskOrchestrator} для фактического выполнения задачи.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UniversalFacade {

    private final IntentRouter intentRouter;
    private final TaskOrchestrator taskOrchestrator;

    /**
     * Обрабатывает запрос в асинхронном режиме "запрос-ответ".
     *
     * @param request Универсальный запрос от пользователя.
     * @return Ответ с ID созданной задачи для отслеживания.
     */
    public TaskSubmissionResponse processAsync(UniversalRequest request) {
        log.info("UniversalFacade: получен асинхронный запрос.");
        // Шаг 1: Определить намерение
        return intentRouter.route(request)
                // Шаг 2: Передать намерение и запрос в оркестратор задач
                .map(handler -> taskOrchestrator.executeAsync(request, handler))
                .block(); // Блокировка оправдана, т.к. контроллер должен вернуть TaskSubmissionResponse синхронно
    }

    /**
     * Обрабатывает запрос в потоковом режиме (SSE).
     *
     * @param request Универсальный запрос от пользователя.
     * @return Поток событий с ответом.
     */
    public Flux<UniversalResponse> processStream(UniversalRequest request) {
        log.info("UniversalFacade: получен потоковый запрос.");
        // Шаг 1: Определить намерение
        return intentRouter.route(request)
                // Шаг 2: Передать намерение и запрос в оркестратор задач для потоковой обработки
                .flatMapMany(handler -> taskOrchestrator.executeStream(request, handler));
    }
}
