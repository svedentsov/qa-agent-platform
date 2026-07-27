package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeRagRequestArguments;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeRagEvidenceRegistrar;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeTmsEvidenceRegistrar;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.fast.FastRagAnswerService;
import com.svedentsov.qa.tms.api.dto.TestCaseResponse;
import com.svedentsov.qa.tms.api.dto.TestCaseSearchResponse;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.application.service.TestCaseCrudService;
import com.svedentsov.qa.tms.application.service.TestCaseSearchService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Адаптер агентского действия {@code CALL_RAG} к локальному fast-RAG сервису.
 *
 * <p>Сервис не выполняет внешних побочных эффектов: он собирает безопасный
 * {@link RagQueryRequest} из состояния/решения агентской среды, возвращает наблюдение с
 * источниками и сохраняет controlled failure, если быстрый RAG не дал ответа.</p>
 */
@Service
public class AgentRuntimeRagService {

    private static final String UUID_REGEX =
        "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    private static final Pattern TMS_TEST_CASE_PATH = Pattern.compile(
        "(?i)(?:/api/v1/tms/test-cases|/tms)/(" + UUID_REGEX + ")(?:/(?:edit|view))?"
    );
    private static final Pattern TMS_TEST_CASE_URI = Pattern.compile("(?i)tms:test-case:(" + UUID_REGEX + ")");
    private static final Pattern UUID_PATTERN = Pattern.compile(UUID_REGEX);

    private static final String NO_FAST_RAG_ANSWER =
        "Локальная проверка базы знаний выполнена, но подходящих источников для ответа не найдено. "
            + "Выберите файл или страницу знаний, добавьте источник в базу знаний или уточните запрос.";

    private final FastRagAnswerService fastRagAnswerService;
    private final TestCaseCrudService testCaseCrudService;
    private final TestCaseSearchService testCaseSearchService;
    private final AgentRuntimeRagEvidenceRegistrar evidenceRegistrar;
    private final AgentRuntimeTmsEvidenceRegistrar tmsEvidenceRegistrar;

    @Autowired
    public AgentRuntimeRagService(
        FastRagAnswerService fastRagAnswerService,
        Optional<TestCaseCrudService> testCaseCrudService,
        Optional<TestCaseSearchService> testCaseSearchService,
        Optional<AgentRuntimeRagEvidenceRegistrar> evidenceRegistrar,
        Optional<AgentRuntimeTmsEvidenceRegistrar> tmsEvidenceRegistrar
    ) {
        this.fastRagAnswerService = fastRagAnswerService;
        this.testCaseCrudService = testCaseCrudService == null ? null : testCaseCrudService.orElse(null);
        this.testCaseSearchService = testCaseSearchService == null ? null : testCaseSearchService.orElse(null);
        this.evidenceRegistrar = evidenceRegistrar == null ? null : evidenceRegistrar.orElse(null);
        this.tmsEvidenceRegistrar = tmsEvidenceRegistrar == null ? null : tmsEvidenceRegistrar.orElse(null);
    }

    public AgentRuntimeRagService(
        FastRagAnswerService fastRagAnswerService,
        Optional<TestCaseCrudService> testCaseCrudService,
        Optional<TestCaseSearchService> testCaseSearchService,
        Optional<AgentRuntimeRagEvidenceRegistrar> evidenceRegistrar
    ) {
        this(
            fastRagAnswerService,
            testCaseCrudService,
            testCaseSearchService,
            evidenceRegistrar,
            Optional.empty()
        );
    }

    public AgentRuntimeRagService(
        FastRagAnswerService fastRagAnswerService,
        Optional<TestCaseCrudService> testCaseCrudService,
        Optional<TestCaseSearchService> testCaseSearchService
    ) {
        this(
            fastRagAnswerService,
            testCaseCrudService,
            testCaseSearchService,
            Optional.empty(),
            Optional.empty()
        );
    }

    AgentRuntimeRagService(
        FastRagAnswerService fastRagAnswerService,
        Optional<TestCaseCrudService> testCaseCrudService
    ) {
        this(fastRagAnswerService, testCaseCrudService, Optional.empty());
    }

    AgentRuntimeRagService(FastRagAnswerService fastRagAnswerService) {
        this(fastRagAnswerService, Optional.empty(), Optional.empty());
    }

    public Mono<AgentRuntimeObservation> retrieve(AgentRuntimeDecision decision, AgentRuntimeState state) {
        Optional<UUID> tmsTestCaseId = tmsTestCaseId(decision, state);
        if (tmsTestCaseId.isPresent()) {
            return retrieveTmsTestCase(tmsTestCaseId.get(), state);
        }
        if (isTmsTitleLookup(decision, state) && testCaseSearchService != null) {
            return retrieveTmsTitleLookup(decision, state);
        }
        RagQueryRequest request = request(decision, state);
        if (request.query() == null || request.query().isBlank()) {
            return Mono.just(new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.FAILURE,
                "Нужно указать RAG-запрос.",
                AgentRuntimeRagFailureDetails.missingQuery().toMap()
            ));
        }
        return fastRagAnswerService.answer(request)
            .flatMap(answer -> registerEvidence(state, answer)
                .thenReturn(toObservation(answer)))
            .switchIfEmpty(Mono.just(AgentRuntimeObservation.unsupported("CALL_RAG", NO_FAST_RAG_ANSWER)))
            .onErrorResume(error -> Mono.just(new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.FAILURE,
                errorMessage(error),
                AgentRuntimeRagFailureDetails.executionError(error).toMap()
            )));
    }

    private Mono<Void> registerEvidence(AgentRuntimeState state, RagAnswer answer) {
        return evidenceRegistrar == null ? Mono.empty() : evidenceRegistrar.register(state, answer);
    }

    private Mono<AgentRuntimeObservation> retrieveTmsTestCase(
        UUID testCaseId,
        AgentRuntimeState state
    ) {
        if (testCaseCrudService == null) {
            return Mono.just(new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.UNSUPPORTED,
                "TMS test case reference was found, but the TMS reader is not available.",
                Map.of(
                    "decisionType", "CALL_RAG",
                    "evidenceType", "TMS_TEST_CASE",
                    "testCaseId", testCaseId.toString()
                )
            ));
        }
        return testCaseCrudService.getTestCase(testCaseId)
            .flatMap(testCase -> {
                String summary = formatTestCase(testCase);
                return registerTmsEvidence(state, testCase, summary)
                    .thenReturn(toTmsObservation(testCase));
            })
            .onErrorResume(error -> Mono.just(new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.FAILURE,
                errorMessage(error),
                Map.of(
                    "decisionType", "CALL_RAG",
                    "evidenceType", "TMS_TEST_CASE",
                    "testCaseId", testCaseId.toString(),
                    "errorType", error.getClass().getSimpleName()
                )
            )));
    }

    private Mono<AgentRuntimeObservation> retrieveTmsTitleLookup(AgentRuntimeDecision decision, AgentRuntimeState state) {
        List<String> queries = tmsTitleLookupQueries(request(decision, state).query());
        if (queries.isEmpty()) {
            return Mono.just(tmsTitleLookupEmptyObservation(""));
        }
        return Flux.fromIterable(queries)
            .concatMap(query -> testCaseSearchService.searchByText(null, query, 0, 20)
                .map(response -> new TmsTitleLookupAttempt(query, response)))
            .filter(attempt -> attempt.response() != null
                && attempt.response().content() != null
                && !attempt.response().content().isEmpty())
            .next()
            .flatMap(attempt -> registerTmsTitleLookupEvidence(
                    state,
                    attempt.response().content()
                )
                .thenReturn(toTmsTitleLookupObservation(attempt)))
            .switchIfEmpty(Mono.just(tmsTitleLookupEmptyObservation(queries.getFirst())))
            .onErrorResume(error -> Mono.just(new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.FAILURE,
                errorMessage(error),
                Map.of(
                    "decisionType", "CALL_RAG",
                    "evidenceType", "TMS_TEST_CASE_TITLE_LOOKUP",
                    "intent", "test_case_title_lookup",
                    "errorType", error.getClass().getSimpleName()
                )
            )));
    }

    private Mono<Void> registerTmsEvidence(
        AgentRuntimeState state,
        TestCaseResponse testCase,
        String excerpt
    ) {
        return tmsEvidenceRegistrar == null
            ? Mono.empty()
            : tmsEvidenceRegistrar.register(state, testCase, excerpt);
    }

    private Mono<Void> registerTmsTitleLookupEvidence(
        AgentRuntimeState state,
        List<TestCaseResponse> testCases
    ) {
        return tmsEvidenceRegistrar == null
            ? Mono.empty()
            : tmsEvidenceRegistrar.registerTitleLookup(state, testCases);
    }

    private AgentRuntimeObservation toTmsTitleLookupObservation(TmsTitleLookupAttempt attempt) {
        List<TestCaseResponse> testCases = attempt.response().content();
        List<String> titles = testCases.stream()
            .map(TestCaseResponse::title)
            .filter(this::hasText)
            .distinct()
            .toList();
        String summary = formatTitleList(titles, attempt.query());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("decisionType", "CALL_RAG");
        details.put("evidenceType", "TMS_TEST_CASE_TITLE_LOOKUP");
        details.put("intent", "test_case_title_lookup");
        details.put("terminalAnswer", true);
        details.put("sourceCount", titles.size());
        details.put("searchQuery", attempt.query());
        details.put("totalElements", attempt.response().totalElements());
        details.put("testCaseIds", testCases.stream()
            .map(TestCaseResponse::id)
            .filter(id -> id != null)
            .map(UUID::toString)
            .toList());
        details.put("titles", titles);
        return new AgentRuntimeObservation(
            "CALL_RAG",
            AgentRuntimeObservation.Status.SUCCESS,
            summary,
            details
        );
    }

    private AgentRuntimeObservation tmsTitleLookupEmptyObservation(String query) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("decisionType", "CALL_RAG");
        details.put("evidenceType", "TMS_TEST_CASE_TITLE_LOOKUP");
        details.put("intent", "test_case_title_lookup");
        details.put("sourceCount", 0);
        details.put("searchQuery", query);
        details.put("failureCode", SourceFailureCode.NO_RELEVANT_CHUNK.name());
        details.put("retryable", SourceFailureCode.NO_RELEVANT_CHUNK.retryable());
        return new AgentRuntimeObservation(
            "CALL_RAG",
            AgentRuntimeObservation.Status.FAILURE,
            "По TMS-поиску не найдено тест-кейсов, связанных с указанной функциональностью.",
            details
        );
    }

    private AgentRuntimeObservation toObservation(RagAnswer answer) {
        AgentRuntimeRagObservationDetails observationDetails = new AgentRuntimeRagObservationDetails(answer);
        Map<String, Object> details = observationDetails.toMap();
        boolean hasEvidence = answer != null
            && answer.sourceCitations() != null
            && answer.sourceCitations().stream().anyMatch(java.util.Objects::nonNull);
        if (!hasEvidence) {
            Map<String, Object> failureDetails = new LinkedHashMap<>(details);
            failureDetails.put("failureCode", SourceFailureCode.NO_RELEVANT_CHUNK.name());
            failureDetails.put("retryable", SourceFailureCode.NO_RELEVANT_CHUNK.retryable());
            return new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.FAILURE,
                answer == null ? NO_FAST_RAG_ANSWER : answer.answer(),
                failureDetails
            );
        }
        return new AgentRuntimeObservation(
            "CALL_RAG",
            AgentRuntimeObservation.Status.SUCCESS,
            answer.answer(),
            details
        );
    }

    private AgentRuntimeObservation toTmsObservation(TestCaseResponse testCase) {
        String summary = formatTestCase(testCase);
        return new AgentRuntimeObservation(
            "CALL_RAG",
            AgentRuntimeObservation.Status.SUCCESS,
            summary,
            tmsObservationDetails(testCase, summary)
        );
    }

    private RagQueryRequest request(AgentRuntimeDecision decision, AgentRuntimeState state) {
        UniversalRequest universalRequest = state == null ? null : state.request();
        return AgentRuntimeRagRequestArguments.from(decision, universalRequest)
            .toRagQueryRequest(universalRequest);
    }

    private Optional<UUID> tmsTestCaseId(AgentRuntimeDecision decision, AgentRuntimeState state) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        Optional<UUID> explicitTestCaseId = firstUuidValue(arguments, "testCaseId", "tmsTestCaseId");
        if (explicitTestCaseId.isPresent()) {
            return explicitTestCaseId;
        }
        Optional<UUID> contextReferenceTestCaseId = contextReferenceTestCaseId(arguments, state);
        if (contextReferenceTestCaseId.isPresent()) {
            return contextReferenceTestCaseId;
        }

        List<String> candidates = new ArrayList<>();
        addCandidate(candidates, arguments.value("testCaseId"));
        addCandidate(candidates, arguments.value("tmsTestCaseId"));
        addCandidate(candidates, arguments.value("targetId"));
        addCandidate(candidates, arguments.value("id"));
        addCandidate(candidates, arguments.value("sourceId"));
        addCandidate(candidates, arguments.value("sourceUri"));
        addCandidate(candidates, arguments.value("url"));
        for (String candidate : candidates) {
            Optional<UUID> pathMatch = tmsReferenceId(candidate);
            if (pathMatch.isPresent()) {
                return pathMatch;
            }
        }
        return Optional.empty();
    }

    private boolean isTmsTitleLookup(AgentRuntimeDecision decision, AgentRuntimeState state) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        String intent = firstNonBlank(
            stringValue(arguments.value("intent")),
            stringValue(arguments.value("action"))
        );
        if ("test_case_title_lookup".equalsIgnoreCase(intent)) {
            return true;
        }
        String query = request(decision, state).query();
        if (!hasText(query)) {
            return false;
        }
        String lower = query.toLowerCase(Locale.ROOT);
        return containsAny(lower, "тест", "test", "test-case", "test case", "tms")
            && containsAny(lower, "назв", "список", "перечень", "names", "titles", "list")
            && containsAny(lower, "функциональ", "связан", "related", "feature", "functionality", "по ");
    }

    private List<String> tmsTitleLookupQueries(String query) {
        String normalized = normalizeTmsSearchQuery(query);
        if (!hasText(normalized)) {
            return List.of();
        }
        Set<String> queries = new LinkedHashSet<>();
        queries.add(normalized);
        addPaymentCardTitleLookupQueries(query, queries);
        String withoutBankingQualifier = normalized
            .replace("банковской", " ")
            .replace("банковская", " ")
            .replace("bank", " ")
            .replaceAll("\\s+", " ")
            .trim();
        if (hasText(withoutBankingQualifier)) {
            queries.add(withoutBankingQualifier);
        }
        return List.copyOf(queries);
    }

    private void addPaymentCardTitleLookupQueries(String query, Set<String> queries) {
        if (!hasText(query) || queries == null) {
            return;
        }
        String lower = query.toLowerCase(Locale.ROOT);
        boolean paymentIntent = containsAny(lower, "оплат", "оплач", "платеж", "payment", "pay");
        boolean cardIntent = containsAny(lower, "карт", "card");
        if (paymentIntent && cardIntent) {
            queries.add("оплата банковской картой");
            queries.add("оплата картой");
            queries.add("card payment");
        }
        if (containsAny(lower, "3-d", "3d", "secure", "challenge")) {
            queries.add("3-D Secure");
        }
        if (containsAny(lower, "недостат", "средств", "funds", "insufficient")) {
            queries.add("недостаточно средств");
        }
    }

    private String normalizeTmsSearchQuery(String query) {
        if (!hasText(query)) {
            return "";
        }
        Set<String> stopWords = Set.of(
            "верни", "мне", "все", "всех", "названия", "название", "названий",
            "тестов", "тесты", "тест", "тесткейсов", "тест-кейсов", "связанных", "связанные",
            "с", "со", "по", "для", "функциональностью", "функциональности", "ответь",
            "только", "списком", "перечень", "без", "пояснений", "all", "names", "titles",
            "tests", "test", "related", "feature", "functionality", "list", "only",
            "найди", "через", "семантический", "поиск", "сценарию", "пользователь",
            "возможны", "отказ", "из", "за", "id", "найденных", "кейсы", "кейсов",
            "тест-кейсы", "тест-кейс"
        );
        String[] tokens = query.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+");
        List<String> useful = new ArrayList<>();
        for (String token : tokens) {
            if (token == null || token.isBlank() || stopWords.contains(token) || token.length() < 2) {
                continue;
            }
            useful.add(token);
        }
        return String.join(" ", useful).trim();
    }

    private String formatTitleList(List<String> titles, String query) {
        if (titles == null || titles.isEmpty()) {
            return "По TMS-поиску не найдено тест-кейсов, связанных с указанной функциональностью.";
        }
        StringBuilder answer = new StringBuilder();
        for (int index = 0; index < titles.size(); index++) {
            if (index > 0) {
                answer.append('\n');
            }
            answer.append(index + 1).append(". ").append(titles.get(index));
        }
        return answer.toString();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private boolean containsAny(String value, String... candidates) {
        if (value == null || candidates == null) {
            return false;
        }
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank() && value.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private Optional<UUID> firstUuidValue(AgentRuntimeDecisionArgumentsSnapshot arguments, String... names) {
        if (arguments == null || names == null) {
            return Optional.empty();
        }
        for (String name : names) {
            Optional<UUID> value = singleUuidValue(arguments.value(name));
            if (value.isPresent()) {
                return value;
            }
        }
        return Optional.empty();
    }

    private Optional<UUID> contextReferenceTestCaseId(
        AgentRuntimeDecisionArgumentsSnapshot arguments,
        AgentRuntimeState state
    ) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return Optional.empty();
        }
        Object referencesValue = state.context().payload().get(AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY);
        String requested = firstNonBlank(
            stringValue(arguments.value("contextReferenceId")),
            stringValue(arguments.value("referenceId")),
            stringValue(arguments.value("sourceId")),
            stringValue(arguments.value("sourceUri"))
        );
        if (referencesValue instanceof AgentContextReferences references) {
            return references.references().stream()
                .filter(this::isTmsTestCaseReference)
                .filter(reference -> referenceMatches(reference, requested))
                .map(reference -> tmsReferenceId(firstNonBlank(reference.sourceUri(), reference.sourceId())))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .findFirst();
        }
        AgentContextReferencePayloadView view = AgentContextReferencePayloadView.from(referencesValue);
        Object rawReferences = view.value("references");
        if (!(rawReferences instanceof List<?> items)) {
            return Optional.empty();
        }
        return items.stream()
            .map(AgentContextReferencePayloadView::from)
            .filter(item -> "TMS_TEST_CASE".equalsIgnoreCase(stringValue(item.value("type"))))
            .filter(item -> referenceMatches(item, requested))
            .map(item -> tmsReferenceId(firstNonBlank(stringValue(item.value("sourceUri")), stringValue(item.value("sourceId")))))
            .filter(Optional::isPresent)
            .map(Optional::get)
            .findFirst();
    }

    private boolean isTmsTestCaseReference(AgentContextReference reference) {
        return reference != null && reference.type() == AgentContextReferenceType.TMS_TEST_CASE;
    }

    private boolean referenceMatches(AgentContextReference reference, String requested) {
        if (requested == null || requested.isBlank()) {
            return true;
        }
        return requested.equals(reference.referenceId())
            || requested.equals(reference.sourceId())
            || requested.equals(reference.sourceUri());
    }

    private boolean referenceMatches(AgentContextReferencePayloadView reference, String requested) {
        if (requested == null || requested.isBlank()) {
            return true;
        }
        return requested.equals(stringValue(reference.value("referenceId")))
            || requested.equals(stringValue(reference.value("sourceId")))
            || requested.equals(stringValue(reference.value("sourceUri")));
    }

    private Optional<UUID> singleUuidValue(Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        return singleUuid(text);
    }

    private Optional<UUID> tmsReferenceId(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        Matcher uriMatcher = TMS_TEST_CASE_URI.matcher(value);
        if (uriMatcher.find()) {
            return parseUuid(uriMatcher.group(1));
        }
        Matcher pathMatcher = TMS_TEST_CASE_PATH.matcher(value);
        if (pathMatcher.find()) {
            return parseUuid(pathMatcher.group(1));
        }
        return singleUuid(value);
    }

    private Optional<UUID> singleUuid(String value) {
        Matcher matcher = UUID_PATTERN.matcher(value);
        UUID result = null;
        int count = 0;
        while (matcher.find()) {
            count++;
            if (count > 1) {
                return Optional.empty();
            }
            result = parseUuid(matcher.group()).orElse(null);
        }
        return Optional.ofNullable(result);
    }

    private Optional<UUID> parseUuid(String value) {
        try {
            return Optional.of(UUID.fromString(value));
        } catch (RuntimeException error) {
            return Optional.empty();
        }
    }

    private void addCandidate(List<String> candidates, Object value) {
        String text = stringValue(value);
        if (text != null && !text.isBlank()) {
            candidates.add(text);
        }
    }

    private String stringValue(Object value) {
        return AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private Map<String, Object> tmsObservationDetails(TestCaseResponse testCase, String summary) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("sourceCount", 1);
        details.put("evidenceType", "TMS_TEST_CASE");
        details.put("testCaseId", testCase.id() == null ? "" : testCase.id().toString());
        details.put("sourceUri", testCase.id() == null ? "" : "tms:test-case:" + testCase.id());
        details.put("sources", List.of(tmsSourceDetails(testCase, summary)));
        details.put("testCase", testCaseDetails(testCase));
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private Map<String, Object> tmsSourceDetails(TestCaseResponse testCase, String summary) {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("sourceName", testCase.id() == null ? "TMS test case" : "TMS test case " + testCase.id());
        source.put("textSnippet", summary);
        source.put("metadata", Map.of(
            "docType", "tms_test_case",
            "testCaseId", testCase.id() == null ? "" : testCase.id().toString()
        ));
        return source;
    }

    private Map<String, Object> testCaseDetails(TestCaseResponse testCase) {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "id", testCase.id());
        putIfPresent(details, "projectId", testCase.projectId());
        putIfPresent(details, "sourceId", testCase.sourceId());
        putIfPresent(details, "title", testCase.title());
        putIfPresent(details, "description", testCase.description());
        putIfPresent(details, "type", testCase.type());
        putIfPresent(details, "priority", testCase.priority());
        putIfPresent(details, "status", testCase.status());
        putIfPresent(details, "preconditions", testCase.preconditions());
        putIfPresent(details, "steps", stepDetails(testCase.steps()));
        putIfPresent(details, "expectedResult", testCase.expectedResult());
        if (testCase.testData() != null && !testCase.testData().isEmpty()) {
            details.put("testData", testCase.testData());
        }
        details.put("automated", testCase.automated());
        putIfPresent(details, "automatedTestId", testCase.automatedTestId());
        putIfPresent(details, "progress", testCase.progress());
        putIfPresent(details, "createdBy", testCase.createdBy());
        putIfPresent(details, "createdAt", testCase.createdAt());
        putIfPresent(details, "updatedBy", testCase.updatedBy());
        putIfPresent(details, "updatedAt", testCase.updatedAt());
        return details;
    }

    private List<Map<String, Object>> stepDetails(List<TestCaseStep> steps) {
        if (steps == null || steps.isEmpty()) {
            return List.of();
        }
        return steps.stream()
            .map(step -> {
                Map<String, Object> item = new LinkedHashMap<>();
                putIfPresent(item, "order", step.order());
                putIfPresent(item, "action", step.action());
                putIfPresent(item, "testData", step.testData());
                putIfPresent(item, "expectedResult", step.expectedResult());
                return item;
            })
            .toList();
    }

    private String formatTestCase(TestCaseResponse testCase) {
        StringBuilder builder = new StringBuilder();
        builder.append("TMS test case content");
        appendLine(builder, "ID", testCase.id());
        appendLine(builder, "Title", testCase.title());
        appendLine(builder, "Description", testCase.description());
        appendLine(builder, "Type", testCase.type());
        appendLine(builder, "Priority", testCase.priority());
        appendLine(builder, "Status", testCase.status());
        appendLine(builder, "Preconditions", testCase.preconditions());
        appendSteps(builder, testCase.steps());
        appendLine(builder, "Expected result", testCase.expectedResult());
        if (testCase.testData() != null && !testCase.testData().isEmpty()) {
            appendLine(builder, "Test data", testCase.testData());
        }
        appendLine(builder, "Automated", testCase.automated());
        appendLine(builder, "Progress", testCase.progress());
        return builder.toString();
    }

    private void appendSteps(StringBuilder builder, List<TestCaseStep> steps) {
        if (steps == null || steps.isEmpty()) {
            return;
        }
        builder.append("\nSteps:");
        for (TestCaseStep step : steps) {
            int order = step.order() == null ? 0 : step.order();
            builder.append("\n").append(order > 0 ? order : "-").append(". ");
            builder.append(nullToEmpty(step.action()));
            appendInline(builder, "testData", step.testData());
            appendInline(builder, "expected", step.expectedResult());
        }
    }

    private void appendLine(StringBuilder builder, String label, Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        if (text != null && !text.isBlank()) {
            builder.append("\n").append(label).append(": ").append(text);
        }
    }

    private void appendInline(StringBuilder builder, String label, Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        if (text != null && !text.isBlank()) {
            builder.append(" | ").append(label).append(": ").append(text);
        }
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private String errorMessage(Throwable error) {
        return AgentRuntimeLogSanitizer.errorSummary(error);
    }

    /**
     * Хранит компактный набор данных TMS Title Lookup Attempt, передаваемый внутри контура agent runtime.
     */
    private record TmsTitleLookupAttempt(String query, TestCaseSearchResponse response) {
    }
}
