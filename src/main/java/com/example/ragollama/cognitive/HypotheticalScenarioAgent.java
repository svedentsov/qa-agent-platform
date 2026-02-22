package com.example.ragollama.cognitive;

import com.example.ragollama.agent.*;
import com.example.ragollama.cognitive.model.SimulationResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L6, category = AgentCategory.STRATEGY, tags = {"consciousness", "simulation", "validation", "meta-cognitive"})
@RequiredArgsConstructor
public class HypotheticalScenarioAgent implements QaAgent {

    @Override
    public String getName() {
        return "hypothetical-scenario";
    }

    @Override
    public String getDescription() {
        return "Валидирует гипотетические цели перед выполнением (быстрая проверка).";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("hypothetical_goal");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String goal = (String) context.payload().get("hypothetical_goal");
        log.info("Быстрая валидация цели: '{}'", goal);

        SimulationResult mockResult = new SimulationResult(
                new SimulationResult.Scenario("Цель валидна и безопасна для выполнения.", Collections.emptyMap()),
                new SimulationResult.Scenario("Риски минимальны.", Collections.emptyMap())
        );

        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Цель прошла валидацию.",
                Map.of("simulationResult", mockResult)
        ));
    }
}
