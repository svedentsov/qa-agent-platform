package com.example.ragollama.daedalus;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * L4 Конвейер-Оркестратор "Дедал".
 * Управляет полным циклом каркасной генерации full-stack фичи,
 * координируя работу L3 агентов-специалистов.
 */
@Component
@AgentMetadata(level = AgentLevel.L4)
@RequiredArgsConstructor
public class ScaffoldingOrchestratorPipeline implements AgentPipeline {

    private final ApiContractAgent apiContractAgent;
    private final DataModelAgent dataModelAgent;
    private final ServiceLayerAgent serviceLayerAgent;
    private final AutoTestGeneratorAgent autoTestGeneratorAgent;
    private final ComponentScaffoldAgent componentScaffoldAgent;

    @Override
    public String getName() {
        return "daedalus-scaffolding-pipeline";
    }

    /**
     * Определяет стадии выполнения для генерации каркаса фичи.
     * Стадии выполняются последовательно, но агенты внутри одной стадии
     * могут выполняться параллельно.
     *
     * @return Список стадий, где каждая стадия - это список агентов.
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                // Стадия 1: Генерируем базовые контракты (могут работать параллельно)
                List.of(apiContractAgent, dataModelAgent),

                // Стадия 2: Генерируем слои, зависящие от контрактов (могут работать параллельно)
                List.of(serviceLayerAgent, componentScaffoldAgent),

                // Стадия 3: Генерируем тесты, которые зависят от API и сервисного слоя
                List.of(autoTestGeneratorAgent)
        );
    }
}
