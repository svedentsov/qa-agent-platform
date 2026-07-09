package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.tms.api.dto.CreateTestCaseRequest;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.application.service.TestCaseCrudService;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент TMS Test Case Create Command Executor, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class TmsTestCaseCreateCommandExecutor implements DeterministicCommandExecutor {

    private final TestCaseCrudService testCaseCrudService;

    public TmsTestCaseCreateCommandExecutor(TestCaseCrudService testCaseCrudService) {
        this.testCaseCrudService = testCaseCrudService;
    }

    @Override
    public boolean supports(DeterministicCommandExtraction command) {
        return command != null
                && command.domain() == DeterministicCommandDomain.TMS
                && command.intent() == DeterministicCommandIntent.CREATE
                && "testCase".equals(command.targetType());
    }

    @Override
    public DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
        if (request == null || request.command() == null) {
            return DeterministicCommandValidationResult.invalid("TMS test case create command is required.");
        }
        DeterministicCommandExtraction command = request.command();
        if (parseUuid(projectIdText(command)) == null) {
            return DeterministicCommandValidationResult.invalid(
                    "Не могу создать тест-кейс без проекта. Укажите проект или projectId, куда добавить черновик."
            );
        }
        if (!MultilingualCommandText.hasText(title(command))) {
            return DeterministicCommandValidationResult.invalid(
                    "Не могу создать тест-кейс без названия. Укажите короткое название или опишите проверку."
            );
        }
        return DeterministicCommandValidationResult.ok();
    }

    @Override
    public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        UUID projectId = parseUuid(projectIdText(command));
        String title = title(command);
        List<TestCaseStep> steps = steps(command, title);
        CreateTestCaseRequest createRequest = new CreateTestCaseRequest(
                projectId,
                null,
                title,
                metadataText(command, "description"),
                testType(metadataText(command, "type")),
                priority(metadataText(command, "priority")),
                TestCaseStatus.DRAFT,
                "",
                steps,
                metadataText(command, "expectedResult"),
                Map.of(
                        "source", "agent-runtime-deterministic-command",
                        "parserId", command.parserId()
                )
        );
        return currentUserId()
                .flatMap(userId -> testCaseCrudService.createTestCase(createRequest, userId))
                .map(response -> DeterministicCommandExecutionResult.executed(
                        null,
                        String.valueOf(response.id()),
                        details(command, response.id(), response.projectId(), response.title(), steps.size())
                ));
    }

    private Map<String, Object> details(
            DeterministicCommandExtraction command,
            UUID testCaseId,
            UUID projectId,
            String title,
            int stepCount
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("testCaseId", String.valueOf(testCaseId));
        details.put("projectId", String.valueOf(projectId));
        details.put("title", title);
        details.put("stepCount", stepCount);
        details.put("domain", command.domain().name());
        details.put("intent", command.intent().name());
        return details;
    }

    private String projectIdText(DeterministicCommandExtraction command) {
        return firstText(command.targetId(), metadataText(command, "projectId"));
    }

    private String title(DeterministicCommandExtraction command) {
        return firstText(command.value(), metadataText(command, "title"));
    }

    private String stepAction(DeterministicCommandExtraction command, String title) {
        String description = metadataText(command, "description");
        if (MultilingualCommandText.hasText(description)) {
            return description;
        }
        return "Execute scenario: " + title;
    }

    private List<TestCaseStep> steps(DeterministicCommandExtraction command, String title) {
        List<TestCaseStep> parsedSteps = metadataSteps(command);
        if (!parsedSteps.isEmpty()) {
            return parsedSteps;
        }
        return List.of(new TestCaseStep(1, stepAction(command, title), null, metadataText(command, "expectedResult")));
    }

    private List<TestCaseStep> metadataSteps(DeterministicCommandExtraction command) {
        if (command == null || command.metadata() == null) {
            return List.of();
        }
        Object value = command.metadata().get("steps");
        if (!(value instanceof List<?> stepValues)) {
            return List.of();
        }
        List<TestCaseStep> steps = new ArrayList<>();
        for (Object stepValue : stepValues) {
            TestCaseStep step = metadataStep(stepValue);
            if (step != null) {
                steps.add(step);
            }
        }
        steps.sort((left, right) -> Integer.compare(stepOrder(left), stepOrder(right)));
        return List.copyOf(steps);
    }

    private TestCaseStep metadataStep(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return null;
        }
        int order = intValue(map.get("order"), 0);
        String action = textValue(map.get("action"));
        if (order <= 0 || !MultilingualCommandText.hasText(action)) {
            return null;
        }
        return new TestCaseStep(
                order,
                action,
                nullableText(map.get("testData")),
                nullableText(map.get("expectedResult"))
        );
    }

    private int stepOrder(TestCaseStep step) {
        return step == null || step.order() == null ? Integer.MAX_VALUE : step.order();
    }

    private String metadataText(DeterministicCommandExtraction command, String key) {
        if (command == null || command.metadata() == null || !MultilingualCommandText.hasText(key)) {
            return "";
        }
        Object value = command.metadata().get(key);
        return value == null ? "" : MultilingualCommandText.clean(String.valueOf(value));
    }

    private String nullableText(Object value) {
        String text = textValue(value);
        return MultilingualCommandText.hasText(text) ? text : null;
    }

    private String textValue(Object value) {
        return value == null ? "" : MultilingualCommandText.clean(String.valueOf(value));
    }

    private int intValue(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        String text = textValue(value);
        if (!MultilingualCommandText.hasText(text)) {
            return fallback;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private TestType testType(String value) {
        return enumValue(TestType.class, value, TestType.POSITIVE);
    }

    private Priority priority(String value) {
        return enumValue(Priority.class, value, Priority.MEDIUM);
    }

    private <T extends Enum<T>> T enumValue(Class<T> enumClass, String value, T fallback) {
        String token = enumToken(value);
        if (!MultilingualCommandText.hasText(token)) {
            return fallback;
        }
        try {
            return Enum.valueOf(enumClass, token);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    private String enumToken(String value) {
        String token = MultilingualCommandText.normalizeEnumToken(value);
        if (!MultilingualCommandText.hasText(token)) {
            return "";
        }
        if (token.contains("высок")) {
            return "HIGH";
        }
        if (token.contains("сред")) {
            return "MEDIUM";
        }
        if (token.contains("низк")) {
            return "LOW";
        }
        if (token.contains("крит")) {
            return "CRITICAL";
        }
        if (token.contains("позит")) {
            return "POSITIVE";
        }
        if (token.contains("негат")) {
            return "NEGATIVE";
        }
        return token.replace('-', '_').replace(' ', '_').toUpperCase(Locale.ROOT);
    }

    private String firstText(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (MultilingualCommandText.hasText(value)) {
                return value;
            }
        }
        return "";
    }

    private Mono<String> currentUserId() {
        return Mono.deferContextual(contextView -> {
            if (contextView.hasKey(RequestIdentity.CONTEXT_KEY)) {
                RequestIdentity identity = contextView.get(RequestIdentity.CONTEXT_KEY);
                if (MultilingualCommandText.hasText(identity.userId())) {
                    return Mono.just(identity.userId());
                }
                if (MultilingualCommandText.hasText(identity.username())) {
                    return Mono.just(identity.username());
                }
            }
            return Mono.just("agent");
        });
    }

    private UUID parseUuid(String value) {
        if (!MultilingualCommandText.hasText(value)) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
