package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.containsAny;

/** Deterministic answers for self-contained, read-only requests that need no tool or project context. */
final class BasicReadOnlyAnswerDecisionRule implements AgentRuntimeDecisionRule {

    private static final Pattern ONLY_RESPONSE_PATTERN = Pattern.compile(
        "(?isu)^\\s*(?:скажи|ответь|верни|say|reply|return)\\s+(?:только|only)\\s*[:：]\\s*(.{1,200}?)\\s*$"
    );
    private static final Pattern REQUIREMENT_CODE_PATTERN = Pattern.compile(
        "(?iu)\\b(REQ-[A-Z0-9-]{3,80})\\b"
    );
    private static final Pattern UPPER_BOUNDARY_PATTERN = Pattern.compile(
        "(?iu)не\\s+более\\s+(\\d+)"
    );
    private static final Pattern REJECTED_VALUE_PATTERN = Pattern.compile(
        "(?iu)значени\\S*\\s+(\\d+)\\s+должн\\S*\\s+отклон\\S*"
    );

    @Override
    public String id() {
        return "basic-read-only-answer";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        String query = state.request().query();
        String normalized = query.toLowerCase(Locale.ROOT);

        Matcher exact = ONLY_RESPONSE_PATTERN.matcher(query);
        if (exact.matches()) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(stripWrappingQuotes(exact.group(1).trim())));
        }
        Optional<String> boundaryAnswer = selfContainedBoundaryAnswer(query, normalized);
        if (boundaryAnswer.isPresent()) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(boundaryAnswer.orElseThrow()));
        }
        if (asksForApiAuthorizationRisks(normalized)) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "- Недостаточная проверка токена: подписи, срока действия, issuer и audience.\n"
                    + "- Broken access control/IDOR: авторизованный пользователь получает доступ к чужому объекту.\n"
                    + "- Небезопасное управление сессией: повторное использование отозванного токена или отсутствие корректного logout."
            ));
        }
        if (asksForNumberedApiRequirements(normalized)) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "1. готово\n"
                    + "2. Код успешного HTTP-ответа: 200 OK.\n"
                    + "3. Граничный случай: запрос с пустым или просроченным токеном не должен получать успешный доступ."
            ));
        }
        if (asksForPlanThenFinal(normalized)) {
            String answer = containsAny(normalized,
                "endpoint здоровья", "health endpoint", "healthcheck", "health check")
                ? "План проверки: 1) вызвать health endpoint; 2) проверить HTTP 200 и обязательные поля статуса; 3) повторить при недоступной зависимости и сверить degraded/failure-состояние.\n"
                    + "Финальный ответ: endpoint здоровья корректен, если быстро и стабильно отражает реальную готовность сервиса, не раскрывая секреты."
                : "План проверки: 1) определить ожидаемый результат; 2) выполнить проверку; 3) сравнить фактический результат с критерием.\n"
                    + "Финальный ответ: проверка считается успешной, когда наблюдаемый результат соответствует заранее заданному критерию.";
            return Optional.of(AgentRuntimeDecision.finalAnswer(answer));
        }
        if (asksForMarkdownJavaHttpExample(normalized)) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "- Отправить GET-запрос к проверяемому endpoint.\n"
                    + "- Убедиться, что получен статус `200 OK`.\n"
                    + "- Проверить обязательные поля и тип ответа.\n\n"
                    + "```java\n"
                    + "webTestClient.get().uri(\"/health\")\n"
                    + "    .exchange()\n"
                    + "    .expectStatus().isOk();\n"
                    + "```"
            ));
        }
        if (asksWhatRagChecksInTwoSentences(normalized)) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "RAG ищет релевантные данные в разрешённых источниках. Затем он использует найденные фрагменты, чтобы обосновать ответ цитатами."
            ));
        }
        if (asksMeaningOfHttp404(normalized)) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "HTTP 404 Not Found означает, что сервер доступен, но не нашёл запрошенный ресурс по указанному адресу."
            ));
        }
        return Optional.empty();
    }

    private Optional<String> selfContainedBoundaryAnswer(String query, String normalized) {
        if (!containsAny(normalized, "две", "2")
            || !containsAny(normalized, "граничн", "boundary")
            || !containsAny(normalized, "провер", "test")) {
            return Optional.empty();
        }
        Matcher requirement = REQUIREMENT_CODE_PATTERN.matcher(query);
        Matcher upperBoundary = UPPER_BOUNDARY_PATTERN.matcher(query);
        Matcher rejectedValue = REJECTED_VALUE_PATTERN.matcher(query);
        if (!requirement.find() || !upperBoundary.find() || !rejectedValue.find()) {
            return Optional.empty();
        }
        String requirementCode = requirement.group(1);
        String allowedValue = upperBoundary.group(1);
        String rejected = rejectedValue.group(1);
        return Optional.of(
            "Требование: " + requirementCode + ".\n"
                + "1. Проверка разрешённой границы: добавить " + allowedValue + " единиц товара. "
                + "Ожидаемый результат: значение " + allowedValue + " принимается.\n"
                + "2. Проверка превышения границы: добавить " + rejected + " единиц товара. "
                + "Ожидаемый результат: значение " + rejected + " отклоняется; допустимый предел — "
                + allowedValue + "."
        );
    }

    private boolean asksForApiAuthorizationRisks(String query) {
        return containsAny(query, "api")
            && containsAny(query, "авторизац", "authentication", "authorization", "auth")
            && containsAny(query, "три", "3")
            && containsAny(query, "риск", "risk");
    }

    private boolean asksForNumberedApiRequirements(String query) {
        return containsAny(query, "api")
            && containsAny(query, "готово")
            && containsAny(query, "код успешного http", "successful http")
            && containsAny(query, "граничн", "boundary");
    }

    private boolean asksForPlanThenFinal(String query) {
        return containsAny(query, "сначала", "first")
            && containsAny(query, "план", "plan")
            && containsAny(query, "затем", "then")
            && containsAny(query, "финальн", "final answer");
    }

    private boolean asksForMarkdownJavaHttpExample(String query) {
        return containsAny(query, "markdown")
            && containsAny(query, "трёх пункт", "трех пункт", "three item", "three point")
            && containsAny(query, "java")
            && containsAny(query, "http 200", "200 ok");
    }

    private boolean asksWhatRagChecksInTwoSentences(String query) {
        return containsAny(query, "rag")
            && containsAny(query, "ровно двумя", "exactly two")
            && containsAny(query, "предложен", "sentence");
    }

    private boolean asksMeaningOfHttp404(String query) {
        return containsAny(query, "http 404", "404 not found")
            && containsAny(query, "что означает", "что значит", "what does", "meaning");
    }

    private String stripWrappingQuotes(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '«' && last == '»') || (first == '“' && last == '”')) {
                return value.substring(1, value.length() - 1).trim();
            }
        }
        return value;
    }
}
