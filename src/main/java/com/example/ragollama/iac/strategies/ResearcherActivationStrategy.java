package com.example.ragollama.iac.strategies;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.iac.ActivationStrategy;
import com.example.ragollama.iac.BlackboardEvent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Стратегия активации для {@link com.example.ragollama.prometheus.ResearcherAgent}.
 * <p>
 * "Пробуждает" агента, когда на "Классной доске" появляется новый
 * исследовательский вопрос от вектора "Дельфи".
 */
@Component
public class ResearcherActivationStrategy implements ActivationStrategy {

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean shouldActivate(BlackboardEvent event) {
        return event instanceof BlackboardEvent.NewDiscoveryQuestionEvent;
    }

    /**
     * {@inheritDoc}
     * <p>
     * Преобразует событие в контекст для {@code ResearcherAgent}, извлекая из него
     * текст вопроса и формируя поисковый URL для Google.
     */
    @Override
    public Mono<AgentContext> createContext(BlackboardEvent event) {
        if (event instanceof BlackboardEvent.NewDiscoveryQuestionEvent e) {
            String googleSearchUrl = "https://www.google.com/search?q=" +
                    java.net.URLEncoder.encode(e.question(), java.nio.charset.StandardCharsets.UTF_8);
            return Mono.just(new AgentContext(Map.of(
                    "research_question", e.question(),
                    "search_url", googleSearchUrl
            )));
        }
        return Mono.empty();
    }

    /**
     * {@inheritDoc}
     * <p>
     * Преобразует результат работы исследователя (найденный текст)
     * в новое событие {@link BlackboardEvent.ResearchCompletedEvent} для "Интегратора".
     */
    @Override
    public BlackboardEvent createResultEvent(AgentResult result) {
        return new BlackboardEvent.ResearchCompletedEvent(
                UUID.randomUUID(),
                Instant.now(),
                result.agentName(),
                (String) result.details().get("original_question"),
                (String) result.details().get("scrapedText"),
                (String) result.details().get("sourceUrl")
        );
    }
}
