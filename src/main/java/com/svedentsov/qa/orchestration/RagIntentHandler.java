package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.qa.orchestration.handlers.IntentHandler;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;

/**
 * Описывает вложенный компонент RAG Intent Handler, используемый в контуре универсального агентского workflow.
 */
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
    public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        logRequestDetails(request, taskId);
        return ragApplicationService.processRagRequestAsync(request.toRagQueryRequest(), taskId)
                .map(response -> UniversalSyncResponse.from(response, canHandle()));
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        logRequestDetails(request, taskId);
        return ragApplicationService.processRagRequestStream(request.toRagQueryRequest(), taskId)
                .map(UniversalResponse::from)
                .onErrorResume(this::handleStreamError);
    }

    private Flux<UniversalResponse> handleStreamError(Throwable e) {
        Throwable cause = (e.getCause() != null) ? e.getCause() : e;
        if (cause instanceof CancellationException || cause instanceof IOException) {
            log.warn("Поток RAG был прерван клиентом: {}", cause.getMessage());
            return Flux.empty();
        }
        if (cause instanceof CallNotPermittedException) {
            log.error("Предохранитель запросов открыт. Запрос отклонен.", cause);
            return Flux.just(new UniversalResponse.Error("Сервис ИИ временно недоступен из-за высокой нагрузки или сбоя. Пожалуйста, повторите попытку позже."));
        }
        if (cause instanceof TimeoutException) {
            log.error("Таймаут запроса к ИИ.", cause);
            return Flux.just(new UniversalResponse.Error("Время ожидания ответа от ИИ истекло."));
        }
        log.error("Ошибка в потоке RAG: {}", e.getMessage(), e);
        return Flux.just(new UniversalResponse.Error("Ошибка при обработке RAG-запроса: " + e.getMessage()));
    }

    private void logRequestDetails(UniversalRequest request, UUID taskId) {
        log.info("Обработчик RAG: обработка задачи {}. Файлы: {}, страницы знаний: {}",
                taskId,
                request.fileIds() != null ? request.fileIds().size() : 0,
                request.knowledgePageIds() != null ? request.knowledgePageIds() : "[]");
    }
}
