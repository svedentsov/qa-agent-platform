package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.tms.api.dto.QuickEditDto.QuickEditRequest;
import com.svedentsov.qa.tms.api.dto.TestCaseResponse;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.api.dto.UpdateTestCaseRequest;
import com.svedentsov.qa.tms.agent.support.TestCaseParsingUtil;
import com.svedentsov.qa.tms.application.service.CloneService;
import com.svedentsov.qa.tms.application.service.TestCaseCrudService;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.command.TmsDeterministicCommandParser.FIELD_UPDATES_METADATA;

/**
 * Описывает вложенный компонент TMS Test Case Quick Edit Command Executor, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class TmsTestCaseQuickEditCommandExecutor implements DeterministicCommandExecutor {

    private static final Set<String> ATOMIC_MULTI_FIELDS = Set.of(
            TmsTestCaseCommandFields.PRIORITY,
            TmsTestCaseCommandFields.EXPECTED_RESULT
    );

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
        if (hasFieldUpdatesMetadata(command)) {
            Map<String, String> updates = fieldUpdates(command);
            if (updates.size() != 2 || !updates.keySet().equals(ATOMIC_MULTI_FIELDS)) {
                return DeterministicCommandValidationResult.invalid(
                        "Atomic TMS update supports exactly priority and expected result."
                );
            }
            if (updates.values().stream().anyMatch(value -> !MultilingualCommandText.hasText(value))) {
                return DeterministicCommandValidationResult.invalid(
                        "Atomic TMS update values must not be blank."
                );
            }
            try {
                priority(updates.get(TmsTestCaseCommandFields.PRIORITY));
            } catch (IllegalArgumentException error) {
                return DeterministicCommandValidationResult.invalid(error.getMessage());
            }
            return DeterministicCommandValidationResult.ok();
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
        try {
            validateStructuredFieldValue(field, command.value());
        } catch (IllegalArgumentException error) {
            return DeterministicCommandValidationResult.invalid(error.getMessage());
        }
        return DeterministicCommandValidationResult.ok();
    }

    private void validateStructuredFieldValue(String field, String value) {
        switch (field) {
            case TmsTestCaseCommandFields.PRIORITY -> priority(value);
            case TmsTestCaseCommandFields.STATUS -> TestCaseParsingUtil.parseTestStatus(value);
            case TmsTestCaseCommandFields.TYPE -> TestCaseParsingUtil.parseTestTypeStrict(value);
            default -> {
                // Text and step fields accept arbitrary user text.
            }
        }
    }

    @Override
    public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        UUID testCaseId = parseUuid(command.targetId());
        Mono<DeterministicCommandExecutionResult> execution;
        if (hasFieldUpdatesMetadata(command)) {
            execution = updateFieldsAtomically(command, testCaseId, fieldUpdates(command));
        } else {
            String field = TmsTestCaseCommandFields.canonical(command.field()).orElse(command.field());
            if (isStepField(field)) {
                execution = updateStepField(command, testCaseId, field);
            } else {
                execution = currentUserId()
                        .flatMap(userId -> cloneService.quickEdit(
                                new QuickEditRequest(testCaseId, field, command.value()),
                                userId
                        ))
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
        }
        return execution
                .switchIfEmpty(Mono.fromSupplier(() -> testCaseNotFound(testCaseId)))
                .onErrorResume(
                        NotFoundException.class,
                        error -> Mono.just(testCaseNotFound(testCaseId))
                );
    }

    private DeterministicCommandExecutionResult testCaseNotFound(UUID testCaseId) {
        return DeterministicCommandExecutionResult.validationFailed(
                "Тест-кейс не найден: " + testCaseId + ". Изменения не выполнялись."
        );
    }

    private Mono<DeterministicCommandExecutionResult> updateFieldsAtomically(
            DeterministicCommandExtraction command,
            UUID testCaseId,
            Map<String, String> updates
    ) {
        Priority nextPriority = priority(updates.get(TmsTestCaseCommandFields.PRIORITY));
        String nextExpectedResult = updates.get(TmsTestCaseCommandFields.EXPECTED_RESULT);
        return testCaseCrudService.getTestCase(testCaseId)
                .flatMap(existing -> {
                    UpdateTestCaseRequest updateRequest = new UpdateTestCaseRequest(
                            existing.title(),
                            existing.description(),
                            existing.type(),
                            nextPriority,
                            existing.status(),
                            existing.preconditions(),
                            existing.steps(),
                            nextExpectedResult,
                            existing.testData()
                    );
                    Map<String, Object> oldValues = new LinkedHashMap<>();
                    oldValues.put(
                            TmsTestCaseCommandFields.PRIORITY,
                            existing.priority() == null ? null : existing.priority().name()
                    );
                    oldValues.put(
                            TmsTestCaseCommandFields.EXPECTED_RESULT,
                            existing.expectedResult()
                    );
                    Map<String, Object> newValues = new LinkedHashMap<>();
                    newValues.put(TmsTestCaseCommandFields.PRIORITY, nextPriority.name());
                    newValues.put(
                            TmsTestCaseCommandFields.EXPECTED_RESULT,
                            nextExpectedResult
                    );
                    return currentUserId()
                            .flatMap(userId -> testCaseCrudService.updateTestCase(
                                    testCaseId,
                                    updateRequest,
                                    userId
                            ))
                            .map(updated -> {
                                requireAppliedAtomicUpdate(
                                        testCaseId,
                                        updated,
                                        nextPriority,
                                        nextExpectedResult
                                );
                                Map<String, Object> details = new LinkedHashMap<>();
                                details.put("testCaseId", testCaseId.toString());
                                details.put("fields", List.copyOf(updates.keySet()));
                                details.put("atomic", true);
                                details.put("domain", command.domain().name());
                                details.put("intent", command.intent().name());
                                return DeterministicCommandExecutionResult.executed(
                                        oldValues,
                                        newValues,
                                        details
                                );
                            });
                });
    }

    private void requireAppliedAtomicUpdate(
            UUID testCaseId,
            TestCaseResponse updated,
            Priority expectedPriority,
            String expectedResult
    ) {
        if (updated == null
                || !testCaseId.equals(updated.id())
                || updated.priority() != expectedPriority
                || !Objects.equals(expectedResult, updated.expectedResult())) {
            throw new IllegalStateException(
                    "TMS atomic update response does not contain all requested field values"
            );
        }
    }

    private boolean hasFieldUpdatesMetadata(DeterministicCommandExtraction command) {
        return command != null
                && command.metadata() != null
                && command.metadata().containsKey(FIELD_UPDATES_METADATA);
    }

    private Map<String, String> fieldUpdates(DeterministicCommandExtraction command) {
        if (!hasFieldUpdatesMetadata(command)) {
            return Map.of();
        }
        Object raw = command.metadata().get(FIELD_UPDATES_METADATA);
        if (!(raw instanceof Map<?, ?> values)) {
            return Map.of();
        }
        Map<String, String> updates = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            String field = TmsTestCaseCommandFields.canonical(String.valueOf(key)).orElse("");
            if (MultilingualCommandText.hasText(field)) {
                updates.put(field, value == null ? "" : String.valueOf(value).trim());
            }
        });
        return Map.copyOf(updates);
    }

    private Priority priority(String value) {
        if (!MultilingualCommandText.hasText(value)) {
            throw new IllegalArgumentException("TMS priority value is required.");
        }
        try {
            return Priority.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Unsupported TMS priority value: " + value + ".", error);
        }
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
