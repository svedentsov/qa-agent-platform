package com.svedentsov.qa.agent.ux.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.ux.model.AgentCommand;
import com.svedentsov.qa.agent.ux.model.SimulationReport;
import com.svedentsov.qa.agent.ux.tools.PlaywrightActionService;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.publisher.MonoSink;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.UX_UI, tags = {"e2e", "simulation", "playwright", "browser-automation"})
@RequiredArgsConstructor
public class UserBehaviorSimulatorAgent implements ToolAgent {

    private final PlaywrightActionService playwrightService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private static final int MAX_STEPS = 10;

    @Override
    public String getName() {
        return "user-behavior-simulator";
    }

    @Override
    public String getDescription() {
        return "Симулирует E2E-сценарий, управляя браузером на основе высокоуровневой цели.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("startUrl") && context.payload().containsKey("goal");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String startUrl = (String) context.payload().get("startUrl");
        String goal = (String) context.payload().get("goal");

        if (isDryRun(context.payload())) {
            SimulationReport report = new SimulationReport(
                    goal,
                    List.of(),
                    "SUCCESS",
                    "Dry run: browser simulation request validated without launching Playwright."
            );
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    report.summary(),
                    Map.of(
                            "simulationReport", report,
                            "dryRun", true,
                            "startUrl", startUrl
                    )
            ));
        }

        return Mono.usingWhen(
                Mono.fromCallable(() -> {
                    log.info("Создание нового изолированного сеанса Playwright для симуляции...");
                    Playwright playwright = Playwright.create();
                    return playwright.chromium().launch();
                }),
                browser -> {
                    Page page = browser.newPage();
                    playwrightService.goTo(page, startUrl);
                    return Mono.create(sink -> runNextStep(goal, new ArrayList<>(), 0, page, sink));
                },
                browser -> Mono.fromRunnable(() -> {
                    log.info("Симуляция завершена. Закрытие сеанса...");
                    browser.close();
                })
        );
    }

    private void runNextStep(String goal, List<AgentCommand> history, int step, Page page, MonoSink<AgentResult> sink) {
        if (step >= MAX_STEPS) {
            finishSimulation(goal, history, "FAILURE", "Достигнут максимальный лимит шагов.", sink);
            return;
        }
        String dom = playwrightService.getDom(page);
        promptService.renderAsync("userBehaviorSimulatorPrompt", Map.of(
                "goal", goal, "history", history, "current_dom", dom
        )).flatMap(promptString -> {
            return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true);
        }).subscribe(
                tuple -> {
                    String llmResponse = tuple.getT1();
                    try {
                        AgentCommand command = parseLlmResponse(llmResponse);
                        history.add(command);
                        executeCommand(page, command);

                        if ("finish".equalsIgnoreCase(command.command())) {
                            finishSimulation(goal, history, "SUCCESS", command.thought(), sink);
                        } else {
                            runNextStep(goal, history, step + 1, page, sink);
                        }
                    } catch (Exception e) {
                        log.error("Ошибка на шаге {} симуляции: {}", step, e.getMessage(), e);
                        finishSimulation(goal, history, "FAILURE", "Ошибка выполнения: " + e.getMessage(), sink);
                    }
                },
                error -> {
                    log.error("Ошибка при вызове LLM на шаге {}: {}", step, error.getMessage(), error);
                    finishSimulation(goal, history, "FAILURE", "Ошибка AI: " + error.getMessage(), sink);
                }
        );
    }

    private void executeCommand(Page page, AgentCommand command) {
        Map<String, Object> args = command.arguments();
        switch (command.command().toLowerCase()) {
            case "click" -> playwrightService.click(page, (String) args.get("selector"));
            case "fill" -> playwrightService.fill(page, (String) args.get("selector"), (String) args.get("text"));
            case "assert" ->
                    playwrightService.assertText(page, (String) args.get("selector"), (String) args.get("text"));
            case "finish" -> { /* No-op */ }
            default -> throw new IllegalArgumentException("Неизвестная команда: " + command.command());
        }
    }

    private void finishSimulation(String goal, List<AgentCommand> history, String outcome, String summary, MonoSink<AgentResult> sink) {
        SimulationReport report = new SimulationReport(goal, history, outcome, summary);
        AgentResult result = new AgentResult(getName(), "SUCCESS".equals(outcome) ? AgentResult.Status.SUCCESS : AgentResult.Status.FAILURE, summary, Map.of("simulationReport", report));
        sink.success(result);
    }

    private AgentCommand parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, AgentCommand.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("User Simulator LLM вернул невалидный JSON.", e);
        }
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return Boolean.TRUE.equals(value) || "true".equalsIgnoreCase(String.valueOf(value));
    }
}
