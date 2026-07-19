package com.svedentsov.qa.agent.autonomy;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.AssistantWorkflowBridge;
import com.svedentsov.qa.assistant.contract.AssistantWorkflowPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class AutonomousGoalExecutor {

    private final AssistantWorkflowPort workflowPort;

    public Mono<List<AgentResult>> executeGoal(String goal, AgentContext initialContext) {
        log.info("Автономный исполнитель получил новую цель: '{}'", goal);

        // Вся сложная логика делегирована унифицированному оркестратору
        return AssistantWorkflowBridge.invoke(workflowPort, goal, initialContext)
                .doOnSuccess(results -> log.info("Автономная цель '{}' успешно выполнена. Результатов: {}", goal, results.size()))
                .doOnError(error -> log.error("Ошибка при выполнении автономной цели '{}'", goal, error));
    }
}
