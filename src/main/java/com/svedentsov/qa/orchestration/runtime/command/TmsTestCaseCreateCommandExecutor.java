package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.tms.api.dto.CreateTestCaseRequest;
import com.svedentsov.qa.tms.api.dto.ImportFromKnowledgeRequest;
import com.svedentsov.qa.tms.api.dto.TestCaseResponse;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.application.service.SourceService;
import com.svedentsov.qa.tms.application.service.TestCaseCrudService;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCaseSource;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseSourceRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Описывает вложенный компонент TMS Test Case Create Command Executor, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class TmsTestCaseCreateCommandExecutor implements DeterministicCommandExecutor {

    private final TestCaseCrudService testCaseCrudService;
    private final TestCaseSourceRepository testCaseSourceRepository;
    private final SourceService sourceService;

    public TmsTestCaseCreateCommandExecutor(
            TestCaseCrudService testCaseCrudService,
            TestCaseSourceRepository testCaseSourceRepository,
            SourceService sourceService
    ) {
        this.testCaseCrudService = testCaseCrudService;
        this.testCaseSourceRepository = testCaseSourceRepository;
        this.sourceService = sourceService;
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
        UUID acceptedTurnId = acceptedTurnId(request);
        return currentUserId()
                .flatMap(userId -> resolveSource(request, projectId, userId)
                        .flatMap(source -> {
                    CreateTestCaseRequest createRequest = new CreateTestCaseRequest(
                            projectId,
                            source.sourceId(),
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
                    return (acceptedTurnId == null
                                    ? testCaseCrudService.createTestCase(createRequest, userId)
                                        .map(response -> new CreateOutcome(response, false))
                                    : createOrReplay(createRequest, userId, acceptedTurnId))
                            .map(outcome -> DeterministicCommandExecutionResult.executed(
                                    null,
                                    String.valueOf(outcome.response().id()),
                                    details(
                                            command,
                                            outcome.response().id(),
                                            outcome.response().projectId(),
                                            outcome.response().title(),
                                            steps.size(),
                                            acceptedTurnId,
                                            outcome.idempotentReplay(),
                                            source
                                    )
                            ));
                }));
    }

    private Mono<CreateOutcome> createOrReplay(
            CreateTestCaseRequest createRequest,
            String userId,
            UUID acceptedTurnId
    ) {
        Mono<CreateOutcome> existing = testCaseCrudService.findByAgentCreationTurnId(acceptedTurnId)
                .flatMap(response -> replayOutcome(createRequest, response));
        Mono<CreateOutcome> created = Mono.defer(() -> testCaseCrudService
                .createTestCase(createRequest, userId, acceptedTurnId)
                .map(response -> new CreateOutcome(response, false))
                .onErrorResume(
                        DataIntegrityViolationException.class,
                        failure -> testCaseCrudService.findByAgentCreationTurnId(acceptedTurnId)
                                .switchIfEmpty(Mono.error(failure))
                                .flatMap(response -> replayOutcome(createRequest, response))
                ));
        return existing.switchIfEmpty(created);
    }

    private Mono<CreateOutcome> replayOutcome(
            CreateTestCaseRequest createRequest,
            TestCaseResponse existing
    ) {
        if (!Objects.equals(createRequest.projectId(), existing.projectId())
                || !Objects.equals(createRequest.title(), existing.title())
                || !Objects.equals(createRequest.sourceId(), existing.sourceId())) {
            return Mono.error(new IllegalStateException(
                    "Accepted USER turn is already bound to a different TMS test case create command."
            ));
        }
        return Mono.just(new CreateOutcome(existing, true));
    }

    private UUID acceptedTurnId(DeterministicCommandExecutionRequest request) {
        if (request == null || request.runtimeState() == null) {
            return null;
        }
        AgentRuntimeCorrelationIds correlation =
                AgentRuntimeCorrelationIds.from(request.runtimeState().context());
        return correlation == null ? null : correlation.turnId();
    }

    private Map<String, Object> details(
            DeterministicCommandExtraction command,
            UUID testCaseId,
            UUID projectId,
            String title,
            int stepCount,
            UUID acceptedTurnId,
            boolean idempotentReplay,
            SourceResolution source
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("testCaseId", String.valueOf(testCaseId));
        details.put("projectId", String.valueOf(projectId));
        details.put("title", title);
        details.put("stepCount", stepCount);
        details.put("domain", command.domain().name());
        details.put("intent", command.intent().name());
        details.put("idempotentReplay", idempotentReplay);
        if (acceptedTurnId != null) {
            details.put("acceptedTurnId", acceptedTurnId.toString());
        }
        if (source.sourceId() != null) {
            details.put("sourceId", source.sourceId().toString());
            details.put("knowledgePageId", source.knowledgePageId().toString());
            details.put("sourceAutoImported", source.autoImported());
        }
        return details;
    }

    private record CreateOutcome(TestCaseResponse response, boolean idempotentReplay) {
    }

    private record SourceResolution(UUID sourceId, UUID knowledgePageId, boolean autoImported) {

        private static SourceResolution none() {
            return new SourceResolution(null, null, false);
        }
    }

    private Mono<SourceResolution> resolveSource(
            DeterministicCommandExecutionRequest request,
            UUID projectId,
            String userId
    ) {
        if (request == null
                || request.runtimeState() == null
                || request.runtimeState().request() == null
                || request.runtimeState().request().knowledgePageIds() == null
                || request.runtimeState().request().knowledgePageIds().isEmpty()) {
            return Mono.just(SourceResolution.none());
        }
        List<UUID> knowledgePageIds = request.runtimeState().request().knowledgePageIds().stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (knowledgePageIds.size() != 1) {
            return Mono.error(new IllegalStateException(
                    "TMS test case creation supports exactly one attached Knowledge page as its persisted source."
            ));
        }
        UUID knowledgePageId = knowledgePageIds.getFirst();
        return testCaseSourceRepository
                .findFirstByProjectIdAndSourceTypeAndKnowledgePageIdOrderByCreatedAtDesc(
                        projectId,
                        TestCaseSource.SourceType.KNOWLEDGE_PAGE,
                        knowledgePageId.toString()
                )
                .map(source -> new SourceResolution(source.getId(), knowledgePageId, false))
                .switchIfEmpty(Mono.defer(() -> sourceService.importFromKnowledge(
                                new ImportFromKnowledgeRequest(
                                        projectId,
                                        knowledgePageId.toString(),
                                        null,
                                        null
                                ),
                                userId
                        )
                        .map(source -> new SourceResolution(source.id(), knowledgePageId, true))));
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
