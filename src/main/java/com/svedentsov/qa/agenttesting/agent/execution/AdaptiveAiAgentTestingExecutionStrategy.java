package com.svedentsov.qa.agenttesting.agent.execution;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingExecutionReport;
import com.svedentsov.qa.agenttesting.agent.config.AiAgentTestingExecutionProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Locale;

@Component
@Slf4j
public class AdaptiveAiAgentTestingExecutionStrategy extends AbstractAiAgentTestingExecutionStrategy {

    private final SequentialAiAgentTestingExecutionStrategy sequential;
    private final CombinedAiAgentTestingExecutionStrategy combined;
    private final SingleAiAgentTestingExecutionStrategy single;
    private final AutoAiAgentTestingExecutionStrategy auto;
    private final BatchAiAgentTestingExecutionStrategy batch;
    private final AiAgentTestingExecutionProperties executionProperties;

    public AdaptiveAiAgentTestingExecutionStrategy(
            SequentialAiAgentTestingExecutionStrategy delegate,
            CombinedAiAgentTestingExecutionStrategy combined,
            SingleAiAgentTestingExecutionStrategy single,
            AutoAiAgentTestingExecutionStrategy auto,
            BatchAiAgentTestingExecutionStrategy batch,
            AiAgentTestingExecutionProperties executionProperties) {
        this.sequential = delegate;
        this.combined = combined;
        this.single = single;
        this.auto = auto;
        this.batch = batch;
        this.executionProperties = executionProperties;
    }

    @Override
    public AiAgentTestingExecutionMode getMode() {
        return AiAgentTestingExecutionMode.ADAPTIVE;
    }

    @Override
    public Mono<AiAgentTestingExecutionReport> execute(AiAgentTestingContext context, AiAgentTestingExecutionPlan plan) {
        boolean hasBaseline = context != null && context.baseline() != null && !context.baseline().isEmpty();
        List<String> skillNames = candidateSkills(
                context,
                plan.skillNames(),
                defaultSkillNames(hasBaseline),
                executionProperties.adaptiveCandidateLimitOrDefault()
        );

        Decision decision = detectMode(context, skillNames);
        AiAgentTestingExecutionMode targetMode = decision.mode();
        AiAgentTestingExecutionPlan delegatedPlan = planFor(targetMode, skillNames, plan.failFast());

        log.debug("Адаптивная стратегия выбрала режим {} для агента {} (причина: {})",
                targetMode,
                context == null ? "unknown-agent" : context.agentName(),
                decision.reason()
        );

        return switch (targetMode) {
            case SINGLE -> single.execute(context, delegatedPlan);
            case COMBINED -> combined.execute(context, delegatedPlan);
            case BATCH -> batch.execute(context, delegatedPlan);
            case AUTO -> auto.execute(context, delegatedPlan);
            case SEQUENTIAL -> sequential.execute(context, delegatedPlan);
            default -> sequential.execute(context, delegatedPlan);
        };
    }

    private Decision detectMode(AiAgentTestingContext context, List<String> skillNames) {
        AiAgentTestingContext safeContext = context == null
                ? new AiAgentTestingContext(
                        null,
                        "unknown-agent",
                        null,
                        null,
                        java.util.Map.of(),
                        java.util.Map.of(),
                        java.util.Map.of(),
                        java.util.Map.of(),
                        java.util.Map.of(),
                        java.util.Map.of(),
                        java.util.Map.of(),
                        java.util.Map.of(),
                        java.util.Map.of()
                )
                : context;

        Object analysisValue = safeContext.input("analysisType");
        String hint = (queryHint(safeContext.metadata()) + " " + inputHint(analysisValue == null ? "" : analysisValue.toString())).toLowerCase(Locale.ROOT);

        boolean hasQualityHint = hasQualitySignals(safeContext.qualityProfile());

        if (hint.contains("batch")) {
            return new Decision(AiAgentTestingExecutionMode.BATCH, "Подсказка указывает на пакетное выполнение");
        }
        if (hint.contains("single") || hint.contains("oracle") || hint.contains("policy")) {
            return new Decision(AiAgentTestingExecutionMode.SINGLE, "Подсказка указывает на одиночное выполнение");
        }
        if (hint.contains("combined") || (hint.contains("quality") && hasQualityHints(skillNames) && hasQualityHint)) {
            return new Decision(AiAgentTestingExecutionMode.COMBINED, "Подсказка указывает на комбинированное выполнение");
        }
        if (hint.contains("auto") || hint.contains("adaptive")) {
            return new Decision(AiAgentTestingExecutionMode.AUTO, "Подсказка запрашивает адаптивное или автономное выполнение");
        }

        if (skillNames.size() <= 2) {
            return new Decision(AiAgentTestingExecutionMode.SINGLE, "Короткий список навыков по умолчанию выполняется одиночно");
        }
        if (hasQualityHint) {
            return new Decision(AiAgentTestingExecutionMode.COMBINED, "Обнаружены сигналы качества");
        }

        return new Decision(AiAgentTestingExecutionMode.SEQUENTIAL, "Последовательная стратегия по умолчанию");
    }

    private AiAgentTestingExecutionPlan planFor(
            AiAgentTestingExecutionMode mode,
            List<String> skillNames,
            boolean failFast
    ) {
        return new AiAgentTestingExecutionPlan(mode, skillNames, failFast);
    }

    private record Decision(AiAgentTestingExecutionMode mode, String reason) {
    }
}

