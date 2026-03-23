package com.example.ragollama.tms.agent.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.agent.UnifiedTmsAgent;
import com.example.ragollama.tms.agent.support.prompt.EnrichmentContext;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * Интерфейс стратегии выполнения для UnifiedTmsAgent.
 * <p>
 * Применяет паттерн Strategy для разделения логики разных режимов выполнения:
 * - SINGLE: выполнение одного skill
 * - COMBINED: параллельное выполнение нескольких skills
 * - AUTO: автоматический выбор skills
 * - SEQUENTIAL: последовательное выполнение с передачей контекста
 * - ADAPTIVE: адаптивный выбор стратегии
 */
public interface ExecutionStrategy {

    /**
     * Возвращает режим выполнения, который обрабатывает эта стратегия.
     */
    ExecutionMode getMode();

    /**
     * Выполняет стратегию.
     *
     * @param context           контекст агента
     * @param config            конфигурация выполнения
     * @param enrichmentContext контекст обогащения промптов
     * @return результат выполнения
     */
    Mono<AgentResult> execute(
            AgentContext context,
            ExecutionConfig config,
            EnrichmentContext enrichmentContext
    );

    /**
     * Конфигурация выполнения стратегии.
     */
    record ExecutionConfig(
            String agentName,
            UUID testCaseId,
            UUID projectId,
            List<String> availableSkills,
            int maxParallelSkills,
            UnifiedTmsAgent agent,
            SkillExecutor skillExecutor
    ) {
        public static ExecutionConfigBuilder builder() {
            return new ExecutionConfigBuilder();
        }

        public static class ExecutionConfigBuilder {
            private String agentName;
            private UUID testCaseId;
            private UUID projectId;
            private List<String> availableSkills = List.of();
            private int maxParallelSkills = 5;
            private UnifiedTmsAgent agent;
            private SkillExecutor skillExecutor;

            public ExecutionConfigBuilder agentName(String agentName) {
                this.agentName = agentName;
                return this;
            }

            public ExecutionConfigBuilder testCaseId(UUID testCaseId) {
                this.testCaseId = testCaseId;
                return this;
            }

            public ExecutionConfigBuilder projectId(UUID projectId) {
                this.projectId = projectId;
                return this;
            }

            public ExecutionConfigBuilder availableSkills(List<String> availableSkills) {
                this.availableSkills = availableSkills != null ? availableSkills : List.of();
                return this;
            }

            public ExecutionConfigBuilder maxParallelSkills(int maxParallelSkills) {
                this.maxParallelSkills = maxParallelSkills;
                return this;
            }

            public ExecutionConfigBuilder agent(UnifiedTmsAgent agent) {
                this.agent = agent;
                return this;
            }

            public ExecutionConfigBuilder skillExecutor(SkillExecutor skillExecutor) {
                this.skillExecutor = skillExecutor;
                return this;
            }

            public ExecutionConfig build() {
                return new ExecutionConfig(
                        agentName,
                        testCaseId,
                        projectId,
                        availableSkills,
                        maxParallelSkills,
                        agent,
                        skillExecutor
                );
            }
        }
    }
}
