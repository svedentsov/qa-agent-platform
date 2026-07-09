package com.svedentsov.qa.rag.fast;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.retrieval.DocumentFtsRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.application.service.FileContentService;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class RagFastPathGoldenBenchmarkTest {

    private static final Path REPORT_PATH = Path.of("build", "reports", "rag-fast-path-benchmark.json");

    @Mock
    private KnowledgeBaseService knowledgeBaseService;

    @Mock
    private FileContentService fileContentService;

    @Mock
    private DocumentFtsRepository ftsRepository;

    @Mock
    private FileMetadataRepository fileMetadataRepository;

    @Mock
    private SecurityContextAccessor securityContextAccessor;

    @Mock
    private FastRagFactIndexService factIndexService;

    @Mock
    private RagResponseProcessor responseProcessor;

    private final ObjectMapper objectMapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private FastPathGoldenFixture fixture;
    private FastRagAnswerService service;
    private Map<String, GoldenDocument> documentsBySource;

    @BeforeEach
    void setUp() throws IOException {
        fixture = loadFixture();
        documentsBySource = fixture.documents().stream()
                .collect(Collectors.toMap(GoldenDocument::sourceName, document -> document, (a, b) -> a, LinkedHashMap::new));

        FastRagEligibilityPolicy eligibilityPolicy = new FastRagEligibilityPolicy(true, 240, 2048, 4);
        FastRagDocumentProvider documentProvider = new FastRagDocumentProvider(
                eligibilityPolicy,
                knowledgeBaseService,
                fileContentService,
                ftsRepository,
                fileMetadataRepository,
                securityContextAccessor,
                true,
                4,
                "knowledge_page,confluence_page,external_research"
        );
        FastRagFactAnswerBuilder factAnswerBuilder = new FastRagFactAnswerBuilder(responseProcessor);
        FastRagNoAnswerPolicy noAnswerPolicy = new FastRagNoAnswerPolicy(responseProcessor);
        FastRagCitationSelector citationSelector = new FastRagCitationSelector();
        FastRagConfidenceGate confidenceGate = new FastRagConfidenceGate(factAnswerBuilder);
        service = new FastRagAnswerService(
                eligibilityPolicy,
                documentProvider,
                factIndexService,
                factAnswerBuilder,
                noAnswerPolicy,
                new FastRagDocumentAnswerSynthesizer(
                        noAnswerPolicy,
                        citationSelector,
                        confidenceGate,
                        responseProcessor
                )
        );

        lenient().when(knowledgeBaseService.getDocuments(anyList())).thenReturn(Flux.empty());
        lenient().when(fileContentService.getDocuments(anyList())).thenReturn(Flux.empty());
        lenient().when(responseProcessor.stabilizeFinalAnswerFromSources(anyString(), anyList(), anyString()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(factIndexService.lookup(anyString(), anyInt(), anyList()))
                .thenAnswer(invocation -> Mono.just(factsFor(invocation.getArgument(0), List.of())));
        lenient().when(factIndexService.lookup(anyString(), anyInt(), anyList(), anyList()))
                .thenAnswer(invocation -> Mono.just(factsFor(invocation.getArgument(0), invocation.getArgument(3))));
        lenient().when(ftsRepository.searchByKeywords(anyString(), anyInt(), anyList()))
                .thenAnswer(invocation -> Mono.just(documentsFor(invocation.getArgument(0), List.of())));
        lenient().when(ftsRepository.searchByKeywords(anyString(), anyInt(), anyList(), anyList()))
                .thenAnswer(invocation -> Mono.just(documentsFor(invocation.getArgument(0), invocation.getArgument(3))));
    }

    @Test
    void goldenDatasetCoversRequiredQueryVolumeAndQuality() {
        List<ExpandedCase> cases = expandedCases();

        assertThat(cases).hasSizeGreaterThanOrEqualTo(fixture.minimumExpandedQueries());
        cases.forEach(this::assertGoldenCase);
    }

    @Test
    void benchmarkWarmEligibleFastPathLatency() throws IOException {
        List<ExpandedCase> eligibleCases = expandedCases().stream()
                .filter(testCase -> !FastRagRoute.FULL_RAG_FALLBACK.name().equals(testCase.expectedRoute()))
                .toList();

        assertThat(eligibleCases).isNotEmpty();

        for (int i = 0; i < fixture.latencyGate().warmupIterations(); i++) {
            answer(eligibleCases.get(i % eligibleCases.size()));
        }

        List<Long> durationsNanos = new ArrayList<>(fixture.latencyGate().measurementIterations());
        Map<String, Integer> routeCounts = new LinkedHashMap<>();
        for (int i = 0; i < fixture.latencyGate().measurementIterations(); i++) {
            ExpandedCase testCase = eligibleCases.get(i % eligibleCases.size());
            long started = System.nanoTime();
            RagAnswer answer = answer(testCase);
            durationsNanos.add(System.nanoTime() - started);
            routeCounts.merge(answer.finalPrompt(), 1, Integer::sum);
        }

        BenchmarkReport report = BenchmarkReport.from(
                fixture.name(),
                eligibleCases.size(),
                fixture.latencyGate().measurementIterations(),
                routeCounts,
                durationsNanos
        );
        Files.createDirectories(REPORT_PATH.getParent());
        objectMapper.writeValue(REPORT_PATH.toFile(), report);

        assertThat(report.p95Ms()).isLessThanOrEqualTo(fixture.latencyGate().p95Ms());
        assertThat(report.p99Ms()).isLessThanOrEqualTo(fixture.latencyGate().p99Ms());
    }

    private FastPathGoldenFixture loadFixture() throws IOException {
        try (InputStream input = getClass().getResourceAsStream("/rag/fast-path-golden-2026-06-26.json")) {
            assertThat(input).as("golden fixture resource").isNotNull();
            return objectMapper.readValue(input, FastPathGoldenFixture.class);
        }
    }

    private List<ExpandedCase> expandedCases() {
        List<ExpandedCase> result = new ArrayList<>();
        for (GoldenCase goldenCase : fixture.cases()) {
            for (String query : goldenCase.queries()) {
                result.add(new ExpandedCase(goldenCase, query));
            }
        }
        return result;
    }

    private void assertGoldenCase(ExpandedCase testCase) {
        RagAnswer answer = service.answer(request(testCase.query())).block(Duration.ofSeconds(2));
        if (FastRagRoute.FULL_RAG_FALLBACK.name().equals(testCase.expectedRoute())) {
            assertThat(answer).as(testCase.id()).isNull();
            return;
        }

        assertThat(answer).as(testCase.id()).isNotNull();
        assertThat(answer.finalPrompt()).as(testCase.id()).isEqualTo(testCase.expectedRoute());
        if (testCase.expectNoAnswer()) {
            assertThat(answer.answer()).as(testCase.id()).contains("не нашел");
        }
        if (!testCase.expectedContains().isEmpty()) {
            assertThat(answer.answer()).as(testCase.id()).contains(testCase.expectedContains().toArray(String[]::new));
        }
        if (!testCase.forbiddenContains().isEmpty()) {
            assertThat(answer.answer()).as(testCase.id()).doesNotContain(testCase.forbiddenContains().toArray(String[]::new));
        }
        assertThat(answer.sourceCitations()).as(testCase.id()).isNotEmpty();
        assertThat(answer.sourceCitations().stream().map(citation -> citation.sourceName()).toList())
                .as(testCase.id())
                .containsOnlyElementsOf(testCase.expectedSources());
        answer.sourceCitations().forEach(citation ->
                assertThat(citation.metadata()).as(testCase.id())
                        .containsKeys("rag_fast_level", "rag_index_freshness", "rag_acl_decision"));
    }

    private RagAnswer answer(ExpandedCase testCase) {
        RagAnswer answer = service.answer(request(testCase.query())).block(Duration.ofSeconds(2));
        assertThat(answer).as(testCase.id()).isNotNull();
        assertThat(answer.finalPrompt()).as(testCase.id()).isEqualTo(testCase.expectedRoute());
        return answer;
    }

    private RagQueryRequest request(String query) {
        return new RagQueryRequest(query, UUID.randomUUID(), null, null, null, List.of(), List.of(), null, null);
    }

    private List<Document> documentsFor(String query, List<String> sourceNames) {
        if (sourceNames != null && !sourceNames.isEmpty()) {
            return sourceNames.stream()
                    .map(documentsBySource::get)
                    .filter(document -> document != null)
                    .map(this::toDocument)
                    .toList();
        }
        String lower = query == null ? "" : query.toLowerCase(Locale.ROOT);
        if (lower.contains("badge") || lower.contains("decorative")) {
            return List.of(toDocument(documentsBySource.get("RAG Fast Weak 20260626")));
        }
        return List.of();
    }

    private Document toDocument(GoldenDocument document) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source", document.sourceName());
        metadata.put("chunkId", "kb::" + document.id() + ":p0:c0");
        metadata.put("doc_type", document.docType());
        metadata.put("source_version", document.sourceVersion());
        return new Document(document.text(), metadata);
    }

    private List<FastRagFact> factsFor(String query, List<String> sourceNames) {
        String lower = query == null ? "" : query.toLowerCase(Locale.ROOT);
        if (lower.contains("badge") || lower.contains("decorative")) {
            return List.of();
        }
        if ((sourceNames == null || sourceNames.isEmpty()) && lower.contains("gold")) {
            GoldenDocument document = documentsBySource.get("RAG Fast Plans 20260626");
            return List.of(
                    fact(document, "Gold plan", "sla", "1 hour"),
                    fact(document, "Gold plan", "owner", "Support C")
            );
        }
        return List.of();
    }

    private FastRagFact fact(GoldenDocument document, String entity, String attribute, String value) {
        return new FastRagFact(
                UUID.randomUUID(),
                "kb::" + document.id(),
                document.sourceName(),
                document.docType(),
                document.sourceVersion(),
                entity,
                attribute,
                value,
                1.0,
                document.text(),
                0,
                document.text().length(),
                Map.of("doc_type", document.docType(), "page_id", document.id())
        );
    }

    private record FastPathGoldenFixture(
            String name,
            int minimumExpandedQueries,
            LatencyGate latencyGate,
            List<GoldenDocument> documents,
            List<GoldenCase> cases
    ) {
    }

    private record LatencyGate(int warmupIterations, int measurementIterations, double p95Ms, double p99Ms) {
    }

    private record GoldenDocument(String id, String sourceName, String docType, String sourceVersion, String text) {
    }

    private record GoldenCase(
            String id,
            String expectedRoute,
            List<String> expectedSources,
            boolean expectNoAnswer,
            List<String> expectedContains,
            List<String> forbiddenContains,
            List<String> queries
    ) {
    }

    private record ExpandedCase(GoldenCase goldenCase, String query) {
        String id() {
            return goldenCase.id() + " :: " + query;
        }

        String expectedRoute() {
            return goldenCase.expectedRoute();
        }

        List<String> expectedSources() {
            return goldenCase.expectedSources() == null ? List.of() : goldenCase.expectedSources();
        }

        boolean expectNoAnswer() {
            return goldenCase.expectNoAnswer();
        }

        List<String> expectedContains() {
            return goldenCase.expectedContains() == null ? List.of() : goldenCase.expectedContains();
        }

        List<String> forbiddenContains() {
            return goldenCase.forbiddenContains() == null ? List.of() : goldenCase.forbiddenContains();
        }
    }

    private record BenchmarkReport(
            String fixtureName,
            int eligibleCaseCount,
            int iterations,
            Map<String, Integer> routeCounts,
            double p50Ms,
            double p95Ms,
            double p99Ms,
            double maxMs
    ) {
        static BenchmarkReport from(String fixtureName, int eligibleCaseCount, int iterations,
                                    Map<String, Integer> routeCounts, List<Long> durationsNanos) {
            List<Double> millis = durationsNanos.stream()
                    .map(duration -> duration / 1_000_000.0)
                    .sorted(Comparator.naturalOrder())
                    .toList();
            return new BenchmarkReport(
                    fixtureName,
                    eligibleCaseCount,
                    iterations,
                    routeCounts,
                    percentile(millis, 0.50),
                    percentile(millis, 0.95),
                    percentile(millis, 0.99),
                    millis.get(millis.size() - 1)
            );
        }

        private static double percentile(List<Double> sortedValues, double percentile) {
            if (sortedValues.isEmpty()) {
                return 0.0;
            }
            int index = (int) Math.ceil(percentile * sortedValues.size()) - 1;
            index = Math.max(0, Math.min(index, sortedValues.size() - 1));
            return sortedValues.get(index);
        }
    }

    private enum FastRagRoute {
        FAST_FACT_INDEX,
        FAST_INDEXED_EXTRACTIVE,
        FULL_RAG_FALLBACK
    }
}
