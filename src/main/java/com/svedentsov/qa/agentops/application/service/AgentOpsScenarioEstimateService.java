package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioBuilderDraftRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderEstimateResponse;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class AgentOpsScenarioEstimateService {

    private static final BigDecimal TOKENS_PER_MILLION = BigDecimal.valueOf(1_000_000);
    private static final BigDecimal BYTES_PER_TOKEN = BigDecimal.valueOf(4);
    private static final BigDecimal BYTES_PER_MEGABYTE = BigDecimal.valueOf(1024L * 1024L);

    public ScenarioBuilderEstimateResponse estimate(ScenarioBuilderDraftRequest request, int sampleCount) {
        return estimate(request, sampleCount, ModelPricing.zero(), TokenEstimate.empty());
    }

    public ScenarioBuilderEstimateResponse estimate(
            ScenarioBuilderDraftRequest request,
            int sampleCount,
            ModelPricing pricing,
            TokenEstimate tokenEstimate
    ) {
        ScenarioBuilderDraftRequest safeRequest = request == null ? ScenarioBuilderDraftRequest.builder().build() : request;
        ModelPricing safePricing = pricing == null ? ModelPricing.zero() : pricing;
        TokenEstimate safeTokenEstimate = tokenEstimate == null ? TokenEstimate.empty() : tokenEstimate;
        int examples = Math.max(0, number(safeRequest.testDataConfig(), "exampleCount", Math.max(0, sampleCount)));
        long inputTokensPerExample = Math.max(0, longNumber(
                safeRequest.testDataConfig(),
                "inputTokensPerExample",
                safeTokenEstimate.inputTokensPerExample()
        ));
        long outputTokensPerExample = Math.max(0, longNumber(
                safeRequest.testDataConfig(),
                "outputTokensPerExample",
                safeTokenEstimate.outputTokensPerExample()
        ));
        long inputTokens = examples * inputTokensPerExample;
        long outputTokens = examples * outputTokensPerExample;
        BigDecimal inputCost = BigDecimal.valueOf(inputTokens)
                .multiply(safePricing.inputUsdPerMillionTokens())
                .divide(TOKENS_PER_MILLION, 4, RoundingMode.HALF_UP);
        BigDecimal outputCost = BigDecimal.valueOf(outputTokens)
                .multiply(safePricing.outputUsdPerMillionTokens())
                .divide(TOKENS_PER_MILLION, 4, RoundingMode.HALF_UP);
        BigDecimal storageMb = Boolean.FALSE.equals(safeRequest.saveArtifacts())
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(inputTokens + outputTokens)
                .multiply(BYTES_PER_TOKEN)
                .divide(BYTES_PER_MEGABYTE, 1, RoundingMode.HALF_UP);
        BigDecimal storageCost = decimal(safeRequest.pipelineConfig(), "artifactStorageCostUsd", BigDecimal.ZERO)
                .setScale(4, RoundingMode.HALF_UP);
        BigDecimal otherCost = decimal(safeRequest.pipelineConfig(), "otherOperationsCostUsd", BigDecimal.ZERO)
                .setScale(4, RoundingMode.HALF_UP);
        BigDecimal totalCost = inputCost.add(outputCost).add(storageCost).add(otherCost).setScale(2, RoundingMode.HALF_UP);

        int dataMinutes = Math.max(0, number(safeRequest.pipelineConfig(), "dataPreparationMinutes", 0));
        int agentMinutes = Math.max(0, number(safeRequest.pipelineConfig(), "agentExecutionMinutes", 0));
        int validationMinutes = Math.max(0, number(safeRequest.pipelineConfig(), "validationMinutes", 0));
        int otherMinutes = Math.max(0, number(safeRequest.pipelineConfig(), "otherOperationsMinutes", 0));

        return ScenarioBuilderEstimateResponse.builder()
                .currency("USD")
                .estimatedCostUsd(totalCost)
                .inputTokens(inputTokens)
                .outputTokens(outputTokens)
                .inputTokensCostUsd(inputCost)
                .outputTokensCostUsd(outputCost)
                .artifactStorageMb(storageMb)
                .artifactStorageCostUsd(storageCost)
                .otherOperationsCostUsd(otherCost)
                .totalDurationMinutes(dataMinutes + agentMinutes + validationMinutes + otherMinutes)
                .dataPreparationMinutes(dataMinutes)
                .agentExecutionMinutes(agentMinutes)
                .validationMinutes(validationMinutes)
                .otherOperationsMinutes(otherMinutes)
                .risks(risks(safeRequest, examples, totalCost, safePricing, inputTokensPerExample, outputTokensPerExample))
                .build();
    }

    private List<ScenarioBuilderEstimateResponse.RiskDto> risks(
            ScenarioBuilderDraftRequest request,
            int examples,
            BigDecimal totalCost,
            ModelPricing pricing,
            long inputTokensPerExample,
            long outputTokensPerExample
    ) {
        List<ScenarioBuilderEstimateResponse.RiskDto> risks = new ArrayList<>();
        if (examples >= 1_000 || totalCost.compareTo(BigDecimal.ONE) >= 0) {
            risks.add(risk("dataset-cost", "Высокая стоимость при росте датасета", "MEDIUM",
                    "Количество примеров и выбранная модель заметно влияют на бюджет запуска."));
        }
        if (request.qualityThreshold() != null && request.qualityThreshold().compareTo(BigDecimal.valueOf(90)) >= 0) {
            risks.add(risk("confidence-boundary", "Возможна низкая уверенность на пограничных примерах", "LOW",
                    "Порог качества высокий, поэтому граничные примеры могут потребовать ручного просмотра."));
        }
        if (request.knowledgeSourceId() == null) {
            risks.add(risk("knowledge-source", "Источник знаний не выбран", "MEDIUM",
                    "Качество RAG/контрактной проверки будет зависеть от контекста по умолчанию."));
        }
        if (pricing.inputUsdPerMillionTokens().signum() == 0 && pricing.outputUsdPerMillionTokens().signum() == 0) {
            risks.add(risk("model-pricing-missing", "Тариф модели не настроен", "LOW",
                    "Стоимость токенов считается нулевой, потому что в конфигурации не найден тариф выбранной модели."));
        }
        if (examples > 0 && inputTokensPerExample == 0 && outputTokensPerExample == 0) {
            risks.add(risk("token-estimate-missing", "Нет данных для оценки токенов", "LOW",
                    "Оценка токенов не рассчитана: выберите пакет с активными сценариями или задайте токены на пример в настройках тестовых данных."));
        }
        if (Boolean.TRUE.equals(request.compareWithBaseline()) && request.baselineId() == null) {
            risks.add(risk("baseline-missing", "Эталон не выбран", "MEDIUM",
                    "Шаг сравнения будет пропущен или выполнен без эталонной версии."));
        }
        return risks;
    }

    private ScenarioBuilderEstimateResponse.RiskDto risk(String code, String title, String severity, String description) {
        return ScenarioBuilderEstimateResponse.RiskDto.builder()
                .code(code)
                .title(title)
                .severity(severity)
                .description(description)
                .build();
    }

    private BigDecimal decimal(Map<String, Object> source, String key, BigDecimal fallback) {
        if (source == null || !source.containsKey(key)) {
            return fallback;
        }
        Object value = source.get(key);
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof String text) {
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private int number(Map<String, Object> source, String key, int fallback) {
        if (source == null || !source.containsKey(key)) {
            return fallback;
        }
        Object value = source.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private long longNumber(Map<String, Object> source, String key, long fallback) {
        if (source == null || !source.containsKey(key)) {
            return fallback;
        }
        Object value = source.get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    public record ModelPricing(
            BigDecimal inputUsdPerMillionTokens,
            BigDecimal outputUsdPerMillionTokens
    ) {
        public ModelPricing {
            inputUsdPerMillionTokens = inputUsdPerMillionTokens == null ? BigDecimal.ZERO : inputUsdPerMillionTokens;
            outputUsdPerMillionTokens = outputUsdPerMillionTokens == null ? BigDecimal.ZERO : outputUsdPerMillionTokens;
        }

        public static ModelPricing zero() {
            return new ModelPricing(BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }

    public record TokenEstimate(
            long inputTokensPerExample,
            long outputTokensPerExample
    ) {
        public TokenEstimate {
            inputTokensPerExample = Math.max(0, inputTokensPerExample);
            outputTokensPerExample = Math.max(0, outputTokensPerExample);
        }

        public static TokenEstimate empty() {
            return new TokenEstimate(0, 0);
        }
    }
}
