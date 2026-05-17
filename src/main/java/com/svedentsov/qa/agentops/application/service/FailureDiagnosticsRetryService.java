package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.FailureDiagnosticsRetryRequest;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.FailureDiagnosticsRetryResponse;
import com.svedentsov.qa.agentops.domain.failurediagnostics.repository.FailureDiagnosticsReadRepository;
import com.svedentsov.qa.agentops.domain.failurediagnostics.repository.FailureDiagnosticsReadRepository.ScenarioDetailsRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FailureDiagnosticsRetryService {

    private static final String RETRY_FAILED_SCENARIO = "failed_scenario";
    private static final String RETRY_ENTIRE_RUN = "entire_run";
    private static final String MODE_SAME_CONFIGURATION = "same_configuration";
    private static final String MODE_LATEST_MODEL_VERSION = "latest_model_version";
    private static final String MODE_LATEST_SCENARIO_DEFINITION = "latest_scenario_definition";

    private final FailureDiagnosticsReadRepository readRepository;
    private final SupportQualityService supportQualityService;

    public Mono<FailureDiagnosticsRetryResponse> retry(UUID sourceRunId, FailureDiagnosticsRetryRequest request) {
        if (sourceRunId == null) {
            return Mono.error(new IllegalArgumentException("runId обязателен"));
        }
        String retryFrom = normalized(request == null ? null : request.retryFrom(), RETRY_FAILED_SCENARIO);
        String mode = normalized(request == null ? null : request.mode(), MODE_SAME_CONFIGURATION);
        validateRetryFrom(retryFrom);
        validateMode(mode);
        return readRepository.findScenarioForRun(sourceRunId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Support-quality прогон не найден: " + sourceRunId)))
                .flatMap(source -> supportQualityService.startRun(buildRequest(source, mode, request))
                        .map(response -> FailureDiagnosticsRetryResponse.builder()
                                .runId(response.runId())
                                .status(response.status())
                                .scorecardId(response.scorecardId())
                                .diagnosticsPath("/agentops/failure-diagnostics?runId=" + response.runId())
                                .build()));
    }

    private SupportQualityRunRequest buildRequest(
            ScenarioDetailsRow source,
            String mode,
            FailureDiagnosticsRetryRequest request
    ) {
        UUID modelVersionId = MODE_LATEST_MODEL_VERSION.equals(mode) ? null : source.modelVersionId();
        return SupportQualityRunRequest.builder()
                .projectId(source.projectId())
                .packageCode(source.packageCode())
                .modelVersionId(modelVersionId)
                .environment(source.environment())
                .agentName(source.agentName())
                .agentLevel(source.agentLevel())
                .language(source.language())
                .modelName(source.modelName())
                .temperature(source.temperature())
                .createdBy(firstNonBlank(request == null ? null : request.createdBy(), "failure-diagnostics"))
                .build();
    }

    private void validateRetryFrom(String retryFrom) {
        if (RETRY_FAILED_SCENARIO.equals(retryFrom) || RETRY_ENTIRE_RUN.equals(retryFrom)) {
            return;
        }
        if ("failed_step".equals(retryFrom)) {
            throw new IllegalArgumentException("Повтор с конкретного шага недоступен, пока формальные шаги прогона не включены.");
        }
        throw new IllegalArgumentException("Неподдерживаемое значение retryFrom: " + retryFrom);
    }

    private void validateMode(String mode) {
        if (MODE_SAME_CONFIGURATION.equals(mode)
                || MODE_LATEST_MODEL_VERSION.equals(mode)
                || MODE_LATEST_SCENARIO_DEFINITION.equals(mode)) {
            return;
        }
        throw new IllegalArgumentException("Неподдерживаемый режим повтора: " + mode);
    }

    private String normalized(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim().toLowerCase(Locale.ROOT);
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
