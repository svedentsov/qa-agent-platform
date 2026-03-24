package com.svedentsov.rag.agent.testanalysis.domain;

import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.agent.ToolAgent;
import com.svedentsov.rag.agent.openapi.tools.OpenApiParser;
import com.svedentsov.rag.shared.llm.LlmClient;
import com.svedentsov.rag.shared.llm.ModelCapability;
import com.svedentsov.rag.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class ContractTestGeneratorAgent implements ToolAgent {

    private final OpenApiParser openApiParser;
    private final LlmClient llmClient;
    private final PromptService promptService;

    @Override
    public String getName() {
        return "contract-test-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует Java/RestAssured API-тест на основе OpenAPI спецификации.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return (context.payload().containsKey("openApiContent") || context.payload().containsKey("specUrl"))
                && context.payload().containsKey("endpointName");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String openApiContent = (String) context.payload().get("openApiContent");
        String specUrl = (String) context.payload().get("specUrl");
        String endpointName = (String) context.payload().get("endpointName");

        String endpointDetails = (specUrl != null)
                ? openApiParser.extractEndpointDetails(openApiParser.parseFromUrl(specUrl), endpointName)
                : openApiParser.extractEndpointDetails(openApiParser.parseFromContent(openApiContent), endpointName);

        if (endpointDetails.startsWith("Детали для эндпоинта")) {
            return Mono.just(new AgentResult(getName(), AgentResult.Status.FAILURE, endpointDetails, Map.of()));
        }
        return promptService.renderAsync("contractTestGeneratorPrompt", Map.of("endpoint_details", endpointDetails))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                .map(generatedCode -> {
                    log.info("Успешно сгенерирован API-тест для эндпоинта '{}'", endpointName);
                    String summary = "API-тест для '" + endpointName + "' успешно сгенерирован.";
                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "generatedTestCode", generatedCode.getT1(),
                                    "language", "java",
                                    "framework", "RestAssured"
                            )
                    );
                });
    }
}
