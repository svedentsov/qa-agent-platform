package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeTmsEvidenceRegistrar;
import com.svedentsov.qa.tms.api.dto.TestCaseResponse;
import com.svedentsov.qa.tms.application.mapper.TestCaseMapper;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Описывает вложенный компонент TMS Test Case Read Only Command Executor, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class TmsTestCaseReadOnlyCommandExecutor implements DeterministicCommandExecutor {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;
    private static final int MIN_SEARCH_FETCH_LIMIT = 20;
    private static final int FALLBACK_SCAN_LIMIT = 1000;

    private final TestCaseRepository testCaseRepository;
    private final TestCaseMapper testCaseMapper;
    private final AgentRuntimeTmsEvidenceRegistrar evidenceRegistrar;

    public TmsTestCaseReadOnlyCommandExecutor(TestCaseRepository testCaseRepository) {
        this(testCaseRepository, null, Optional.empty());
    }

    @Autowired
    public TmsTestCaseReadOnlyCommandExecutor(
            TestCaseRepository testCaseRepository,
            TestCaseMapper testCaseMapper,
            Optional<AgentRuntimeTmsEvidenceRegistrar> evidenceRegistrar
    ) {
        this.testCaseRepository = testCaseRepository;
        this.testCaseMapper = testCaseMapper;
        this.evidenceRegistrar = evidenceRegistrar == null ? null : evidenceRegistrar.orElse(null);
    }

    @Override
    public boolean supports(DeterministicCommandExtraction command) {
        return command != null
                && command.domain() == DeterministicCommandDomain.TMS
                && command.intent() == DeterministicCommandIntent.LIST
                && "testCase".equals(command.targetType());
    }

    @Override
    public DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
        if (request == null || request.command() == null) {
            return DeterministicCommandValidationResult.invalid("TMS test case list command is required.");
        }
        String projectId = projectIdText(request.command());
        if (MultilingualCommandText.hasText(projectId) && parseUuid(projectId) == null) {
            return DeterministicCommandValidationResult.invalid("TMS project id has invalid UUID format.");
        }
        return DeterministicCommandValidationResult.ok();
    }

    @Override
    public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        int limit = limit(command);
        String query = query(command);
        UUID projectId = parseUuid(projectIdText(command));
        return findTestCases(projectId, query, limit)
                .collectList()
                .flatMap(testCases -> registerEvidence(request.runtimeState(), testCases)
                        .thenReturn(result(command, testCases, query, projectId, limit)));
    }

    private Mono<Void> registerEvidence(AgentRuntimeState state, List<TestCase> testCases) {
        if (state == null || testCaseMapper == null || evidenceRegistrar == null
                || testCases == null || testCases.isEmpty()) {
            return Mono.empty();
        }
        List<TestCaseResponse> snapshots = testCases.stream()
                .map(testCaseMapper::toTestCaseResponse)
                .toList();
        return evidenceRegistrar.registerTitleLookup(
                state,
                snapshots,
                "DETERMINISTIC_COMMAND"
        );
    }

    private Flux<TestCase> findTestCases(UUID projectId, String query, int limit) {
        if (!MultilingualCommandText.hasText(query)) {
            return recentTestCases(projectId, limit);
        }
        int fetchLimit = Math.max(MIN_SEARCH_FETCH_LIMIT, Math.min(MAX_LIMIT, limit * 3));
        Flux<TestCase> fullTextResults = projectId == null
                ? testCaseRepository.searchByText(query, fetchLimit, 0)
                : testCaseRepository.searchByTextInProject(projectId, query, fetchLimit, 0);
        return fullTextResults
                .filter(this::isVisible)
                .take(limit)
                .collectList()
                .flatMapMany(found -> found.isEmpty()
                        ? fallbackTextScan(projectId, query, limit)
                        : Flux.fromIterable(found));
    }

    private Flux<TestCase> recentTestCases(UUID projectId, int limit) {
        Flux<TestCase> source = projectId == null
                ? testCaseRepository.findAllByStatusNotOrderByCreatedAtDesc(TestCaseStatus.ARCHIVED)
                : testCaseRepository.findAllByProjectIdAndStatusNotOrderByCreatedAtDesc(projectId, TestCaseStatus.ARCHIVED);
        return source.take(limit);
    }

    private Flux<TestCase> fallbackTextScan(UUID projectId, String query, int limit) {
        return recentTestCases(projectId, FALLBACK_SCAN_LIMIT)
                .filter(testCase -> matchesQuery(testCase, query))
                .take(limit);
    }

    private DeterministicCommandExecutionResult result(
            DeterministicCommandExtraction command,
            List<TestCase> testCases,
            String query,
            UUID projectId,
            int limit
    ) {
        List<String> titles = titles(testCases);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("domain", command.domain().name());
        details.put("intent", command.intent().name());
        details.put("readOnly", true);
        details.put("evidenceType", "TMS_TEST_CASE_TITLE_LOOKUP");
        details.put("targetType", command.targetType());
        details.put("limit", limit);
        details.put("returnedCount", titles.size());
        details.put("sourceCount", titles.size());
        details.put("testCaseIds", testCases.stream()
                .filter(testCase -> testCase != null && testCase.getId() != null)
                .map(TestCase::getId)
                .map(UUID::toString)
                .toList());
        if (projectId != null) {
            details.put("projectId", String.valueOf(projectId));
        }
        if (MultilingualCommandText.hasText(query)) {
            details.put("query", query);
        }
        details.put("titles", titles);

        if (titles.isEmpty()) {
            return new DeterministicCommandExecutionResult(
                    DeterministicCommandExecutionStatus.EXECUTED,
                    emptySummary(query, projectId),
                    null,
                    List.of(),
                    details
            );
        }
        return new DeterministicCommandExecutionResult(
                DeterministicCommandExecutionStatus.EXECUTED,
                titlesSummary(titles, query, projectId),
                null,
                titles,
                details
        );
    }

    private String titlesSummary(List<String> titles, String query, UUID projectId) {
        StringBuilder summary = new StringBuilder();
        summary.append("Нашёл ").append(titles.size()).append(' ')
                .append(pluralTestCases(titles.size()));
        if (MultilingualCommandText.hasText(query)) {
            summary.append(" по запросу \"").append(query).append('"');
        } else {
            summary.append(" из существующих test-case");
        }
        if (projectId != null) {
            summary.append(" в проекте ").append(projectId);
        }
        summary.append(':');
        for (int index = 0; index < titles.size(); index++) {
            summary.append('\n').append(index + 1).append(". ").append(titles.get(index));
        }
        return summary.toString();
    }

    private String emptySummary(String query, UUID projectId) {
        StringBuilder summary = new StringBuilder("Не нашёл существующих test-case");
        if (MultilingualCommandText.hasText(query)) {
            summary.append(" по запросу \"").append(query).append('"');
        }
        if (projectId != null) {
            summary.append(" в проекте ").append(projectId);
        }
        summary.append('.');
        return summary.toString();
    }

    private String pluralTestCases(int count) {
        int mod10 = count % 10;
        int mod100 = count % 100;
        if (mod10 == 1 && mod100 != 11) {
            return "test-case";
        }
        if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) {
            return "test-case";
        }
        return "test-case";
    }

    private List<String> titles(List<TestCase> testCases) {
        if (testCases == null || testCases.isEmpty()) {
            return List.of();
        }
        List<String> titles = new ArrayList<>();
        for (TestCase testCase : testCases) {
            String title = testCase == null ? "" : MultilingualCommandText.clean(testCase.getTitle());
            if (MultilingualCommandText.hasText(title)) {
                titles.add(title);
            }
        }
        return List.copyOf(titles);
    }

    private boolean isVisible(TestCase testCase) {
        return testCase != null && testCase.getStatus() != TestCaseStatus.ARCHIVED;
    }

    private boolean matchesQuery(TestCase testCase, String query) {
        List<String> tokens = meaningfulTokens(query);
        if (tokens.isEmpty()) {
            return true;
        }
        String haystack = MultilingualCommandText.foldForLookup(String.join(" ",
                text(testCase == null ? null : testCase.getTitle()),
                text(testCase == null ? null : testCase.getDescription()),
                text(testCase == null ? null : testCase.getExpectedResult())
        ));
        for (String token : tokens) {
            if (!matchesLookupToken(haystack, token)) {
                return false;
            }
        }
        return true;
    }

    private boolean matchesLookupToken(String haystack, String token) {
        String stem = lookupStem(token);
        if (haystack.contains(token) || haystack.contains(stem)) {
            return true;
        }
        if (token.startsWith("огранич")) {
            return containsAny(haystack, "гран", "лимит", "максим");
        }
        if (token.startsWith("границ")) {
            return containsAny(haystack, "огранич", "лимит", "максим");
        }
        if (token.startsWith("лимит")) {
            return containsAny(haystack, "огранич", "гран", "максим");
        }
        return false;
    }

    private boolean containsAny(String value, String... candidates) {
        if (value == null || candidates == null) {
            return false;
        }
        for (String candidate : candidates) {
            if (MultilingualCommandText.hasText(candidate) && value.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private List<String> meaningfulTokens(String query) {
        String normalized = MultilingualCommandText.foldForLookup(query)
                .replaceAll("[^\\p{IsAlphabetic}\\p{IsDigit}]+", " ");
        String[] rawTokens = normalized.split("\\s+");
        List<String> tokens = new ArrayList<>();
        for (String rawToken : rawTokens) {
            String token = rawToken == null ? "" : rawToken.trim();
            if (token.length() < 3 || isLookupStopToken(token)) {
                continue;
            }
            tokens.add(token);
        }
        return List.copyOf(tokens);
    }

    private boolean isLookupStopToken(String token) {
        return token.startsWith("test")
                || token.startsWith("case")
                || token.startsWith("title")
                || token.startsWith("name")
                || token.startsWith("list")
                || token.startsWith("назв")
                || token.startsWith("тест")
                || token.startsWith("кейс")
                || token.startsWith("спис")
                || token.startsWith("переч")
                || token.startsWith("связ")
                || token.startsWith("функц")
                || token.equals("all")
                || token.equals("все")
                || token.equals("всех");
    }

    private String lookupStem(String token) {
        if (token == null) {
            return "";
        }
        String normalized = token.toLowerCase(Locale.ROOT).trim();
        if (normalized.length() <= 4) {
            return normalized;
        }
        return normalized.substring(0, Math.min(4, normalized.length()));
    }

    private int limit(DeterministicCommandExtraction command) {
        Object value = command == null || command.metadata() == null ? null : command.metadata().get("limit");
        int parsed = intValue(value, DEFAULT_LIMIT);
        if (parsed <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(parsed, MAX_LIMIT);
    }

    private String query(DeterministicCommandExtraction command) {
        String metadataQuery = metadataText(command, "query");
        if (MultilingualCommandText.hasText(metadataQuery)) {
            return metadataQuery;
        }
        return command == null ? "" : command.value();
    }

    private String projectIdText(DeterministicCommandExtraction command) {
        if (command == null) {
            return "";
        }
        String metadataProjectId = metadataText(command, "projectId");
        if (MultilingualCommandText.hasText(metadataProjectId)) {
            return metadataProjectId;
        }
        return command.targetId();
    }

    private String metadataText(DeterministicCommandExtraction command, String key) {
        if (command == null || command.metadata() == null || !MultilingualCommandText.hasText(key)) {
            return "";
        }
        Object value = command.metadata().get(key);
        return text(value);
    }

    private String text(Object value) {
        return value == null ? "" : MultilingualCommandText.clean(String.valueOf(value));
    }

    private int intValue(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        String text = text(value);
        if (!MultilingualCommandText.hasText(text)) {
            return fallback;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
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
