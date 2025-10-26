package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.iac.BlackboardControllerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Конвейер-фасад для запуска полного автономного цикла самообучения.
 * <p>
 * Этот конвейер инициирует процесс на "Классной доске" и ждет его
 * завершения, делегируя всю работу {@link BlackboardControllerAgent}.
 */
@Component
@RequiredArgsConstructor
public class SelfLearningPipeline implements AgentPipeline {

    private final BlackboardControllerAgent blackboardController;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "self-learning-pipeline";
    }

    /**
     * {@inheritDoc}
     * <p>
     * Состоит из одного шага, который запускает и контролирует
     * совместную работу других агентов.
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(blackboardController)
        );
    }
}
