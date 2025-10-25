package com.example.ragollama.iac.strategies;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.iac.ActivationStrategy;
import com.example.ragollama.iac.BlackboardEvent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/**
 * Стратегия активации для SAST-агента.
 * Реагирует на публикацию цели, содержащей Git-ссылки.
 */
@Component
public class SastActivationStrategy implements ActivationStrategy {

    @Override
    public boolean shouldActivate(BlackboardEvent event) {
        if (event instanceof BlackboardEvent.GoalPostedEvent e) {
            return e.initialContext().containsKey("oldRef") && e.initialContext().containsKey("newRef");
        }
        return false;
    }

    @Override
    public Mono<AgentContext> createContext(BlackboardEvent event) {
        if (event instanceof BlackboardEvent.GoalPostedEvent e) {
            return Mono.just(new AgentContext(e.initialContext()));
        }
        return Mono.empty();
    }

    @Override
    public BlackboardEvent createResultEvent(AgentResult result) {
        return new BlackboardEvent.FactPostedEvent(
                UUID.randomUUID(),
                Instant.now(),
                "SastAgent", // Имя исходного агента
                "SecurityFinding",
                result.details().get("sastFindings")
        );
    }
}
