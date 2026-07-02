package com.svedentsov.qa.agenttesting.application.service;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingExecutionReport;
import com.svedentsov.qa.agenttesting.agent.execution.AiAgentTestingExecutionMode;
import com.svedentsov.qa.agenttesting.agent.execution.AiAgentTestingExecutionPlan;
import com.svedentsov.qa.agenttesting.agent.execution.AiAgentTestingExecutionStrategy;
import com.svedentsov.qa.agenttesting.agent.execution.StrategyResolver;
import com.svedentsov.qa.agenttesting.agent.skills.AiAgentTestingSkill;
import com.svedentsov.qa.agenttesting.agent.skills.AiAgentTestingSkillResult;
import com.svedentsov.qa.agenttesting.agent.tools.AiAgentTestingTool;
import com.svedentsov.qa.agenttesting.agent.tools.AiAgentTestingToolRegistry;
import com.svedentsov.qa.agenttesting.agent.skills.AiAgentTestingSkillRegistry;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionDiagnosticsDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionSkillStatusDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionStrategyStatusDto;
import com.svedentsov.qa.agenttesting.application.dto.AiAgentTestingStructureDtos.ExecutionToolStatusDto;
import com.svedentsov.qa.agenttesting.domain.model.AgentTestingDomain;
import com.svedentsov.qa.agenttesting.domain.model.QualitySignal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiAgentTestingStructureServiceTest {

    @Mock
    private AiAgentTestingSkillRegistry skillRegistry;

    @Mock
    private AiAgentTestingToolRegistry toolRegistry;

    @Mock
    private com.svedentsov.qa.agenttesting.agent.execution.AiAgentTestingExecutionService executionService;

    private AiAgentTestingStructureService structureService;

    @BeforeEach
    void setUp() {
        StrategyResolver strategyResolver = new StrategyResolver(List.of(
                new TestStrategy(AiAgentTestingExecutionMode.SINGLE),
                new TestStrategy(AiAgentTestingExecutionMode.SEQUENTIAL)
        ));

        structureService = new AiAgentTestingStructureService(
                skillRegistry,
                toolRegistry,
                executionService,
                strategyResolver
        );
    }

    @Test
    void returnsDiagnosticsWithRegisteredAndMissingDependencies() {
        AiAgentTestingSkill executableSkill = new TestSkill(
                "policy-compliance",
                "Проверка ограничений политики",
                AgentTestingDomain.QUALITY_GATE,
                Set.of(QualitySignal.POLICY_COMPLIANCE),
                Set.of("policy-constraint")
        );
        AiAgentTestingSkill nonExecutableSkill = new TestSkill(
                "risk-signal-synthesis",
                "Сведение сигналов риска",
                AgentTestingDomain.RISK_ANALYTICS,
                Set.of(QualitySignal.TRACEABILITY, QualitySignal.COST),
                Set.of("scenario-history", "policy-constraint")
        );

        AiAgentTestingTool<Void, String> policyTool = new TestTool(
                "policy-constraint",
                "Инструмент политик",
                Set.of(QualitySignal.POLICY_COMPLIANCE)
        );
        AiAgentTestingTool<Void, String> schemaTool = new TestTool(
                "scenario-history",
                "Анализатор истории",
                Set.of(QualitySignal.TRACEABILITY)
        );

        when(skillRegistry.all()).thenReturn(List.of(executableSkill, nonExecutableSkill));
        when(skillRegistry.missingTools("policy-compliance")).thenReturn(Set.of());
        when(skillRegistry.missingTools("risk-signal-synthesis")).thenReturn(Set.of("policy-constraint"));
        when(toolRegistry.all()).thenReturn(List.of(policyTool, schemaTool));

        ExecutionDiagnosticsDto diagnostics = structureService.diagnostics();

        assertThat(diagnostics.generatedAt()).isNotNull();
        assertThat(diagnostics.registeredStrategies()).isEqualTo(6);
        assertThat(diagnostics.registeredSkills()).isEqualTo(2);
        assertThat(diagnostics.executableSkills()).isEqualTo(1);
        assertThat(diagnostics.registeredTools()).isEqualTo(2);

        List<ExecutionStrategyStatusDto> strategies = diagnostics.strategies();
        assertThat(strategies).hasSize(6);
        assertThat(strategies.get(0).mode()).isEqualTo("SINGLE");
        assertThat(strategies.get(0).registered()).isTrue();
        assertThat(strategies.get(0).className()).isEqualTo(TestStrategy.class.getName());

        List<ExecutionStrategyStatusDto> registered = strategies.stream()
                .filter(ExecutionStrategyStatusDto::registered)
                .toList();
        assertThat(registered).extracting(ExecutionStrategyStatusDto::mode)
                .containsExactlyInAnyOrder("SINGLE", "SEQUENTIAL");

        List<ExecutionStrategyStatusDto> unregistered = strategies.stream()
                .filter(s -> !s.registered())
                .toList();
        assertThat(unregistered).extracting(ExecutionStrategyStatusDto::className)
                .allMatch(name -> name == null);

        List<ExecutionSkillStatusDto> skills = diagnostics.skills();
        assertThat(skills).hasSize(2);

        ExecutionSkillStatusDto firstSkill = skills.get(0);
        assertThat(firstSkill.name()).isEqualTo("policy-compliance");
        assertThat(firstSkill.executable()).isTrue();
        assertThat(firstSkill.requiredTools()).containsExactly("policy-constraint");
        assertThat(firstSkill.missingTools()).isEmpty();
        assertThat(firstSkill.signals()).containsExactly("POLICY_COMPLIANCE");

        ExecutionSkillStatusDto secondSkill = skills.get(1);
        assertThat(secondSkill.name()).isEqualTo("risk-signal-synthesis");
        assertThat(secondSkill.executable()).isFalse();
        assertThat(secondSkill.missingTools()).containsExactly("policy-constraint");

        List<ExecutionToolStatusDto> tools = diagnostics.tools();
        assertThat(tools).hasSize(2);
        assertThat(tools.get(0).name()).isEqualTo("policy-constraint");
        assertThat(tools.get(0).signals()).containsExactly("POLICY_COMPLIANCE");
        assertThat(tools.get(1).name()).isEqualTo("scenario-history");
        assertThat(tools.get(1).signals()).containsExactly("TRACEABILITY");
    }

    @Test
    void returnsEmptyDiagnosticsWhenNoComponentsAreRegistered() {
        StrategyResolver emptyResolver = new StrategyResolver(List.of());
        AiAgentTestingStructureService emptyService = new AiAgentTestingStructureService(
                skillRegistry,
                toolRegistry,
                executionService,
                emptyResolver
        );

        when(skillRegistry.all()).thenReturn(List.of());
        when(toolRegistry.all()).thenReturn(List.of());

        ExecutionDiagnosticsDto diagnostics = emptyService.diagnostics();

        assertThat(diagnostics.registeredStrategies()).isEqualTo(6);
        assertThat(diagnostics.registeredSkills()).isZero();
        assertThat(diagnostics.executableSkills()).isZero();
        assertThat(diagnostics.registeredTools()).isZero();
        assertThat(diagnostics.strategies()).extracting(ExecutionStrategyStatusDto::registered)
                .containsOnly(false);
    }

    private static class TestStrategy implements AiAgentTestingExecutionStrategy {

        private final AiAgentTestingExecutionMode mode;

        private TestStrategy(AiAgentTestingExecutionMode mode) {
            this.mode = mode;
        }

        @Override
        public AiAgentTestingExecutionMode getMode() {
            return mode;
        }

        @Override
        public Mono<AiAgentTestingExecutionReport> execute(AiAgentTestingContext context, AiAgentTestingExecutionPlan plan) {
            return Mono.empty();
        }
    }

    private static class TestSkill implements AiAgentTestingSkill {

        private final String name;
        private final String description;
        private final AgentTestingDomain domain;
        private final Set<QualitySignal> signals;
        private final Set<String> requiredTools;

        private TestSkill(
                String name,
                String description,
                AgentTestingDomain domain,
                Set<QualitySignal> signals,
                Set<String> requiredTools
        ) {
            this.name = name;
            this.description = description;
            this.domain = domain;
            this.signals = signals;
            this.requiredTools = requiredTools;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public String getDescription() {
            return description;
        }

        @Override
        public AgentTestingDomain getDomain() {
            return domain;
        }

        @Override
        public Set<QualitySignal> getSignals() {
            return signals;
        }

        @Override
        public Set<String> getRequiredTools() {
            return requiredTools;
        }

        @Override
        public Mono<AiAgentTestingSkillResult> execute(
                AiAgentTestingContext context,
                Map<String, AiAgentTestingTool<?, ?>> tools
        ) {
            return Mono.just(AiAgentTestingSkillResult.failure(name, "not used"));
        }
    }

    private static class TestTool implements AiAgentTestingTool<Void, String> {

        private final String name;
        private final String description;
        private final Set<QualitySignal> signals;

        private TestTool(String name, String description, Set<QualitySignal> signals) {
            this.name = name;
            this.description = description;
            this.signals = signals;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public String getDescription() {
            return description;
        }

        @Override
        public Set<QualitySignal> getSignals() {
            return signals;
        }

        @Override
        public String execute(Void input) {
            return "ok";
        }
    }
}
