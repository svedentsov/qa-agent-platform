package com.example.ragollama.orchestration;

import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.dto.UniversalSyncResponse;
import com.example.ragollama.orchestration.handlers.IntentHandler;
import com.example.ragollama.shared.task.TaskLifecycleService;
import com.example.ragollama.shared.task.TaskSubmissionResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

/**
 * Сервис-оркестратор, адаптированный для работы с реактивными сервисами.
 * Отвечает за маршрутизацию входящих запросов к соответствующим обработчикам
 * на основе определенного намерения (intent).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrchestrationService {

    private final UniversalFacade universalFacade;

    /**
     * Асинхронно запускает выполнение задачи и возвращает ее ID в виде {@link Mono}.
     * Этот метод полностью неблокирующий.
     *
     * @param request Унифицированный DTO с запросом от пользователя.
     * @return {@link Mono} с объектом {@link TaskSubmissionResponse}, содержащим ID задачи.
     */
    public Mono<TaskSubmissionResponse> processAsync(UniversalRequest request) {
        return universalFacade.processAsync(request);
    }

    /**
     * Обрабатывает любой пользовательский запрос в потоковом режиме (Server-Sent Events).
     *
     * @param request Унифицированный DTO с запросом от пользователя.
     * @return Реактивный поток {@link UniversalResponse}.
     */
    public Flux<UniversalResponse> processStream(UniversalRequest request) {
        return universalFacade.processStream(request);
    }
}
