package com.svedentsov.rag.agent.openapi.domain;

import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.agent.ToolAgent;
import com.svedentsov.rag.agent.openapi.api.dto.OpenApiQueryRequest;
import com.svedentsov.rag.agent.openapi.api.dto.OpenApiSourceRequest;
import com.svedentsov.rag.agent.openapi.tools.OpenApiQueryService;
import com.svedentsov.rag.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class OpenApiAgent implements ToolAgent {

    private final OpenApiQueryService openApiQueryService;

    @Override
    public String getName() {
        return "openapi";
    }

    @Override
    public String getDescription() {
        return "Отвечает на вопросы по OpenAPI спецификации, используя динамический RAG-конвейер.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("source") && context.payload().containsKey("query");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Object sourceObject = context.payload().get("source");
        String query = (String) context.payload().get("query");

        // Преобразуем Map из UniversalRequest обратно в DTO
        OpenApiQueryRequest request = new OpenApiQueryRequest((OpenApiSourceRequest) sourceObject, query);

        if (!(request.source() instanceof OpenApiSourceRequest)) {
            throw new ProcessingException("Ошибка контракта: OpenApiAgent ожидал OpenApiSourceRequest, но получил " +
                    (sourceObject == null ? "null" : sourceObject.getClass().getName()));
        }
        log.info("OpenApiAgent: запуск анализа для запроса '{}'", query);

        return openApiQueryService.querySpec(request.source(), query)
                .map(answer -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Анализ спецификации успешно завершен.",
                        Map.of("answer", answer)
                ));
    }
}
