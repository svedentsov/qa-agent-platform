package com.example.ragollama.scaffolding;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * L5 Мета-Агент ("Исполнительный Оркестратор"), являющийся высшей точкой принятия
 * стратегических решений в системе.
 * <p>
 * Его задача — декомпозировать высокоуровневую бизнес-цель в вызов
 * одного или нескольких L4-конвейеров-оркестраторов.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L5)
@RequiredArgsConstructor
public class ExecutiveOrchestratorAgent implements ToolAgent {

    private final ObjectProvider<List<AgentPipeline>> pipelinesProvider;
    private final ObjectProvider<AgentOrchestratorService> orchestratorProvider;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    private record PipelineChoice(String pipelineName, Map<String, Object> arguments) {
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "executive-governor-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Анализирует бизнес-цель и делегирует ее выполнение подходящему L4-оркестратору.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("business_goal");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String goal = (String) context.payload().get("business_goal");
        String availablePipelines = getAvailableL4Pipelines();

        String promptString = promptService.render("zeusGovernorPrompt", Map.of(
                "business_goal", goal,
                "l4_pipelines", availablePipelines
        ));

        return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                .map(tuple -> tuple.getT1())
                .map(this::parseLlmResponse)
                .flatMap(choice -> {
                    log.info("Исполнительный Оркестратор выбрал конвейер '{}' для цели: '{}'", choice.pipelineName(), goal);
                    AgentContext pipelineContext = new AgentContext(choice.arguments());
                    // Лениво получаем оркестратор, чтобы избежать циклов
                    return orchestratorProvider.getObject().invoke(choice.pipelineName(), pipelineContext);
                })
                .map(results -> {
                    // Возвращаем результат последнего агента из вызванного конвейера
                    if (results.isEmpty()) {
                        return new AgentResult(getName(), AgentResult.Status.FAILURE, "Выбранный конвейер не вернул результата.", Map.of());
                    }
                    return results.getLast();
                });
    }

    private PipelineChoice parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new ProcessingException("ExecutiveOrchestratorAgent LLM вернул невалидный JSON.", e);
        }
    }

    private String getAvailableL4Pipelines() {
        return pipelinesProvider.getIfAvailable(List::of).stream()
                .filter(p -> p.getClass().isAnnotationPresent(AgentMetadata.class) &&
                        p.getClass().getAnnotation(AgentMetadata.class).level() == AgentLevel.L4)
                .map(AgentPipeline::getName)
                .collect(Collectors.joining(", "));
    }
}
