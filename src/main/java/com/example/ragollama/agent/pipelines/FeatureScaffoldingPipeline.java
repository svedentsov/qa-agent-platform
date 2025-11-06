package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.scaffolding.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * L4 Конвейер-Оркестратор для генерации кода.
 * Управляет полным циклом каркасной генерации full-stack фичи.
 * Финальные шаги включают создание Pull Request и его описание.
 */
@Component
@AgentMetadata(level = AgentLevel.L4)
@RequiredArgsConstructor
public class FeatureScaffoldingPipeline implements AgentPipeline {

    // L3 Агенты-генераторы
    private final ApiContractAgent apiContractAgent;
    private final DataModelAgent dataModelAgent;
    private final ServiceLayerAgent serviceLayerAgent;
    private final AutoTestGeneratorAgent autoTestGeneratorAgent;
    private final ComponentScaffoldAgent componentScaffoldAgent;
    private final GeneratedCodeAggregatorAgent generatedCodeAggregatorAgent;
    // L4 Агент-реализатор
    private final AutonomousDeveloperAgent autonomousDeveloperAgent;
    // L2/L3 Агенты для CI/CD интеграции
    private final PullRequestReporterAgent pullRequestReporterAgent;
    private final PullRequestCreatorAgent pullRequestCreatorAgent;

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
                // Стадия 4: Физическая реализация - запись, сборка и коммит
                List.of(autonomousDeveloperAgent),
                // Стадия 5: Генерация описания для PR
                List.of(pullRequestReporterAgent),
                // Стадия 6: Создание самого Pull Request
                List.of(pullRequestCreatorAgent)
        );
    }
}
