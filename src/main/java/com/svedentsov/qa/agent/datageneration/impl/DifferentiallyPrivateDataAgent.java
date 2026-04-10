package com.svedentsov.qa.agent.datageneration.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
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
        Integer count = (Integer) context.payload().get("recordCount");
        Double epsilon = (Double) context.payload().get("epsilon");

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

    private List<Map<String, Object>> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от DP Data Generator LLM: {}", jsonResponse, e);
            throw new ProcessingException("DP Data Generator LLM вернул невалидный JSON.", e);
        }
    }
}
