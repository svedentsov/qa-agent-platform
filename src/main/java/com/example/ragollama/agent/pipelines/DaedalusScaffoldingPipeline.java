package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.daedalus.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * L4 Конвейер-Оркестратор "Дедал".
 * Управляет полным циклом каркасной генерации full-stack фичи.
 * Добавлен промежуточный агент-агрегатор для подготовки данных для
 * финального шага.
 */
@Component
@RequiredArgsConstructor
public class DaedalusScaffoldingPipeline implements AgentPipeline {

    private final ApiContractAgent apiContractAgent;
    private final DataModelAgent dataModelAgent;
    private final ServiceLayerAgent serviceLayerAgent;
    private final AutoTestGeneratorAgent autoTestGeneratorAgent;
    private final ComponentScaffoldAgent componentScaffoldAgent;
    private final AutonomousDeveloperAgent autonomousDeveloperAgent;
    private final GeneratedCodeAggregatorAgent generatedCodeAggregatorAgent;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "daedalus-scaffolding-pipeline";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                // Стадия 1: Параллельная генерация базовых артефактов
                List.of(apiContractAgent, dataModelAgent),
                // Стадия 2: Параллельная генерация зависимых слоев
                List.of(serviceLayerAgent, componentScaffoldAgent, autoTestGeneratorAgent),
                // Стадия 3: Агрегация всех сгенерированных файлов в единый список
                List.of(generatedCodeAggregatorAgent),
                // Стадия 4: Финальная реализация - запись, сборка и коммит
                List.of(autonomousDeveloperAgent)
        );
    }
}
