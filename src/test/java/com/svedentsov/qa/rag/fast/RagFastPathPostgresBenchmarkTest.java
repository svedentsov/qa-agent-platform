package com.svedentsov.qa.rag.fast;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.retrieval.DocumentFtsRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.testsupport.DataR2dbcSliceSupportConfig;
import com.svedentsov.qa.web.application.service.FileContentService;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.data.r2dbc.DataR2dbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DataR2dbcTest
@Import(DataR2dbcSliceSupportConfig.class)
@Testcontainers(disabledWithoutDocker = true)
class RagFastPathPostgresBenchmarkTest {

    private static final int WARMUP_ITERATIONS = 30;
    private static final int MEASURED_ITERATIONS = 120;
    private static final double P95_BUDGET_MS = 50.0;
    private static final String DOC_TYPE = "knowledge_page";
    private static final String FACT_QUERY = "What SLA and owner does the Gold plan have?";
    private static final String FTS_QUERY = "In source \"RAG Postgres Beta\", what exact token is configured?";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () ->
                "r2dbc:postgresql://%s:%d/%s".formatted(
                        postgres.getHost(), postgres.getFirstMappedPort(), postgres.getDatabaseName()));
        registry.add("spring.r2dbc.username", postgres::getUsername);
        registry.add("spring.r2dbc.password", postgres::getPassword);
    }

    @Autowired
    private DatabaseClient databaseClient;

    @Autowired
    private ObjectMapper objectMapper;

    private FastRagAnswerService service;

    @BeforeEach
    void setUp() {
        initSchema();
        seedIndexedData();
        service = createService();
    }

    @Test
    void answersIndexedRoutesFromPostgresWithoutQualityRegression() {
        RagAnswer factAnswer = answer(FACT_QUERY);
        assertThat(factAnswer.modelName()).isEqualTo(FastRagAnswerService.FAST_FACT_MODEL_NAME);
        assertThat(factAnswer.finalPrompt()).isEqualTo(FastRagAnswerService.FAST_FACT_PROMPT_MARKER);
        assertThat(factAnswer.answer())
                .contains("Gold plan")
                .contains("1 hour")
                .contains("Support C");
        assertThat(factAnswer.sourceCitations()).hasSize(2);

        RagAnswer ftsAnswer = answer(FTS_QUERY);
        assertThat(ftsAnswer.modelName()).isEqualTo(FastRagAnswerService.FAST_INDEXED_MODEL_NAME);
        assertThat(ftsAnswer.finalPrompt()).isEqualTo(FastRagAnswerService.FAST_INDEXED_PROMPT_MARKER);
        assertThat(ftsAnswer.answer())
                .contains("CACHE-TOKEN-914")
                .doesNotContain("DECOY-TOKEN");
        assertThat(ftsAnswer.sourceCitations()).hasSize(1);
        assertThat(ftsAnswer.sourceCitations().getFirst().sourceName()).isEqualTo("RAG Postgres Beta");
    }

    @Test
    void benchmarkedPostgresFastRoutesStayWithinFiftyMilliseconds() throws Exception {
        for (int i = 0; i < WARMUP_ITERATIONS; i++) {
            answer(FACT_QUERY);
            answer(FTS_QUERY);
        }

        RouteStats factStats = measureRoute("FAST_FACT_INDEX", () -> answer(FACT_QUERY));
        RouteStats ftsStats = measureRoute("FAST_INDEXED_EXTRACTIVE", () -> answer(FTS_QUERY));
        writeBenchmarkReport(factStats, ftsStats);

        assertThat(factStats.p95Ms()).isLessThan(P95_BUDGET_MS);
        assertThat(ftsStats.p95Ms()).isLessThan(P95_BUDGET_MS);
    }

    private FastRagAnswerService createService() {
        DocumentFtsRepository ftsRepository = new DocumentFtsRepository(databaseClient, objectMapper);
        FastRagFactIndexService factIndexService = new FastRagFactIndexService(databaseClient, objectMapper);
        FastRagEligibilityPolicy eligibilityPolicy = new FastRagEligibilityPolicy(true, 240, 2048, 4);
        FastRagDocumentProvider documentProvider = new FastRagDocumentProvider(
                eligibilityPolicy,
                mock(KnowledgeBaseService.class),
                mock(FileContentService.class),
                ftsRepository,
                mock(FileMetadataRepository.class),
                mock(SecurityContextAccessor.class),
                true,
                4,
                "knowledge_page,confluence_page,external_research"
        );
        RagResponseProcessor responseProcessor = mock(RagResponseProcessor.class);
        when(responseProcessor.stabilizeFinalAnswerFromSources(anyString(), anyList(), anyString()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        FastRagFactAnswerBuilder factAnswerBuilder = new FastRagFactAnswerBuilder(responseProcessor);
        FastRagNoAnswerPolicy noAnswerPolicy = new FastRagNoAnswerPolicy(responseProcessor);
        FastRagCitationSelector citationSelector = new FastRagCitationSelector();
        FastRagConfidenceGate confidenceGate = new FastRagConfidenceGate(factAnswerBuilder);
        return new FastRagAnswerService(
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
    }

    private RagAnswer answer(String query) {
        RagQueryRequest request = new RagQueryRequest(
                query,
                UUID.randomUUID(),
                null,
                4,
                0.7,
                List.of(),
                List.of(),
                null,
                null
        );
        return service.answer(request).block(Duration.ofSeconds(5));
    }

    private RouteStats measureRoute(String route, Supplier<RagAnswer> supplier) {
        List<Double> samples = new ArrayList<>(MEASURED_ITERATIONS);
        for (int i = 0; i < MEASURED_ITERATIONS; i++) {
            long started = System.nanoTime();
            RagAnswer answer = supplier.get();
            long elapsed = System.nanoTime() - started;
            assertThat(answer).isNotNull();
            samples.add(elapsed / 1_000_000.0);
        }
        return RouteStats.from(route, samples);
    }

    private void writeBenchmarkReport(RouteStats factStats, RouteStats ftsStats) throws Exception {
        Path reportPath = Path.of("build", "reports", "rag-fast-path-postgres-benchmark.json");
        Files.createDirectories(reportPath.getParent());
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("fixtureName", "rag-fast-path-postgres-2026-06-26");
        report.put("warmupIterationsPerRoute", WARMUP_ITERATIONS);
        report.put("measuredIterationsPerRoute", MEASURED_ITERATIONS);
        report.put("p95BudgetMs", P95_BUDGET_MS);
        report.put("routes", List.of(factStats.toReport(), ftsStats.toReport()));
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(reportPath.toFile(), report);
    }

    private void initSchema() {
        execute("""
                DO $$
                BEGIN
                    IF NOT EXISTS (SELECT 1 FROM pg_ts_config WHERE cfgname = 'russian_nostop') THEN
                        CREATE TEXT SEARCH CONFIGURATION public.russian_nostop (COPY = simple);
                    END IF;
                END;
                $$;
                """);
        execute("""
                CREATE TABLE IF NOT EXISTS vector_store (
                    id UUID PRIMARY KEY,
                    content TEXT,
                    metadata JSONB,
                    content_tsv TSVECTOR
                );
                """);
        execute("CREATE INDEX IF NOT EXISTS idx_content_tsv ON vector_store USING GIN(content_tsv)");
        execute("""
                CREATE INDEX IF NOT EXISTS idx_vector_store_doc_type_indexed
                    ON vector_store ((metadata ->> 'doc_type'))
                    WHERE COALESCE(metadata ->> 'index_status', 'INDEXED') = 'INDEXED'
                """);
        execute("""
                CREATE INDEX IF NOT EXISTS idx_vector_store_source_indexed
                    ON vector_store ((lower(metadata ->> 'source')))
                    WHERE COALESCE(metadata ->> 'index_status', 'INDEXED') = 'INDEXED'
                """);
        execute("""
                CREATE TABLE IF NOT EXISTS rag_fast_facts (
                    id UUID PRIMARY KEY,
                    document_id TEXT NOT NULL,
                    source_name TEXT NOT NULL,
                    source_type TEXT,
                    source_version TEXT,
                    entity TEXT NOT NULL,
                    entity_normalized TEXT NOT NULL,
                    attribute TEXT NOT NULL,
                    value TEXT NOT NULL,
                    confidence DOUBLE PRECISION NOT NULL DEFAULT 1.0,
                    source_span TEXT NOT NULL,
                    source_offset_start INTEGER,
                    source_offset_end INTEGER,
                    metadata JSONB DEFAULT '{}'::jsonb,
                    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
                );
                """);
        execute("CREATE INDEX IF NOT EXISTS idx_rag_fast_facts_entity_attr ON rag_fast_facts(entity_normalized, attribute)");
        execute("CREATE INDEX IF NOT EXISTS idx_rag_fast_facts_source_type ON rag_fast_facts(source_type)");
        execute("CREATE INDEX IF NOT EXISTS idx_rag_fast_facts_attr_source_entity ON rag_fast_facts(attribute, source_type, entity_normalized)");
        execute("CREATE INDEX IF NOT EXISTS idx_rag_fast_facts_source_name_lower ON rag_fast_facts ((lower(source_name)))");
        execute("TRUNCATE TABLE rag_fast_facts");
        execute("TRUNCATE TABLE vector_store");
    }

    private void seedIndexedData() {
        insertFact("kb::gold", "RAG Postgres Facts", "Gold plan", "gold plan", "sla", "1 hour",
                "plan Gold has SLA 1 hour and owner Support C", 0, 45);
        insertFact("kb::gold", "RAG Postgres Facts", "Gold plan", "gold plan", "owner", "Support C",
                "plan Gold has SLA 1 hour and owner Support C", 0, 45);
        insertFact("kb::bronze", "RAG Postgres Facts", "Bronze plan", "bronze plan", "sla", "12 hours",
                "plan Bronze has SLA 12 hours and owner Support A", 0, 49);
        insertFact("kb::bronze", "RAG Postgres Facts", "Bronze plan", "bronze plan", "owner", "Support A",
                "plan Bronze has SLA 12 hours and owner Support A", 0, 49);

        insertVectorDocument(
                "RAG Postgres Beta",
                """
                        RAG Postgres Beta indexed support card.
                        Exact token: CACHE-TOKEN-914.
                        Cache test code: CACHE-OK-204.
                        Release gate owner: Mira Ops.
                        API rate limit: 120 requests per minute.
                        """);
        insertVectorDocument(
                "RAG Postgres Decoy",
                """
                        RAG Postgres Decoy indexed support card.
                        Exact token: DECOY-TOKEN-000.
                        Cache test code: CACHE-FAIL-999.
                        Release gate owner: Wrong Team.
                        API rate limit: 900 requests per minute.
                        """);
        for (int i = 0; i < 80; i++) {
            insertVectorDocument(
                    "RAG Noise " + i,
                    "General indexed note " + i + " about onboarding, cafeteria, support handoffs and unrelated cache vocabulary.");
        }
    }

    private void insertFact(String documentId, String sourceName, String entity, String entityNormalized,
                            String attribute, String value, String sourceSpan, int start, int end) {
        databaseClient.sql("""
                        INSERT INTO rag_fast_facts (
                            id, document_id, source_name, source_type, source_version, entity, entity_normalized,
                            attribute, value, confidence, source_span, source_offset_start, source_offset_end, metadata
                        )
                        VALUES (
                            :id, :documentId, :sourceName, :sourceType, :sourceVersion, :entity, :entityNormalized,
                            :attribute, :value, :confidence, :sourceSpan, :sourceOffsetStart, :sourceOffsetEnd,
                            CAST(:metadata AS jsonb)
                        )
                        """)
                .bind("id", UUID.randomUUID())
                .bind("documentId", documentId)
                .bind("sourceName", sourceName)
                .bind("sourceType", DOC_TYPE)
                .bind("sourceVersion", "2026-06-26")
                .bind("entity", entity)
                .bind("entityNormalized", entityNormalized)
                .bind("attribute", attribute)
                .bind("value", value)
                .bind("confidence", 1.0)
                .bind("sourceSpan", sourceSpan)
                .bind("sourceOffsetStart", start)
                .bind("sourceOffsetEnd", end)
                .bind("metadata", "{\"doc_type\":\"knowledge_page\",\"index_status\":\"INDEXED\"}")
                .then()
                .block();
    }

    private void insertVectorDocument(String sourceName, String content) {
        String metadata = """
                {"source":"%s","doc_type":"knowledge_page","index_status":"INDEXED","chunkId":"%s"}
                """.formatted(sourceName, "pg-" + UUID.randomUUID()).trim();
        databaseClient.sql("""
                        INSERT INTO vector_store (id, content, metadata, content_tsv)
                        VALUES (:id, :content, CAST(:metadata AS jsonb), to_tsvector('public.russian_nostop', :content))
                        """)
                .bind("id", UUID.randomUUID())
                .bind("content", content)
                .bind("metadata", metadata)
                .then()
                .block();
    }

    private void execute(String sql) {
        databaseClient.sql(sql).then().block();
    }

    private record RouteStats(
            String route,
            double p50Ms,
            double p95Ms,
            double p99Ms,
            double maxMs
    ) {
        static RouteStats from(String route, List<Double> samples) {
            List<Double> sorted = samples.stream().sorted().toList();
            return new RouteStats(
                    route,
                    percentile(sorted, 50),
                    percentile(sorted, 95),
                    percentile(sorted, 99),
                    sorted.getLast()
            );
        }

        Map<String, Object> toReport() {
            Map<String, Object> routeReport = new LinkedHashMap<>();
            routeReport.put("route", route);
            routeReport.put("p50Ms", p50Ms);
            routeReport.put("p95Ms", p95Ms);
            routeReport.put("p99Ms", p99Ms);
            routeReport.put("maxMs", maxMs);
            return routeReport;
        }

        private static double percentile(List<Double> sorted, int percentile) {
            int index = (int) Math.ceil((percentile / 100.0) * sorted.size()) - 1;
            return sorted.get(Math.max(0, Math.min(sorted.size() - 1, index)));
        }
    }
}
