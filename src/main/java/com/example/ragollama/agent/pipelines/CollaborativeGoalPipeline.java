package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.iac.BlackboardControllerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Конвейер-фасад для запуска системы меж-агентной коммуникации (IAC).
 * <p>
 * Этот конвейер предоставляет единую, именованную точку входа для
 * выполнения сложных, совместных задач. Он просто делегирует всю работу
 * {@link BlackboardControllerAgent}, который управляет процессом на "Классной доске".
 */
@Component
@RequiredArgsConstructor
public class CollaborativeGoalPipeline implements AgentPipeline {

    private final BlackboardControllerAgent controllerAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "collaborative-goal-pipeline";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(controllerAgent)
        );
    }
}
