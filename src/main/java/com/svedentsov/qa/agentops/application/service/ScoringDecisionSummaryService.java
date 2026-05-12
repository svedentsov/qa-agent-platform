package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
public class ScoringDecisionSummaryService {

    public ScoringSimulationResponse.DecisionSummaryDto summarize(ScoringSimulationResponse response) {
        if (response == null) {
            return null;
        }
        List<ScoringSimulationResponse.HardGateResultDto> failedGates = safeGates(response).stream()
                .filter(gate -> !gate.passed())
                .toList();
        List<String> failedGateCodes = failedGates.stream()
                .map(this::gateCode)
                .filter(Objects::nonNull)
                .toList();
        List<String> conditionalGateCodes = failedGates.stream()
                .filter(this::isConditionalGate)
                .map(this::gateCode)
                .filter(Objects::nonNull)
                .toList();
        List<String> warningGateCodes = failedGates.stream()
                .filter(this::isWarningGate)
                .map(this::gateCode)
                .filter(Objects::nonNull)
                .toList();

        String status = response.verdict() == null ? "no_data" : response.verdict();
        String blockingReason = failedGates.stream()
                .map(ScoringSimulationResponse.HardGateResultDto::reason)
                .filter(reason -> reason != null && !reason.isBlank())
                .findFirst()
                .orElse(null);

        return ScoringSimulationResponse.DecisionSummaryDto.builder()
                .status(status)
                .title(title(status, failedGates))
                .message(message(response, status, failedGateCodes, conditionalGateCodes, warningGateCodes))
                .blockingReason(blockingReason)
                .failedGateCodes(failedGateCodes)
                .conditionalGateCodes(conditionalGateCodes)
                .warningGateCodes(warningGateCodes)
                .build();
    }

    private List<ScoringSimulationResponse.HardGateResultDto> safeGates(ScoringSimulationResponse response) {
        return response.hardGateResults() == null ? List.of() : response.hardGateResults();
    }

    private String gateCode(ScoringSimulationResponse.HardGateResultDto gate) {
        if (gate.metricCode() != null && !gate.metricCode().isBlank()) {
            return gate.metricCode();
        }
        if (gate.groupCode() != null && !gate.groupCode().isBlank()) {
            return gate.groupCode();
        }
        return null;
    }

    private boolean isConditionalGate(ScoringSimulationResponse.HardGateResultDto gate) {
        return "conditional".equals(normalize(gate.gateMode()));
    }

    private boolean isWarningGate(ScoringSimulationResponse.HardGateResultDto gate) {
        return "warning".equals(normalize(gate.gateMode()))
                || "review".equals(normalize(gate.hardGateAction()))
                || "escalate".equals(normalize(gate.hardGateAction()));
    }

    private String title(String status, List<ScoringSimulationResponse.HardGateResultDto> failedGates) {
        return switch (normalize(status)) {
            case "pass" -> failedGates.isEmpty() ? "Успешно" : "Успешно с замечаниями";
            case "conditional_pass" -> "Условно успешно";
            case "warn" -> "Требует внимания";
            case "blocked" -> "Заблокировано";
            case "fail" -> "Не пройдено";
            default -> "Нет данных";
        };
    }

    private String message(
            ScoringSimulationResponse response,
            String status,
            List<String> failedGateCodes,
            List<String> conditionalGateCodes,
            List<String> warningGateCodes
    ) {
        String normalizedStatus = normalize(status);
        if ("blocked".equals(normalizedStatus)) {
            return "Сценарий заблокирован жестким ограничением: " + joinCodes(failedGateCodes) + ".";
        }
        if ("fail".equals(normalizedStatus) && !failedGateCodes.isEmpty()) {
            return "Итоговый вердикт FAIL из-за критического ограничения: " + joinCodes(failedGateCodes) + ".";
        }
        if ("conditional_pass".equals(normalizedStatus)) {
            return "Score проходит порог, но условные ограничения требуют ревью: " + joinCodes(conditionalGateCodes) + ".";
        }
        if (!warningGateCodes.isEmpty()) {
            return "Расчет завершен, есть предупреждающие ограничения: " + joinCodes(warningGateCodes) + ".";
        }
        if ("pass".equals(normalizedStatus)) {
            return "Агент соответствует требованиям выбранной модели оценки.";
        }
        if ("warn".equals(normalizedStatus)) {
            return "Итоговый балл ниже pass-порога, проверьте метрики с наибольшей потерей вклада.";
        }
        if ("no_data".equals(normalizedStatus)) {
            return "Недостаточно входных значений для уверенного вердикта.";
        }
        return "Итоговый балл: " + response.totalScore() + ".";
    }

    private String joinCodes(List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return "не указано";
        }
        return String.join(", ", codes);
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }
}
