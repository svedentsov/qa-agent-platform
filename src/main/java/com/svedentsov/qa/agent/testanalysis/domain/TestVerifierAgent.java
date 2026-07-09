package com.svedentsov.qa.agent.testanalysis.domain;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Component
@AgentMetadata(
        level = AgentLevel.L3,
        category = AgentCategory.TESTING,
        tags = {"test-verification", "quality-gate", "deterministic"},
        riskLevel = "LOW"
)
public class TestVerifierAgent implements ToolAgent {

    @Override
    public String getName() {
        return "test-verifier";
    }

    @Override
    public String getDescription() {
        return "Проверяет, что тестовый код покрывает заявленные требования и содержит исполнимые assertions.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Map<String, Object> payload = payload(context);
        return !text(payload.get("requirementsText")).isBlank()
                && !text(payload.get("testCode")).isBlank();
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = payload(context);
        String requirements = text(payload.get("requirementsText")).toLowerCase(Locale.ROOT);
        String testCode = text(payload.get("testCode"));
        String normalizedTest = testCode.toLowerCase(Locale.ROOT);

        List<Map<String, Object>> checks = new ArrayList<>();
        checks.add(check("has-test-annotation", normalizedTest.contains("@test"), "Тест содержит `@Test`."));
        checks.add(check("has-assertion", containsAny(normalizedTest, "assert", "expectstatus", "expectbody"), "Тест содержит assertion/expectation."));
        checks.add(check("mentions-core-domain", overlaps(requirements, normalizedTest), "Тест связан с ключевыми словами требования."));
        checks.add(check("has-negative-path", !requirements.contains("reject") || containsAny(normalizedTest, "400", "bad_request", "is4xx", "exception"), "Негативный сценарий требования отражен в проверке."));

        long passed = checks.stream().filter(item -> Boolean.TRUE.equals(item.get("passed"))).count();
        String verdict = passed == checks.size() ? "PASSED" : "REVIEW_REQUIRED";
        Map<String, Object> verification = Map.of(
                "verdict", verdict,
                "passedChecks", passed,
                "totalChecks", checks.size(),
                "checks", checks
        );
        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Верификация теста завершена: " + verdict + " (" + passed + "/" + checks.size() + ").",
                Map.of("verification", verification)
        ));
    }

    private Map<String, Object> check(String id, boolean passed, String summary) {
        return Map.of("id", id, "passed", passed, "summary", summary);
    }

    private boolean overlaps(String requirements, String testCode) {
        return List.of("payment", "refund", "amount", "authorization", "negative", "card").stream()
                .anyMatch(token -> requirements.contains(token) && testCode.contains(token));
    }

    private boolean containsAny(String value, String... tokens) {
        for (String token : tokens) {
            if (value.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private Map<String, Object> payload(AgentContext context) {
        return context == null || context.payload() == null ? Map.of() : context.payload();
    }

    private String text(Object value) {
        return Objects.toString(value, "").trim();
    }
}
