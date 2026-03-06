package com.example.ragollama.tms.application.service.agents.tools;

import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * Tool для загрузки тест-кейсов из базы данных.
 * Предоставляет унифицированный доступ к данным тест-кейсов для всех агентов.
 * <p>
 * Используется во всех агентах, которым нужны данные тест-кейсов.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseLoaderTool implements AgentTool<TestCaseLoaderTool.Input, TestCaseLoaderTool.Output> {

    public static final String NAME = "test-case-loader";

    private final TestCaseRepository testCaseRepository;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Загружает тест-кейсы из базы данных по ID, проекту или фильтрам";
    }

    @Override
    public Mono<Output> execute(Input input) {
        return switch (input.loadType()) {
            case SINGLE -> loadSingle(input);
            case BY_PROJECT -> loadByProject(input);
            case BY_PROJECT_EXCLUDING -> loadByProjectExcluding(input);
            case ALL -> loadAll(input);
            case MULTIPLE -> loadMultiple(input);
        };
    }

    // ==================== Методы загрузки ====================

    private Mono<Output> loadSingle(Input input) {
        if (input.testCaseId() == null) {
            return Mono.just(Output.error("testCaseId is required for SINGLE load type"));
        }

        return testCaseRepository.findById(input.testCaseId())
                .map(tc -> Output.single(tc))
                .switchIfEmpty(Mono.just(Output.error("Test case not found: " + input.testCaseId())));
    }

    private Mono<Output> loadByProject(Input input) {
        if (input.projectId() == null) {
            return Mono.just(Output.error("projectId is required for BY_PROJECT load type"));
        }

        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(input.projectId())
                .take(input.limit() > 0 ? input.limit() : Long.MAX_VALUE)
                .collectList()
                .map(Output::list);
    }

    private Mono<Output> loadByProjectExcluding(Input input) {
        if (input.projectId() == null) {
            return Mono.just(Output.error("projectId is required for BY_PROJECT_EXCLUDING load type"));
        }

        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(input.projectId())
                .filter(tc -> input.excludeId() == null || !tc.getId().equals(input.excludeId()))
                .take(input.limit() > 0 ? input.limit() : Long.MAX_VALUE)
                .collectList()
                .map(Output::list);
    }

    private Mono<Output> loadAll(Input input) {
        return testCaseRepository.findAll()
                .take(input.limit() > 0 ? input.limit() : 100) // Default limit for safety
                .collectList()
                .map(Output::list);
    }

    private Mono<Output> loadMultiple(Input input) {
        if (input.testCaseIds() == null || input.testCaseIds().isEmpty()) {
            return Mono.just(Output.error("testCaseIds is required for MULTIPLE load type"));
        }

        return Flux.fromIterable(input.testCaseIds())
                .flatMap(testCaseRepository::findById)
                .collectList()
                .map(Output::list);
    }

    // ==================== Удобные методы ====================

    /**
     * Загружает один тест-кейс по ID.
     */
    public Mono<TestCase> loadOne(UUID testCaseId) {
        return testCaseRepository.findById(testCaseId);
    }

    /**
     * Загружает все тест-кейсы проекта.
     */
    public Flux<TestCase> loadByProject(UUID projectId) {
        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId);
    }

    /**
     * Загружает тест-кейсы проекта, исключая указанный.
     */
    public Flux<TestCase> loadByProjectExcluding(UUID projectId, UUID excludeId) {
        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .filter(tc -> !tc.getId().equals(excludeId));
    }

    /**
     * Загружает тест-кейсы с ограничением.
     */
    public Flux<TestCase> loadWithLimit(int limit) {
        return testCaseRepository.findAll().take(limit);
    }

    // ==================== Input/Output ====================

    /**
     * Входные данные для загрузки.
     */
    public record Input(
            LoadType loadType,
            UUID testCaseId,
            UUID projectId,
            List<UUID> testCaseIds,
            UUID excludeId,
            int limit
    ) {
        /**
         * Загрузить один тест-кейс по ID.
         */
        public static Input single(UUID testCaseId) {
            return new Input(LoadType.SINGLE, testCaseId, null, null, null, 0);
        }

        /**
         * Загрузить все тест-кейсы проекта.
         */
        public static Input byProject(UUID projectId) {
            return new Input(LoadType.BY_PROJECT, null, projectId, null, null, 0);
        }

        /**
         * Загрузить тест-кейсы проекта с ограничением.
         */
        public static Input byProject(UUID projectId, int limit) {
            return new Input(LoadType.BY_PROJECT, null, projectId, null, null, limit);
        }

        /**
         * Загрузить тест-кейсы проекта, исключая указанный.
         */
        public static Input byProjectExcluding(UUID projectId, UUID excludeId) {
            return new Input(LoadType.BY_PROJECT_EXCLUDING, null, projectId, null, excludeId, 0);
        }

        /**
         * Загрузить все тест-кейсы (с ограничением по умолчанию).
         */
        public static Input all() {
            return new Input(LoadType.ALL, null, null, null, null, 100);
        }

        /**
         * Загрузить все тест-кейсы с указанным ограничением.
         */
        public static Input all(int limit) {
            return new Input(LoadType.ALL, null, null, null, null, limit);
        }

        /**
         * Загрузить несколько тест-кейсов по списку ID.
         */
        public static Input multiple(List<UUID> testCaseIds) {
            return new Input(LoadType.MULTIPLE, null, null, testCaseIds, null, 0);
        }
    }

    /**
     * Результат загрузки.
     */
    public record Output(
            boolean success,
            String error,
            TestCase testCase,
            List<TestCase> testCases,
            int count
    ) {
        /**
         * Успешный результат с одним тест-кейсом.
         */
        public static Output single(TestCase testCase) {
            return new Output(true, null, testCase, List.of(testCase), 1);
        }

        /**
         * Успешный результат со списком тест-кейсов.
         */
        public static Output list(List<TestCase> testCases) {
            return new Output(true, null, null, testCases, testCases.size());
        }

        /**
         * Результат с ошибкой.
         */
        public static Output error(String error) {
            return new Output(false, error, null, List.of(), 0);
        }

        /**
         * Пустой результат.
         */
        public static Output empty() {
            return new Output(true, null, null, List.of(), 0);
        }

        /**
         * Проверяет, есть ли тест-кейс.
         */
        public boolean hasTestCase() {
            return testCase != null;
        }

        /**
         * Проверяет, есть ли тест-кейсы.
         */
        public boolean hasTestCases() {
            return testCases != null && !testCases.isEmpty();
        }

        /**
         * Возвращает первый тест-кейс из списка.
         */
        public TestCase first() {
            return testCases != null && !testCases.isEmpty() ? testCases.get(0) : null;
        }
    }

    /**
     * Тип загрузки.
     */
    public enum LoadType {
        SINGLE,              // Один тест-кейс по ID
        BY_PROJECT,          // Все тест-кейсы проекта
        BY_PROJECT_EXCLUDING, // Тест-кейсы проекта, исключая указанный
        ALL,                 // Все тест-кейсы (с ограничением)
        MULTIPLE             // Несколько тест-кейсов по списку ID
    }
}