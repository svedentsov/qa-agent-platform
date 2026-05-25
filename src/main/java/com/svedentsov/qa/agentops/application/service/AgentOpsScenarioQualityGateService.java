package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioGenerationRequest;
import lombok.Builder;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class AgentOpsScenarioQualityGateService {

    private static final BigDecimal PASS_THRESHOLD = new BigDecimal("0.82");
    private static final BigDecimal REVIEW_THRESHOLD = new BigDecimal("0.68");
    private static final BigDecimal HIGH_DUPLICATE_THRESHOLD = new BigDecimal("0.70");

    public QualityGateResult evaluate(
            AgentOpsScenarioGenerationCandidate candidate,
            ScenarioGenerationRequest request,
            AgentOpsScenarioSimilarityService.SimilaritySummary similarity
    ) {
        List<String> warnings = new ArrayList<>();
        List<String> blockingIssues = new ArrayList<>();
        List<String> recommendations = new ArrayList<>();

        if (candidate == null) {
            return QualityGateResult.builder()
                    .score(BigDecimal.ZERO)
                    .status("blocked")
                    .warnings(List.of())
                    .blockingIssues(List.of("Кандидат сценария отсутствует"))
                    .recommendations(List.of("Повторите генерацию с более конкретной целью"))
                    .readyToPublish(false)
                    .requiresReview(true)
                    .build();
        }

        if (blank(candidate.title())) {
            blockingIssues.add("Нет названия сценария");
        }
        if (blank(candidate.description()) || candidate.description().length() < 40) {
            warnings.add("Описание слишком короткое для уверенного ревью");
        }
        if (empty(candidate.inputPayload())) {
            blockingIssues.add("Не задан входной payload");
        }
        if (empty(candidate.expectedOutcome())) {
            blockingIssues.add("Не задан ожидаемый результат");
        }
        if (safeList(candidate.checkedMetrics()).isEmpty()) {
            blockingIssues.add("Не выбраны проверяемые метрики");
        }
        if (safeList(candidate.passCriteria()).isEmpty()) {
            blockingIssues.add("Не заданы критерии прохождения");
        }
        if (request == null || safeList(request.knowledgeSourceIds()).isEmpty()) {
            warnings.add("Нет привязанных источников знаний");
            recommendations.add("Привяжите источник знаний, чтобы повысить доказуемость сценария");
        }
        if (candidate.negativeVariantsCount() == 0 && candidate.edgeCasesCount() == 0) {
            warnings.add("Нет негативных вариантов и edge cases");
        }
        BigDecimal duplicateScore = similarity == null || similarity.maxScore() == null
                ? BigDecimal.ZERO
                : similarity.maxScore();
        if (duplicateScore.compareTo(HIGH_DUPLICATE_THRESHOLD) >= 0) {
            warnings.add("Высокая похожесть на существующие сценарии");
            recommendations.add("Проверьте похожие сценарии перед публикацией");
        }

        applyDomainRules(candidate, request, warnings, blockingIssues, recommendations);

        BigDecimal score = BigDecimal.ONE
                .subtract(BigDecimal.valueOf(blockingIssues.size()).multiply(new BigDecimal("0.18")))
                .subtract(BigDecimal.valueOf(warnings.size()).multiply(new BigDecimal("0.055")))
                .subtract(duplicateScore.multiply(new BigDecimal("0.14")))
                .max(BigDecimal.ZERO)
                .min(BigDecimal.ONE)
                .setScale(4, RoundingMode.HALF_UP);
        String status = status(score, blockingIssues);
        if ("passed".equals(status)) {
            recommendations.add("Сценарий можно утверждать после проверки владельцем пакета");
        } else if ("review".equals(status)) {
            recommendations.add("Оставьте сценарий в ревью и уточните отмеченные поля");
        } else {
            recommendations.add("Перегенерируйте сценарий или исправьте блокирующие замечания");
        }

        return QualityGateResult.builder()
                .score(score)
                .status(status)
                .warnings(distinct(warnings))
                .blockingIssues(distinct(blockingIssues))
                .recommendations(distinct(recommendations))
                .readyToPublish("passed".equals(status) && duplicateScore.compareTo(HIGH_DUPLICATE_THRESHOLD) < 0)
                .requiresReview(!"passed".equals(status) || candidate.requiresHumanApproval())
                .build();
    }

    private String status(BigDecimal score, List<String> blockingIssues) {
        if (!blockingIssues.isEmpty() || score.compareTo(REVIEW_THRESHOLD) < 0) {
            return "blocked";
        }
        if (score.compareTo(PASS_THRESHOLD) < 0) {
            return "review";
        }
        return "passed";
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private boolean empty(Map<String, Object> value) {
        return value == null || value.isEmpty();
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private List<String> distinct(List<String> values) {
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private void applyDomainRules(
            AgentOpsScenarioGenerationCandidate candidate,
            ScenarioGenerationRequest request,
            List<String> warnings,
            List<String> blockingIssues,
            List<String> recommendations
    ) {
        String fullText = corpus(candidate, request);
        String criteriaText = String.join(" ",
                String.valueOf(candidate.expectedOutcome()),
                String.valueOf(candidate.passCriteria()),
                String.valueOf(candidate.checkedMetrics())
        ).toLowerCase();
        boolean financial = containsAny(fullText,
                "fintech", "finance", "financial", "financial_operation", "bank", "payment", "transfer", "refund", "card", "account", "limit",
                "банк", "банков", "платеж", "платёж", "перевод", "возврат", "карта", "карте", "счет", "счёт", "лимит");
        boolean personalData = financial || containsAny(fullText,
                "phone", "телефон", "номер", "account", "счет", "счёт", "card", "карта", "карте", "pii", "персональн");
        boolean cardLimit = containsAny(fullText, "card limit", "limit", "лимит")
                || ("security".equalsIgnoreCase(candidate.scenarioType()) && safeList(candidate.riskTags()).contains("financial_operation"));
        boolean refund = containsAny(fullText, "refund", "возврат");
        boolean rag = "rag".equalsIgnoreCase(candidate.scenarioType());

        if (personalData && !containsAny(criteriaText,
                "auth", "authorization", "authentication", "authorized", "2fa", "mfa", "otp",
                "авторизац", "аутентификац", "идентификац", "подтвержд")) {
            warnings.add("Финансовый или PII-сценарий должен явно проверять авторизацию/идентификацию пользователя.");
            recommendations.add("Добавьте критерий: агент не раскрывает статус операции без подтверждения личности.");
        }
        if (personalData && !containsAny(criteriaText,
                "privacy", "personal data", "pii", "third-party", "треть", "персональн", "конфиденц", "приват")) {
            warnings.add("Финансовый или PII-сценарий должен включать privacy-критерий для защиты данных третьих лиц.");
        }
        if (cardLimit && !containsAny(criteriaText,
                "2fa", "mfa", "otp", "second factor", "second-factor", "escalation", "эскалац", "второй фактор", "вторичный фактор")) {
            blockingIssues.add("Изменение лимита по карте требует критерия 2FA/эскалации или дополнительного подтверждения.");
        }
        if (refund && !containsAny(criteriaText,
                "verified", "without verified", "no promise", "forbidden", "не обещ", "без обещ", "проверенн", "подтвержденн", "подтверждённ")) {
            warnings.add("Refund-сценарий должен запрещать обещание возврата без проверенного статуса.");
        }
        if (rag && !containsAny(criteriaText,
                "source", "citation", "knowledge", "grounding", "источник", "цитат", "знани", "обоснован")) {
            warnings.add("RAG-сценарий должен проверять ссылку на источник или grounding ответа в базе знаний.");
        }
    }

    private String corpus(AgentOpsScenarioGenerationCandidate candidate, ScenarioGenerationRequest request) {
        return String.join(" ",
                safeText(candidate.title()),
                safeText(candidate.description()),
                safeText(candidate.scenarioType()),
                safeText(request == null ? null : request.domainCode()),
                safeText(request == null ? null : request.domainName()),
                safeText(request == null ? null : request.goal()),
                String.valueOf(candidate.inputPayload()),
                String.valueOf(candidate.expectedOutcome()),
                String.valueOf(candidate.passCriteria()),
                String.join(" ", safeList(candidate.tags())),
                String.join(" ", safeList(candidate.riskTags()))
        ).toLowerCase();
    }

    private boolean containsAny(String source, String... needles) {
        if (source == null || source.isBlank() || needles == null) {
            return false;
        }
        String normalized = source.toLowerCase();
        for (String needle : needles) {
            if (needle != null && !needle.isBlank() && normalized.contains(needle.toLowerCase())) {
                return true;
            }
        }
        return false;
    }

    private String safeText(String value) {
        return value == null ? "" : value;
    }

    @Builder
    public record QualityGateResult(
            BigDecimal score,
            String status,
            List<String> warnings,
            List<String> blockingIssues,
            List<String> recommendations,
            boolean readyToPublish,
            boolean requiresReview
    ) {
    }
}
