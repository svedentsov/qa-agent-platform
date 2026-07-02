package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.fast.FastRagAnswerService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Адаптер агентского действия {@code CALL_RAG} к локальному fast-RAG сервису.
 *
 * <p>Сервис не выполняет внешних побочных эффектов: он собирает безопасный
 * {@link RagQueryRequest} из состояния/решения агентской среды, возвращает наблюдение с
 * источниками и сохраняет controlled failure, если быстрый RAG не дал ответа.</p>
 */
@Service
@RequiredArgsConstructor
public class AgentRuntimeRagService {

    private static final String NO_FAST_RAG_ANSWER =
            "Локальная проверка базы знаний выполнена, но подходящих источников для ответа не найдено. "
                    + "Выберите файл или страницу знаний, добавьте источник в базу знаний или уточните запрос.";

    private final FastRagAnswerService fastRagAnswerService;

    public Mono<AgentRuntimeObservation> retrieve(AgentRuntimeDecision decision, AgentRuntimeState state) {
        RagQueryRequest request = request(decision, state);
        if (request.query() == null || request.query().isBlank()) {
            return Mono.just(new AgentRuntimeObservation(
                    "CALL_RAG",
                    AgentRuntimeObservation.Status.FAILURE,
                    "Нужно указать RAG-запрос.",
                    AgentRuntimeRagFailureDetails.missingQuery().toMap()
            ));
        }
        return fastRagAnswerService.answer(request)
                .map(this::toObservation)
                .switchIfEmpty(Mono.just(AgentRuntimeObservation.unsupported("CALL_RAG", NO_FAST_RAG_ANSWER)))
                .onErrorResume(error -> Mono.just(new AgentRuntimeObservation(
                        "CALL_RAG",
                        AgentRuntimeObservation.Status.FAILURE,
                        errorMessage(error),
                        AgentRuntimeRagFailureDetails.executionError(error).toMap()
                )));
    }

    private AgentRuntimeObservation toObservation(RagAnswer answer) {
        return new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                answer.answer(),
                new AgentRuntimeRagObservationDetails(answer).toMap()
        );
    }

    private RagQueryRequest request(AgentRuntimeDecision decision, AgentRuntimeState state) {
        UniversalRequest universalRequest = state == null ? null : state.request();
        return AgentRuntimeRagRequestArguments.from(decision, universalRequest)
                .toRagQueryRequest(universalRequest);
    }

    private String errorMessage(Throwable error) {
        return AgentRuntimeLogSanitizer.errorSummary(error);
    }
}
