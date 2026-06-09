package com.svedentsov.qa.knowledge.decomposition.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionCategory;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.dto.CreateKnowledgeDecompositionCategoryRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategorySimulationRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.RollbackKnowledgeDecompositionCategoryRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.SuggestKnowledgeDecompositionCategoryRequest;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionCategoryRepository;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeDecompositionCategoryServiceTest {

    @Mock
    private KnowledgeDecompositionCategoryRepository repository;

    @Mock
    private KnowledgeDecompositionRunRepository runRepository;

    private KnowledgeDecompositionCategoryService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeDecompositionCategoryService(
                repository,
                runRepository,
                new ObjectMapper());
    }

    @Test
    void validateWithCatalogReportsKeywordAndFragmentTypeConflicts() {
        KnowledgeDecompositionCategory existing = category(
                "API_CONTRACT",
                "API контракт",
                "API_CONTRACT",
                """
                        {"method":"","path":""}
                        """,
                """
                        {"requiredAny":["method","path"]}
                        """,
                """
                        {"keywords":["api"],"patterns":["/api/[a-z-]+"]}
                        """);
        when(repository.findAllOrdered(true)).thenReturn(Flux.just(existing));

        CreateKnowledgeDecompositionCategoryRequest request = new CreateKnowledgeDecompositionCategoryRequest(
                "api duplicate",
                "Дублирующая API категория",
                "Проверка пересечений с существующим каталогом.",
                "Один контракт API на фрагмент.",
                Map.of("method", "", "path", ""),
                Map.of("requiredAny", List.of("method")),
                Map.of("keywords", List.of("api")),
                List.of("POST /api/payments"),
                "API_CONTRACT",
                "FUNCTIONAL",
                "HIGH",
                true,
                20,
                "GLOBAL",
                null,
                null);

        StepVerifier.create(service.validateWithCatalog(request))
                .assertNext(result -> {
                    assertThat(result.valid()).isTrue();
                    assertThat(result.errors()).isEmpty();
                    assertThat(result.conflicts()).extracting("conflictType")
                            .contains("SHARED_KEYWORD", "SAME_FRAGMENT_TYPE_OVERLAP");
                    assertThat(result.warnings()).anyMatch(warning -> warning.contains("пересечения"));
                })
                .verifyComplete();
    }
    @Test
    void suggestBuildsWorkingCategoryFromSeedText() {
        when(repository.findAllOrdered(true)).thenReturn(Flux.empty());

        StepVerifier.create(service.suggest(new SuggestKnowledgeDecompositionCategoryRequest(
                        null,
                        null,
                        "Kafka topic payment.created содержит paymentId, status и retry policy.",
                        "Создать категорию для событий интеграции")))
                .assertNext(result -> {
                    assertThat(result.suggestion().key()).isNotBlank();
                    assertThat(result.suggestion().defaultFragmentType()).isEqualTo("INTEGRATION_EVENT");
                    assertThat(result.suggestion().outputTemplate()).containsKeys("topic", "eventName", "payload");
                    assertThat(result.rationale()).isNotEmpty();
                })
                .verifyComplete();
    }

    @Test
    void versionHistoryListsRunSnapshotsWithDiffs() {
        KnowledgeDecompositionCategory current = category(
                "API_CONTRACT",
                "API РєРѕРЅС‚СЂР°РєС‚",
                "API_CONTRACT",
                """
                        {"method":"","path":"","response":""}
                        """,
                """
                        {"requiredAny":["method","path"]}
                        """,
                """
                        {"keywords":["api"]}
                        """);
        UUID runId = UUID.randomUUID();
        KnowledgeDecompositionRun run = KnowledgeDecompositionRun.builder()
                .id(runId)
                .runMode(KnowledgeDecompositionRun.RUN_MODE_PREVIEW)
                .createdAt(OffsetDateTime.now())
                .configJson(Json.of("""
                        {"decompositionCategories":[{"key":"API_CONTRACT","name":"Old API","description":"old","formationRules":"old rules","outputTemplate":{"method":""},"validationRules":{"requiredAny":["method"]},"matchingHints":{"keywords":["endpoint"]},"defaultFragmentType":"API_CONTRACT","defaultRequirementType":"FUNCTIONAL","defaultPriority":"HIGH","specHash":"snapshot-1"}]}
                        """))
                .build();

        when(repository.findById(current.getId())).thenReturn(Mono.just(current));
        when(runRepository.findRecent(80)).thenReturn(Flux.just(run));

        StepVerifier.create(service.versionHistory(current.getId(), 80))
                .assertNext(history -> {
                    assertThat(history.categoryKey()).isEqualTo("API_CONTRACT");
                    assertThat(history.versions()).hasSize(2);
                    assertThat(history.versions().get(1).specHash()).isEqualTo("snapshot-1");
                    assertThat(history.versions().get(1).diffFromCurrent()).extracting("field")
                            .contains("name", "outputTemplate", "matchingHints");
                })
                .verifyComplete();
    }

    @Test
    void rollbackRestoresSnapshotSpecFromRunConfig() {
        KnowledgeDecompositionCategory current = category(
                "API_CONTRACT",
                "API РєРѕРЅС‚СЂР°РєС‚",
                "API_CONTRACT",
                """
                        {"method":"","path":""}
                        """,
                """
                        {"requiredAny":["method","path"]}
                        """,
                """
                        {"keywords":["api"]}
                        """);
        UUID runId = UUID.randomUUID();
        KnowledgeDecompositionRun run = KnowledgeDecompositionRun.builder()
                .id(runId)
                .configJson(Json.of("""
                        {"decompositionCategories":[{"key":"API_CONTRACT","name":"Snapshot API","description":"Snapshot description","formationRules":"Snapshot rules","outputTemplate":{"method":""},"validationRules":{"requiredAny":["method"]},"matchingHints":{"keywords":["snapshot"]},"examples":["GET /api/snapshot"],"defaultFragmentType":"API_CONTRACT","defaultRequirementType":"FUNCTIONAL","defaultPriority":"HIGH","specHash":"snapshot-rollback"}]}
                        """))
                .build();

        when(repository.findById(current.getId())).thenReturn(Mono.just(current));
        when(runRepository.findById(runId)).thenReturn(Mono.just(run));
        when(repository.findByScopeAndKey("GLOBAL", null, null, "API_CONTRACT")).thenReturn(Mono.empty());
        when(repository.save(any(KnowledgeDecompositionCategory.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.rollback(
                        current.getId(),
                        new RollbackKnowledgeDecompositionCategoryRequest(runId, "snapshot-rollback")))
                .assertNext(result -> {
                    assertThat(result.name()).isEqualTo("Snapshot API");
                    assertThat(result.description()).isEqualTo("Snapshot description");
                    assertThat(result.matchingHints()).containsEntry("keywords", List.of("snapshot"));
                })
                .verifyComplete();
    }

    @Test
    void simulateSelectsBestCategoryAndExtractsTemplatePayload() {
        UUID spaceId = UUID.randomUUID();
        KnowledgeDecompositionCategory apiCategory = category(
                "API_CONTRACT",
                "API контракт",
                "API_CONTRACT",
                """
                        {"method":"","path":"","response":""}
                        """,
                """
                        {"requiredAny":["method","path","response"]}
                        """,
                """
                        {"keywords":["api","endpoint"],"patterns":["/api/[a-z-]+"]}
                        """);
        KnowledgeDecompositionCategory workflowCategory = category(
                "WORKFLOW",
                "Workflow",
                "WORKFLOW",
                """
                        {"actor":"","steps":[]}
                        """,
                "{}",
                """
                        {"keywords":["step","process"]}
                        """);
        when(repository.findAvailable(spaceId, null, false)).thenReturn(Flux.just(workflowCategory, apiCategory));

        StepVerifier.create(service.simulate(new KnowledgeDecompositionCategorySimulationRequest(
                        "POST /api/payments возвращает 201 и paymentId.",
                        spaceId,
                        null,
                        Map.of())))
                .assertNext(result -> {
                    assertThat(result.categoryKey()).isEqualTo("API_CONTRACT");
                    assertThat(result.score()).isGreaterThan(0.0);
                    assertThat(result.matchedKeywords()).contains("api");
                    assertThat(result.matchedPatterns()).contains("/api/[a-z-]+");
                    assertThat(result.extractedPayload()).containsEntry("method", "POST");
                    assertThat(result.extractedPayload()).containsEntry("path", "/api/payments");
                    assertThat(result.requiredFields()).containsExactly("method", "path", "response");
                    assertThat(result.missingRequiredFields()).containsExactly("response");
                })
                .verifyComplete();
    }

    private KnowledgeDecompositionCategory category(
            String key,
            String name,
            String defaultFragmentType,
            String outputTemplateJson,
            String validationRulesJson,
            String matchingHintsJson) {
        return KnowledgeDecompositionCategory.builder()
                .id(UUID.randomUUID())
                .key(key)
                .name(name)
                .description("Категория " + name)
                .formationRules("Выделять атомарный фрагмент по правилам категории.")
                .outputTemplateJson(Json.of(outputTemplateJson))
                .validationRulesJson(Json.of(validationRulesJson))
                .matchingHintsJson(Json.of(matchingHintsJson))
                .examplesJson(Json.of("[]"))
                .defaultFragmentType(defaultFragmentType)
                .defaultRequirementType("FUNCTIONAL")
                .defaultPriority("HIGH")
                .enabled(true)
                .sortOrder(10)
                .scopeType(KnowledgeDecompositionCategory.SCOPE_GLOBAL)
                .build();
    }
}
