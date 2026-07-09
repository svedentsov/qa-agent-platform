package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.tms.api.dto.QuickEditDto.QuickEditRequest;
import com.svedentsov.qa.tms.api.dto.TestCaseResponse;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.api.dto.UpdateTestCaseRequest;
import com.svedentsov.qa.tms.application.service.CloneService;
import com.svedentsov.qa.tms.application.service.TestCaseCrudService;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент TMS Test Case Quick Edit Command Executor, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class TmsTestCaseQuickEditCommandExecutor implements DeterministicCommandExecutor {

    private final CloneService cloneService;
    private final TestCaseCrudService testCaseCrudService;

    public TmsTestCaseQuickEditCommandExecutor(CloneService cloneService, TestCaseCrudService testCaseCrudService) {
        this.cloneService = cloneService;
        this.testCaseCrudService = testCaseCrudService;
    }

    @Override
    public boolean supports(DeterministicCommandExtraction command) {
        return command != null
                && command.domain() == DeterministicCommandDomain.TMS
                && command.intent() == DeterministicCommandIntent.UPDATE_FIELD
                && "testCase".equals(command.targetType());
    }

    @Override
    public DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
        if (request == null || request.command() == null) {
            return DeterministicCommandValidationResult.invalid("TMS test case update command is required.");
        }
        DeterministicCommandExtraction command = request.command();
        if (!MultilingualCommandText.hasText(command.targetId())) {
            return DeterministicCommandValidationResult.invalid("TMS test case id is required for update command.");
        }
        if (parseUuid(command.targetId()) == null) {
            return DeterministicCommandValidationResult.invalid("TMS test case id has invalid format.");
        }
        if (!command.hasFieldValue()) {
            return DeterministicCommandValidationResult.invalid("TMS test case update requires field and value.");
        }
        String field = TmsTestCaseCommandFields.canonical(command.field()).orElse("");
        if (!MultilingualCommandText.hasText(field)) {
            return DeterministicCommandValidationResult.invalid("Unsupported TMS test case field: " + command.field());
        }
        if (isStepField(field) && stepOrder(command) <= 0) {
            return DeterministicCommandValidationResult.invalid("Step number is required for TMS test case step update.");
        }
        return DeterministicCommandValidationResult.ok();
    }

    @Override
    public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        UUID testCaseId = parseUuid(command.targetId());
        String field = TmsTestCaseCommandFields.canonical(command.field()).orElse(command.field());
        if (isStepField(field)) {
            return updateStepField(command, testCaseId, field);
        }
        return currentUserId()
                .flatMap(userId -> cloneService.quickEdit(new QuickEditRequest(testCaseId, field, command.value()), userId))
                .map(response -> DeterministicCommandExecutionResult.executed(
                        response.oldValue(),
                        response.newValue(),
                        Map.of(
                                "testCaseId", String.valueOf(response.testCaseId()),
                                "field", response.field(),
                                "domain", command.domain().name(),
                                "intent", command.intent().name()
                        )
                ));
    }

    private Mono<DeterministicCommandExecutionResult> updateStepField(
            DeterministicCommandExtraction command,
            UUID testCaseId,
            String field
    ) {
        int order = stepOrder(command);
        String newValue = command.value();
        return testCaseCrudService.getTestCase(testCaseId)
                .flatMap(existing -> {
                    StepMatch stepMatch = stepMatch(existing.steps(), order);
                    if (stepMatch == null) {
                        return Mono.just(DeterministicCommandExecutionResult.validationFailed(
                                "Step " + order + " was not found in test case " + testCaseId + "."
                        ));
                    }
                    List<TestCaseStep> updatedSteps = updatedSteps(existing.steps(), stepMatch, field, newValue);
                    UpdateTestCaseRequest updateRequest = new UpdateTestCaseRequest(
                            existing.title(),
                            existing.description(),
                            existing.type(),
                            existing.priority(),
                            existing.status(),
                            existing.preconditions(),
                            updatedSteps,
                            existing.expectedResult(),
                            existing.testData()
                    );
                    return currentUserId()
                            .flatMap(userId -> testCaseCrudService.updateTestCase(testCaseId, updateRequest, userId))
                            .map(response -> DeterministicCommandExecutionResult.executed(
                                    stepFieldValue(stepMatch.step(), field),
                                    newValue,
                                    stepUpdateDetails(command, response, order, field)
                            ));
                });
    }

    private Map<String, Object> stepUpdateDetails(
            DeterministicCommandExtraction command,
            TestCaseResponse response,
            int order,
            String field
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("testCaseId", String.valueOf(response.id()));
        details.put("field", field);
        details.put("stepOrder", order);
        details.put("domain", command.domain().name());
        details.put("intent", command.intent().name());
        return details;
    }

    private List<TestCaseStep> updatedSteps(
            List<TestCaseStep> steps,
            StepMatch stepMatch,
            String field,
            String newValue
    ) {
        List<TestCaseStep> updated = new ArrayList<>();
        List<TestCaseStep> source = steps == null ? List.of() : steps;
        for (int index = 0; index < source.size(); index++) {
            TestCaseStep step = source.get(index);
            if (index == stepMatch.index()) {
                updated.add(new TestCaseStep(
                        effectiveOrder(step, index),
                        TmsTestCaseCommandFields.STEP_ACTION.equals(field) ? newValue : stepAction(step),
                        stepTestData(step),
                        TmsTestCaseCommandFields.STEP_EXPECTED_RESULT.equals(field) ? newValue : stepExpectedResult(step)
                ));
            } else {
                updated.add(step);
            }
        }
        return List.copyOf(updated);
    }

    private Object stepFieldValue(TestCaseStep step, String field) {
        if (step == null) {
            return null;
        }
        if (TmsTestCaseCommandFields.STEP_EXPECTED_RESULT.equals(field)) {
            return step.expectedResult();
        }
        return step.action();
    }

    private String stepAction(TestCaseStep step) {
        return step == null ? null : step.action();
    }

    private String stepTestData(TestCaseStep step) {
        return step == null ? null : step.testData();
    }

    private String stepExpectedResult(TestCaseStep step) {
        return step == null ? null : step.expectedResult();
    }

    private boolean isStepField(String field) {
        return TmsTestCaseCommandFields.STEP_ACTION.equals(field)
                || TmsTestCaseCommandFields.STEP_EXPECTED_RESULT.equals(field);
    }

    private StepMatch stepMatch(List<TestCaseStep> steps, int requestedOrder) {
        List<TestCaseStep> source = steps == null ? List.of() : steps;
        for (int index = 0; index < source.size(); index++) {
            TestCaseStep step = source.get(index);
            if (effectiveOrder(step, index) == requestedOrder) {
                return new StepMatch(index, step);
            }
        }
        return null;
    }

    private int effectiveOrder(TestCaseStep step, int zeroBasedIndex) {
        if (step != null && step.order() != null && step.order() > 0) {
            return step.order();
        }
        return zeroBasedIndex + 1;
    }

    private int stepOrder(DeterministicCommandExtraction command) {
        if (command == null || command.metadata() == null) {
            return 0;
        }
        Object value = command.metadata().get("stepOrder");
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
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

    /**
     * Хранит компактный набор данных Step Match, передаваемый внутри контура детерминированных команд agent runtime.
     */
    private record StepMatch(int index, TestCaseStep step) {
    }
}
