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

import java.util.ArrayList;
import java.util.LinkedHashMap;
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
    private static final String EXPECTED_TEXT_KEY = "expectedText";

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
        Map<String, Object> payload = context.payload();
        String startUrl = (String) payload.get("startUrl");
        String goal = (String) payload.get("goal");
        String expectedText = asText(payload.get(EXPECTED_TEXT_KEY));

        if (isDryRun(payload)) {
            String dryRunSummary = "Dry run: browser simulation request validated without launching Playwright.";
            SimulationReport report = new SimulationReport(
                    goal,
                    List.of(),
                    "SUCCESS",
                    formatSimulationSummary("SUCCESS", 0, dryRunSummary)
            );
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("simulationReport", report);
            details.put("dryRun", true);
            details.put("startUrl", startUrl);
            return Mono.just(resultFromReport(report, details));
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
                    if (expectedText != null) {
                        return Mono.fromCallable(() -> runExpectedTextSimulation(goal, page, expectedText, startUrl));
                    }
                    return runNextStep(goal, new ArrayList<>(), 0, page);
                },
                browser -> Mono.fromRunnable(() -> {
                    log.info("Симуляция завершена. Закрытие сеанса...");
                    browser.close();
                })
        );
    }

    private Mono<AgentResult> runNextStep(String goal, List<AgentCommand> history, int step, Page page) {
        if (step >= MAX_STEPS) {
            return Mono.just(finishSimulation(
                    goal, history, "FAILURE", "Достигнут максимальный лимит шагов."));
        }
        return Mono.defer(() -> {
            String dom = playwrightService.getDom(page);
            return promptService.renderAsync("userBehaviorSimulatorPrompt", Map.of(
                            "goal", goal, "history", history, "current_dom", dom
                    ))
                    .flatMap(promptString -> llmClient.callChat(
                            new Prompt(promptString), ModelCapability.BALANCED, true))
                    .flatMap(tuple -> {
                    String llmResponse = tuple.getT1();
                    try {
                        AgentCommand command = parseLlmResponse(llmResponse);
                        history.add(command);
                        executeCommand(page, command);

                        if ("finish".equalsIgnoreCase(command.command())) {
                            return Mono.just(finishSimulation(
                                    goal, history, "SUCCESS", command.thought()));
                        }
                        return runNextStep(goal, history, step + 1, page);
                    } catch (Exception e) {
                        log.error("Ошибка на шаге {} симуляции: {}", step, e.getMessage(), e);
                        return Mono.just(finishSimulation(
                                goal, history, "FAILURE", "Ошибка выполнения: " + e.getMessage()));
                    }
                    })
                    .onErrorResume(error -> {
                        log.error("Ошибка при вызове LLM на шаге {}: {}", step, error.getMessage(), error);
                        return Mono.just(finishSimulation(
                                goal, history, "FAILURE", "Ошибка AI: " + error.getMessage()));
                    });
        });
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

    private AgentResult finishSimulation(String goal, List<AgentCommand> history, String outcome, String summary) {
        SimulationReport report = new SimulationReport(goal, history, outcome,
                formatSimulationSummary(outcome, history == null ? 0 : history.size(), summary));
        return resultFromReport(report, Map.of("simulationReport", report));
    }

    private AgentResult runExpectedTextSimulation(String goal, Page page, String expectedText, String startUrl) {
        playwrightService.assertText(page, "body", expectedText);
        AgentCommand assertion = new AgentCommand(
                "assert",
                Map.of("selector", "body", "text", expectedText),
                "Expected text is visible on the page."
        );
        String assertionSummary = "Expected text '" + expectedText + "' is visible on " + startUrl + ".";
        SimulationReport report = new SimulationReport(
                goal,
                List.of(assertion),
                "SUCCESS",
                formatSimulationSummary("SUCCESS", 1, assertionSummary)
        );
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("simulationReport", report);
        details.put("startUrl", startUrl);
        details.put("expectedText", expectedText);
        details.put("deterministicAssertion", true);
        return resultFromReport(report, details);
    }

    private AgentResult resultFromReport(SimulationReport report, Map<String, Object> extraDetails) {
        Map<String, Object> details = new LinkedHashMap<>(extraDetails);
        details.put("finalOutcome", report.finalOutcome());
        details.put("stepCount", report.steps() == null ? 0 : report.steps().size());
        details.put("summary", report.summary());
        return new AgentResult(
                getName(),
                "SUCCESS".equals(report.finalOutcome()) ? AgentResult.Status.SUCCESS : AgentResult.Status.FAILURE,
                report.summary(),
                details
        );
    }

    private String formatSimulationSummary(String outcome, int stepCount, String summary) {
        String safeSummary = summary == null || summary.isBlank() ? "No summary provided." : summary;
        if (safeSummary.startsWith("Simulation completed: finalOutcome=")) {
            return safeSummary;
        }
        return "Simulation completed: finalOutcome=" + outcome
                + ", steps=" + stepCount
                + ", summary=" + safeSummary;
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

    private String asText(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }
}
