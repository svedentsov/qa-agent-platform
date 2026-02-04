package com.example.ragollama.orchestration;

import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.dto.UniversalSyncResponse;
import com.example.ragollama.orchestration.handlers.IntentHandler;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;

@Service
@Slf4j
@RequiredArgsConstructor
public class RagIntentHandler implements IntentHandler {

    private final RagApplicationService ragApplicationService;

    @Override
    public QueryIntent canHandle() {
        return QueryIntent.RAG_QUERY;
    }

    @Override
    public CompletableFuture<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        logRequestDetails(request, taskId);
        return ragApplicationService.processRagRequestAsync(request.toRagQueryRequest(), taskId)
                .map(response -> UniversalSyncResponse.from(response, canHandle()))
                .toFuture();
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        logRequestDetails(request, taskId);
        return ragApplicationService.processRagRequestStream(request.toRagQueryRequest(), taskId)
                .map(UniversalResponse::from)
                .onErrorResume(e -> {
                    Throwable cause = (e.getCause() != null) ? e.getCause() : e;
                    if (cause instanceof CancellationException || cause instanceof IOException) {
                        log.warn("Поток RAG был прерван клиентом: {}", cause.getMessage());
                        return Flux.empty();
                    }
                    if (cause instanceof CallNotPermittedException) {
                        log.error("CircuitBreaker открыт. Запрос отклонен.", cause);
                        return Flux.just(new UniversalResponse.Error("Сервис AI временно недоступен (High Load/Failure). Пожалуйста, повторите попытку позже."));
                    }
                    if (cause instanceof TimeoutException) {
                        log.error("Таймаут запроса к AI.", cause);
                        return Flux.just(new UniversalResponse.Error("Время ожидания ответа от AI истекло."));
                    }
                    log.error("Ошибка в потоке RAG: {}", e.getMessage(), e);
                    return Flux.just(new UniversalResponse.Error("Ошибка при обработке RAG-запроса: " + e.getMessage()));
                });
    }

    private void logRequestDetails(UniversalRequest request, UUID taskId) {
        log.info("RagIntentHandler: Обработка задачи {}. Файлы: {}, Страницы знаний: {}",
                taskId,
                request.fileIds() != null ? request.fileIds().size() : 0,
                request.knowledgePageIds() != null ? request.knowledgePageIds() : "[]");
    }
}
