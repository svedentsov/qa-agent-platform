package com.example.ragollama.cognitive;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.web.domain.WebCrawlerAgent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L3 Агент-Специалист ("Исследователь"), который ищет ответы на вопросы
 * во внешних источниках.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class ResearcherAgent implements ToolAgent {

    private final ObjectProvider<AgentOrchestratorService> orchestratorProvider;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "researcher-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Ищет ответы на исследовательские вопросы во внешних источниках (веб).";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("research_question") && context.payload().containsKey("search_url");
    }

    /**
     * Выполняет поиск информации в вебе для заданного вопроса.
     * <p>
     * Использует {@code web-crawler} как инструмент для получения "сырых" данных
     * и обогащает результат исходным вопросом для передачи следующему агенту
     * в цепочке (Интегратору).
     *
     * @param context Контекст, содержащий вопрос и URL для поиска.
     * @return {@link Mono} с результатом, содержащим найденный текст.
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String question = (String) context.payload().get("research_question");
        String url = (String) context.payload().get("search_url");
        log.info("ResearcherAgent: начинаю исследование по вопросу '{}', используя URL: {}", question, url);

        AgentContext crawlerContext = new AgentContext(Map.of(WebCrawlerAgent.URL_KEY, url));

        return orchestratorProvider.getObject().invokeSingle("web-crawler", crawlerContext)
                .map(crawlerResult -> {
                    Map<String, Object> details = new java.util.HashMap<>(crawlerResult.details());
                    // Обогащаем контекст для следующего агента
                    details.put("original_question", question);
                    details.put("source_url", url);
                    // Переименовываем ключ для соответствия контракту KnowledgeIntegrationAgent
                    if(details.containsKey("scrapedText")){
                        details.put("text_content", details.remove("scrapedText"));
                    }

                    return new AgentResult(
                            getName(),
                            crawlerResult.status(), // Пробрасываем статус от краулера
                            crawlerResult.summary(),
                            details
                    );
                });
    }
}
