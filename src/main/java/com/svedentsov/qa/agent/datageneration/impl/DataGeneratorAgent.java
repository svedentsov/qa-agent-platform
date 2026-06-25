package com.svedentsov.qa.agent.datageneration.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.datageneration.domain.DataProfilerService;
import com.svedentsov.qa.agent.datageneration.model.GeneratedDataReport;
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
import reactor.core.scheduler.Schedulers;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataGeneratorAgent implements ToolAgent {

    private final DataProfilerService profilerService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "data-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует большие объемы синтетических данных, статистически идентичных исходному набору.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("sourceSqlQuery") && context.payload().containsKey("recordCount");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String sql = (String) context.payload().get("sourceSqlQuery");
        Integer count = (Integer) context.payload().get("recordCount");

        return Mono.fromCallable(() -> profilerService.profile(sql))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(sourceProfile -> {
                    try {
                        String profileJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(sourceProfile);
                        return promptService.renderAsync("dataGeneratorPrompt", Map.of(
                                        "data_profile_json", profileJson,
                                        "record_count", count
                                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                                .map(tuple -> parseLlmResponse(tuple.getT1()))
                                .map(syntheticData -> new AgentResult(
                                        getName(),
                                        AgentResult.Status.SUCCESS,
                                        "Синтетические данные успешно сгенерированы.",
                                        Map.of("report", new GeneratedDataReport(
                                                syntheticData.size(),
                                                sourceProfile,
                                                syntheticData
                                        ))
                                ));
                    } catch (JsonProcessingException e) {
                        return Mono.error(new ProcessingException("Ошибка сериализации профиля данных", e));
                    }
                });
    }

    private List<Map<String, Object>> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("DataGeneratorAgent received non-JSON LLM response. Returning empty synthetic dataset. Response: {}", jsonResponse);
                return List.of();
            }
            JsonNode root = objectMapper.readTree(cleanedJson);
            if (root.isArray()) {
                return objectMapper.convertValue(root, new TypeReference<>() {
                });
            }
            if (root.isObject()) {
                for (String fieldName : List.of("syntheticData", "data", "records", "items", "rows")) {
                    JsonNode candidate = root.get(fieldName);
                    if (candidate != null && candidate.isArray()) {
                        return objectMapper.convertValue(candidate, new TypeReference<>() {
                        });
                    }
                }
                Map<String, Object> singleRecord = objectMapper.convertValue(root, new TypeReference<>() {
                });
                return List.of(singleRecord);
            }
            throw new ProcessingException("Data Generator LLM JSON must be an array or object.");
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от Data Generator LLM: {}", jsonResponse, e);
            throw new ProcessingException("Data Generator LLM вернул невалидный JSON.", e);
        }
    }
}
