package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.QualityMetricsTool;
import com.example.ragollama.tms.application.service.agents.tools.TestCaseLoaderTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.*;

/**
 * Skill для управления выполнением тестов.
 * <p>
 * Поддерживает операции:
 * - RUN_TEST - запуск теста
 * - STOP_TEST - остановка теста
 * - GET_STATUS - получение статуса выполнения
 * - GET_LOGS - получение логов выполнения
 * <p>
 * Комбинирует:
 * - TestCaseLoaderTool для загрузки тест-кейсов
 * - QualityMetricsTool для расчёта метрик качества
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestExecutionSkill implements AgentSkill<TestExecutionSkill.ExecutionContext, TestExecutionSkill.ExecutionResult> {

    public static final String NAME = "test-execution";

    private final TestCaseLoaderTool testCaseLoaderTool;
    private final QualityMetricsTool qualityMetricsTool;
    private final UnifiedLlmClient llmClient;

    /**
     * Проверяет, может ли skill обработать данную операцию.
     */
    public boolean canHandle(Operation operation) {
        return operation != null;
    }

    /**
     * Проверяет, может ли skill обработать данный контекст.
     */
    public boolean canHandle(ExecutionContext context) {
        return context != null && context.operation() != null;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Управляет выполнением тестов: запуск, остановка, получение статуса и логов";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(
                TestCaseLoaderTool.NAME,
                QualityMetricsTool.NAME
        );
    }

    @Override
    public Mono<ExecutionResult> execute(ExecutionContext context, Map<String, AgentTool<?, ?>> tools) {
        if (!canHandle(context)) {
            return Mono.just(ExecutionResult.error("Invalid context or operation"));
        }

        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(ExecutionResult.error("Missing required tools: " + missing));
        }

        return switch (context.operation()) {
            case RUN_TEST -> handleRunTest(context);
            case STOP_TEST -> handleStopTest(context);
            case GET_STATUS -> handleGetStatus(context);
            case GET_LOGS -> handleGetLogs(context);
        };
    }

    private Mono<ExecutionResult> handleRunTest(ExecutionContext context) {
        log.info("Starting test execution for test case: {}", context.testCaseId());

        // Загружаем тест-кейс
        return testCaseLoaderTool.execute(TestCaseLoaderTool.Input.single(context.testCaseId()))
                .flatMap(loaderOutput -> {
                    if (!loaderOutput.success() || loaderOutput.testCase() == null) {
                        return Mono.just(ExecutionResult.error("Test case not found: " + context.testCaseId()));
                    }

                    TestCase testCase = loaderOutput.testCase();

                    // Симулируем запуск теста
                    String executionId = UUID.randomUUID().toString();
                    TestExecution execution = new TestExecution(
                            executionId,
                            context.testCaseId(),
                            testCase.getTitle(),
                            TestStatus.RUNNING,
                            Instant.now(),
                            null,
                            null,
                            "Test execution started"
                    );

                    // Симулируем выполнение и расчёт метрик
                    return simulateTestExecution(execution, context)
                            .map(result -> ExecutionResult.success(
                                    executionId,
                                    context.testCaseId(),
                                    result.status(),
                                    result.passed(),
                                    result.failed(),
                                    result.skipped(),
                                    result.durationMs(),
                                    result.logs()
                            ));
                });
    }

    private Mono<TestExecutionResult> simulateTestExecution(TestExecution execution, ExecutionContext context) {
        // Симулируем выполнение теста
        return Mono.fromCallable(() -> {
            try {
                // Имитация времени выполнения
                Thread.sleep(100);

                // Симулируем результат (в реальном приложении здесь был бы вызов тестового раннера)
                boolean passed = Math.random() > 0.2; // 80% успех
                int passedCount = passed ? 1 : 0;
                int failedCount = passed ? 0 : 1;
                int skippedCount = 0;

                return new TestExecutionResult(
                        passed ? TestStatus.PASSED : TestStatus.FAILED,
                        passedCount,
                        failedCount,
                        skippedCount,
                        System.currentTimeMillis() - execution.startedAt().toEpochMilli(),
                        generateExecutionLogs(execution.testName(), passed)
                );
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new TestExecutionResult(
                        TestStatus.ERROR,
                        0,
                        1,
                        0,
                        0,
                        "Test execution interrupted"
                );
            }
        });
    }

    private String generateExecutionLogs(String testName, boolean passed) {
        StringBuilder logs = new StringBuilder();
        logs.append("[").append(Instant.now()).append("] Starting test: ").append(testName).append("\n");
        logs.append("[").append(Instant.now()).append("] Test environment:JUnit 5\n");
        logs.append("[").append(Instant.now()).append("] Executing test methods...\n");

        if (passed) {
            logs.append("[").append(Instant.now()).append("] ✓ Test passed\n");
            logs.append("[").append(Instant.now()).append("] Test completed successfully\n");
        } else {
            logs.append("[").append(Instant.now()).append("] ✗ Test failed\n");
            logs.append("[").append(Instant.now()).append("] AssertionError: Expected actual value to be true\n");
            logs.append("[").append(Instant.now()).append("] Test completed with errors\n");
        }

        return logs.toString();
    }

    private Mono<ExecutionResult> handleStopTest(ExecutionContext context) {
        log.info("Stopping test execution: {}", context.executionId());

        // Симулируем остановку теста
        return Mono.just(ExecutionResult.success(
                context.executionId(),
                null,
                TestStatus.STOPPED,
                0,
                0,
                0,
                0,
                "Test execution stopped by user"
        ));
    }

    private Mono<ExecutionResult> handleGetStatus(ExecutionContext context) {
        log.info("Getting status for execution: {}", context.executionId());

        // Симулируем получение статуса
        TestStatus status = TestStatus.RUNNING;
        int passed = 3;
        int failed = 1;
        int skipped = 0;

        return Mono.just(ExecutionResult.success(
                context.executionId(),
                context.testCaseId(),
                status,
                passed,
                failed,
                skipped,
                5000,
                null
        ));
    }

    private Mono<ExecutionResult> handleGetLogs(ExecutionContext context) {
        log.info("Getting logs for execution: {}", context.executionId());

        // Генерируем фиктивные логи
        String logs = generateExecutionLogs("SampleTest", true);

        return Mono.just(ExecutionResult.success(
                context.executionId(),
                null,
                TestStatus.PASSED,
                1,
                0,
                0,
                1500,
                logs
        ));
    }

    // ==================== Context & Result ====================

    /**
     * Операции выполнения тестов.
     */
    public enum Operation {
        RUN_TEST,
        STOP_TEST,
        GET_STATUS,
        GET_LOGS
    }

    /**
     * Статус выполнения теста.
     */
    public enum TestStatus {
        PENDING,
        RUNNING,
        PASSED,
        FAILED,
        STOPPED,
        ERROR
    }

    /**
     * Контекст выполнения теста.
     */
    public record ExecutionContext(
            Operation operation,
            UUID testCaseId,
            String executionId,
            Map<String, Object> parameters
    ) {
        /**
         * Создаёт контекст для запуска теста.
         */
        public static ExecutionContext runTest(UUID testCaseId) {
            return new ExecutionContext(Operation.RUN_TEST, testCaseId, null, Map.of());
        }

        /**
         * Создаёт контекст для запуска теста с параметрами.
         */
        public static ExecutionContext runTest(UUID testCaseId, Map<String, Object> parameters) {
            return new ExecutionContext(Operation.RUN_TEST, testCaseId, null, parameters);
        }

        /**
         * Создаёт контекст для остановки теста.
         */
        public static ExecutionContext stopTest(String executionId) {
            return new ExecutionContext(Operation.STOP_TEST, null, executionId, Map.of());
        }

        /**
         * Создаёт контекст для получения статуса.
         */
        public static ExecutionContext getStatus(String executionId) {
            return new ExecutionContext(Operation.GET_STATUS, null, executionId, Map.of());
        }

        /**
         * Создаёт контекст для получения логов.
         */
        public static ExecutionContext getLogs(String executionId) {
            return new ExecutionContext(Operation.GET_LOGS, null, executionId, Map.of());
        }
    }

    /**
     * Результат выполнения теста.
     */
    public record ExecutionResult(
            boolean success,
            String error,
            String executionId,
            UUID testCaseId,
            TestStatus status,
            int passed,
            int failed,
            int skipped,
            long durationMs,
            String logs,
            Map<String, Object> metadata
    ) {
        /**
         * Успешный результат.
         */
        public static ExecutionResult success(
                String executionId,
                UUID testCaseId,
                TestStatus status,
                int passed,
                int failed,
                int skipped,
                long durationMs,
                String logs) {
            return new ExecutionResult(
                    true,
                    null,
                    executionId,
                    testCaseId,
                    status,
                    passed,
                    failed,
                    skipped,
                    durationMs,
                    logs,
                    Map.of()
            );
        }

        /**
         * Результат с ошибкой.
         */
        public static ExecutionResult error(String error) {
            return new ExecutionResult(
                    false,
                    error,
                    null,
                    null,
                    TestStatus.ERROR,
                    0,
                    0,
                    0,
                    0,
                    null,
                    Map.of()
            );
        }

        /**
         * Проверяет, успешно ли выполнен тест.
         */
        public boolean isPassed() {
            return status == TestStatus.PASSED;
        }

        /**
         * Проверяет, выполняется ли тест.
         */
        public boolean isRunning() {
            return status == TestStatus.RUNNING || status == TestStatus.PENDING;
        }

        /**
         * Возвращает общее количество тестов.
         */
        public int totalTests() {
            return passed + failed + skipped;
        }
    }

    /**
     * Результат выполнения теста (внутренняя структура).
     */
    private record TestExecutionResult(
            TestStatus status,
            int passed,
            int failed,
            int skipped,
            long durationMs,
            String logs
    ) {}

    /**
     * Информация о выполнении теста.
     */
    private record TestExecution(
            String executionId,
            UUID testCaseId,
            String testName,
            TestStatus status,
            Instant startedAt,
            Instant finishedAt,
            Long durationMs,
            String logs
    ) {}
}
