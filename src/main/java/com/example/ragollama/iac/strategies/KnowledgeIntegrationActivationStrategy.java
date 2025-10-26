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
 * Стратегия активации для {@link com.example.ragollama.prometheus.KnowledgeIntegrationAgent}.
 * <p>
 * "Пробуждает" агента, когда "Исследователь" нашел новый текстовый контент
 * и опубликовал его на "Классной доске".
 */
@Component
public class KnowledgeIntegrationActivationStrategy implements ActivationStrategy {

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean shouldActivate(BlackboardEvent event) {
        return event instanceof BlackboardEvent.ResearchCompletedEvent;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentContext> createContext(BlackboardEvent event) {
        if (event instanceof BlackboardEvent.ResearchCompletedEvent e) {
            return Mono.just(new AgentContext(Map.of(
                    "text_content", e.rawTextContent(),
                    "source_url", e.sourceUrl(),
                    "original_question", e.originalQuestion()
            )));
        }
        return Mono.empty();
    }

    /**
     * {@inheritDoc}
     * <p>
     * После успешной интеграции знаний, этот агент публикует событие
     * {@link BlackboardEvent.FinalAnswerReadyEvent}, которое формально
     * завершает весь автономный цикл.
     */
    @Override
    public BlackboardEvent createResultEvent(AgentResult result) {
        return new BlackboardEvent.FinalAnswerReadyEvent(
                UUID.randomUUID(),
                Instant.now(),
                result.agentName(),
                result
        );
    }
}
