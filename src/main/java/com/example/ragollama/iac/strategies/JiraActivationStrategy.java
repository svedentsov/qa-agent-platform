package com.example.ragollama.iac.strategies;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.security.model.SecurityFinding;
import com.example.ragollama.iac.ActivationStrategy;
import com.example.ragollama.iac.BlackboardEvent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Стратегия активации для агента создания Jira-тикетов.
 * Реагирует на публикацию факта о найденной уязвимости.
 */
@Component
public class JiraActivationStrategy implements ActivationStrategy {

    @Override
    public boolean shouldActivate(BlackboardEvent event) {
        return event instanceof BlackboardEvent.FactPostedEvent e && "SecurityFinding".equals(e.factType());
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentContext> createContext(BlackboardEvent event) {
        if (event instanceof BlackboardEvent.FactPostedEvent e) {
            List<SecurityFinding> findings = (List<SecurityFinding>) e.factData();
            if (findings == null || findings.isEmpty()) {
                return Mono.empty();
            }
            // Берем самую критичную уязвимость для создания тикета
            SecurityFinding criticalFinding = findings.get(0);
            String title = String.format("Обнаружена уязвимость: %s", criticalFinding.description());
            String description = String.format(
                    "Сканер безопасности обнаружил проблему:\n\n" +
                            "*Тип:* %s\n" +
                            "*Серьезность:* %s\n" +
                            "*Расположение:* %s\n\n" +
                            "*Рекомендация:*\n{code:java}\n%s\n{code}",
                    criticalFinding.source(),
                    criticalFinding.severity(),
                    criticalFinding.location(),
                    criticalFinding.recommendation()
            );
            return Mono.just(new AgentContext(Map.of("title", title, "description", description)));
        }
        return Mono.empty();
    }

    @Override
    public BlackboardEvent createResultEvent(AgentResult result) {
        // После создания тикета мы можем опубликовать финальный ответ
        return new BlackboardEvent.FinalAnswerReadyEvent(
                UUID.randomUUID(),
                Instant.now(),
                "JiraTicketCreatorAgent",
                result
        );
    }
}
