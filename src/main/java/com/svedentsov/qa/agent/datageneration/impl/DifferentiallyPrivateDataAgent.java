package com.svedentsov.qa.agent.datageneration.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.datageneration.domain.DataProfilerService;
import com.svedentsov.qa.agent.datageneration.domain.DifferentialPrivacyService;
import com.svedentsov.qa.agent.datageneration.model.DataProfile;
import com.svedentsov.qa.agent.datageneration.model.SyntheticDataReport;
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
public class DifferentiallyPrivateDataAgent implements ToolAgent {

    private final DataProfilerService profilerService;
    private final DifferentialPrivacyService dpService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "dp-synthetic-data-generator";
    }

    @Override
    public String getDescription() {
        return "Создает статистически-релевантные синтетические данные с гарантиями дифференциальной приватности (DP).";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("sourceSqlQuery");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String sql = (String) context.payload().get("sourceSqlQuery");
        Integer count = toInteger(context.payload().get("recordCount"), 10);
        Double epsilon = toDouble(context.payload().get("epsilon"), 1.0);

        return Mono.fromCallable(() -> profilerService.profile(sql))
                .subscribeOn(Schedulers.boundedElastic())
                .map(sourceProfile -> {
                    DataProfile privateProfile = dpService.privatize(sourceProfile, epsilon);
                    return Map.entry(sourceProfile, privateProfile);
                })
                .flatMap(profiles -> {
                    try {
                        String privateProfileJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(profiles.getValue());
                        return promptService.renderAsync("dpSyntheticDataGeneratorPrompt", Map.of(
                                        "private_profile_json", privateProfileJson,
                                        "record_count", count
                                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                                .map(tuple -> parseLlmResponse(tuple.getT1()))
                                .map(syntheticData -> new AgentResult(
                                        getName(),
                                        AgentResult.Status.SUCCESS,
                                        "Синтетические данные (DP) успешно сгенерированы.",
                                        Map.of("report", new SyntheticDataReport(
                                                syntheticData.size(),
                                                profiles.getKey(),
                                                profiles.getValue(),
                                                syntheticData
                                        ))
                                ));
                    } catch (JsonProcessingException e) {
                        return Mono.error(new ProcessingException("Ошибка сериализации приватного профиля", e));
                    }
                });
    }

    private Integer toInteger(Object value, Integer defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        return Integer.parseInt(value.toString());
    }

    private Double toDouble(Object value, Double defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        return Double.parseDouble(value.toString());
    }

    private List<Map<String, Object>> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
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
            throw new ProcessingException("DP Data Generator LLM JSON must be an array or object.");
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от DP Data Generator LLM: {}", jsonResponse, e);
            throw new ProcessingException("DP Data Generator LLM вернул невалидный JSON.", e);
        }
    }
}
