package com.example.ragollama.agent.datageneration.api;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.datageneration.api.dto.RagTestDataRequest;
import com.example.ragollama.agent.datageneration.api.dto.RagTestDataResponse;
import com.example.ragollama.agent.datageneration.domain.RagTestDataGeneratorAgent;
import com.example.ragollama.agent.datageneration.domain.RagTestDataGeneratorAgent.RagTestScenario;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST API контроллер для генерации тестовых данных RAG-систем.
 * <p>
 * Предоставляет endpoints для:
 * - Генерации запросов с неоднозначным интентом
 * - Генерации multi-turn диалогов
 * - Генерации зашумлённых запросов
 * - Генерации запросов вне knowledge base
 * - Генерации противоречивых запросов
 */
@Slf4j
@RestController
@RequestMapping("/api/rag-test-data")
@RequiredArgsConstructor
@Tag(name = "RAG Test Data Generator", description = "Генерация тестовых данных для RAG-систем")
public class RagTestDataController {

    private final RagTestDataGeneratorAgent ragTestDataGenerator;

    @PostMapping(value = "/generate", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Генерация тестовых данных", 
               description = "Генерирует тестовые сценарии для RAG-систем по указанным параметрам")
    public Mono<ResponseEntity<RagTestDataResponse>> generateTestData(
            @RequestBody RagTestDataRequest request) {
        
        log.info("Запрос на генерацию RAG тестовых данных: type={}, domain={}, count={}", 
                request.getGenerationType(), request.getDomain(), request.getCount());

        AgentContext context = AgentContext.builder()
                .payload(Map.of(
                        "generationType", request.getGenerationType(),
                        "domain", request.getDomain() != null ? request.getDomain() : "general",
                        "count", request.getCount() != null ? request.getCount() : 10,
                        "language", request.getLanguage() != null ? request.getLanguage() : "ru",
                        "knowledgeBaseTopics", request.getKnowledgeBaseTopics() != null 
                                ? request.getKnowledgeBaseTopics() : List.of(),
                        "conversationContext", request.getConversationContext() != null 
                                ? request.getConversationContext() : Map.of()
                ))
                .build();

        return ragTestDataGenerator.execute(context)
                .map(result -> {
                    if (result.status() == AgentResult.Status.SUCCESS) {
                        @SuppressWarnings("unchecked")
                        List<RagTestScenario> scenarios = (List<RagTestScenario>) result.data().get("testData");
                        
                        RagTestDataResponse response = RagTestDataResponse.builder()
                                .success(true)
                                .scenarios(scenarios)
                                .generationType(request.getGenerationType())
                                .domain(request.getDomain())
                                .totalCount(scenarios != null ? scenarios.size() : 0)
                                .message(result.summary())
                                .build();
                        
                        return ResponseEntity.ok(response);
                    } else {
                        RagTestDataResponse response = RagTestDataResponse.builder()
                                .success(false)
                                .error(result.summary())
                                .build();
                        
                        return ResponseEntity.badRequest().body(response);
                    }
                });
    }

    @PostMapping(value = "/ambiguous-intent", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Генерация неоднозначных запросов", 
               description = "Генерирует запросы, которые можно интерпретировать несколькими способами")
    public Mono<ResponseEntity<RagTestDataResponse>> generateAmbiguousIntent(
            @Parameter(description = "Домен") @RequestParam(required = false, defaultValue = "general") String domain,
            @Parameter(description = "Количество") @RequestParam(required = false, defaultValue = "10") int count,
            @Parameter(description = "Язык") @RequestParam(required = false, defaultValue = "ru") String language) {
        
        return ragTestDataGenerator.generateAmbiguousIntentQueries(domain, count, language)
                .map(scenarios -> {
                    RagTestDataResponse response = RagTestDataResponse.builder()
                            .success(true)
                            .scenarios(scenarios)
                            .generationType("ambiguous_intent")
                            .domain(domain)
                            .totalCount(scenarios.size())
                            .message("Сгенерировано " + scenarios.size() + " неоднозначных запросов")
                            .build();
                    return ResponseEntity.ok(response);
                });
    }

    @PostMapping(value = "/multi-turn", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Генерация multi-turn диалогов", 
               description = "Генерирует последовательности сообщений для тестирования контекстного понимания")
    public Mono<ResponseEntity<RagTestDataResponse>> generateMultiTurn(
            @Parameter(description = "Домен") @RequestParam(required = false, defaultValue = "general") String domain,
            @Parameter(description = "Количество диалогов") @RequestParam(required = false, defaultValue = "5") int count,
            @Parameter(description = "Количество шагов в диалоге") @RequestParam(required = false, defaultValue = "3") int turnsCount,
            @Parameter(description = "Язык") @RequestParam(required = false, defaultValue = "ru") String language) {
        
        return ragTestDataGenerator.generateMultiTurnDialogs(domain, count, language, turnsCount)
                .map(scenarios -> {
                    RagTestDataResponse response = RagTestDataResponse.builder()
                            .success(true)
                            .scenarios(scenarios)
                            .generationType("multi_turn")
                            .domain(domain)
                            .totalCount(scenarios.size())
                            .message("Сгенерировано " + scenarios.size() + " multi-turn диалогов")
                            .build();
                    return ResponseEntity.ok(response);
                });
    }

    @PostMapping(value = "/noisy", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Генерация зашумлённых запросов", 
               description = "Генерирует запросы с опечатками, сленгом и грамматическими ошибками")
    public Mono<ResponseEntity<RagTestDataResponse>> generateNoisy(
            @Parameter(description = "Домен") @RequestParam(required = false, defaultValue = "general") String domain,
            @Parameter(description = "Количество") @RequestParam(required = false, defaultValue = "10") int count,
            @Parameter(description = "Уровень шума: LOW, MEDIUM, HIGH") 
            @RequestParam(required = false, defaultValue = "MEDIUM") String noiseLevel,
            @Parameter(description = "Язык") @RequestParam(required = false, defaultValue = "ru") String language) {
        
        RagTestDataGeneratorAgent.NoiseLevel level;
        try {
            level = RagTestDataGeneratorAgent.NoiseLevel.valueOf(noiseLevel.toUpperCase());
        } catch (IllegalArgumentException e) {
            level = RagTestDataGeneratorAgent.NoiseLevel.MEDIUM;
        }
        
        return ragTestDataGenerator.generateNoisyQueries(domain, count, language, level)
                .map(scenarios -> {
                    RagTestDataResponse response = RagTestDataResponse.builder()
                            .success(true)
                            .scenarios(scenarios)
                            .generationType("noisy")
                            .domain(domain)
                            .totalCount(scenarios.size())
                            .message("Сгенерировано " + scenarios.size() + " зашумлённых запросов")
                            .build();
                    return ResponseEntity.ok(response);
                });
    }

    @PostMapping(value = "/out-of-domain", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Генерация запросов вне knowledge base", 
               description = "Генерирует запросы, на которые в базе знаний нет релевантной информации")
    public Mono<ResponseEntity<RagTestDataResponse>> generateOutOfDomain(
            @Parameter(description = "Домен") @RequestParam(required = false, defaultValue = "general") String domain,
            @Parameter(description = "Количество") @RequestParam(required = false, defaultValue = "10") int count,
            @Parameter(description = "Язык") @RequestParam(required = false, defaultValue = "ru") String language,
            @RequestBody(required = false) List<String> knowledgeBaseTopics) {
        
        return ragTestDataGenerator.generateOutOfDomainQueries(
                        domain, count, language, 
                        knowledgeBaseTopics != null ? knowledgeBaseTopics : List.of())
                .map(scenarios -> {
                    RagTestDataResponse response = RagTestDataResponse.builder()
                            .success(true)
                            .scenarios(scenarios)
                            .generationType("out_of_domain")
                            .domain(domain)
                            .totalCount(scenarios.size())
                            .message("Сгенерировано " + scenarios.size() + " запросов вне knowledge base")
                            .build();
                    return ResponseEntity.ok(response);
                });
    }

    @PostMapping(value = "/contradictory", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Генерация противоречивых запросов", 
               description = "Генерирует запросы, содержащие внутренние противоречия")
    public Mono<ResponseEntity<RagTestDataResponse>> generateContradictory(
            @Parameter(description = "Домен") @RequestParam(required = false, defaultValue = "general") String domain,
            @Parameter(description = "Количество") @RequestParam(required = false, defaultValue = "10") int count,
            @Parameter(description = "Язык") @RequestParam(required = false, defaultValue = "ru") String language) {
        
        return ragTestDataGenerator.generateContradictoryQueries(domain, count, language)
                .map(scenarios -> {
                    RagTestDataResponse response = RagTestDataResponse.builder()
                            .success(true)
                            .scenarios(scenarios)
                            .generationType("contradictory")
                            .domain(domain)
                            .totalCount(scenarios.size())
                            .message("Сгенерировано " + scenarios.size() + " противоречивых запросов")
                            .build();
                    return ResponseEntity.ok(response);
                });
    }

    @GetMapping(value = "/types", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Получить список типов генерации", 
               description = "Возвращает доступные типы тестовых данных")
    public ResponseEntity<List<Map<String, String>>> getGenerationTypes() {
        List<Map<String, String>> types = List.of(
                Map.of("type", "ambiguous_intent", 
                       "name", "Неоднозначный интент",
                       "description", "Запросы, которые можно интерпретировать несколькими способами"),
                Map.of("type", "multi_turn", 
                       "name", "Multi-turn диалоги",
                       "description", "Последовательности сообщений для тестирования контекста"),
                Map.of("type", "noisy", 
                       "name", "Зашумлённые запросы",
                       "description", "Запросы с опечатками, сленгом, грамматическими ошибками"),
                Map.of("type", "out_of_domain", 
                       "name", "Вне knowledge base",
                       "description", "Запросы, на которые нет информации в базе знаний"),
                Map.of("type", "contradictory", 
                       "name", "Противоречивые запросы",
                       "description", "Запросы с внутренними противоречиями")
        );
        return ResponseEntity.ok(types);
    }

    @GetMapping(value = "/noise-levels", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Получить уровни шума", 
               description = "Возвращает доступные уровни шума для зашумлённых запросов")
    public ResponseEntity<List<Map<String, String>>> getNoiseLevels() {
        List<Map<String, String>> levels = List.of(
                Map.of("level", "LOW", 
                       "name", "Низкий",
                       "description", "Минимальные опечатки"),
                Map.of("level", "MEDIUM", 
                       "name", "Средний",
                       "description", "Опечатки + сленг"),
                Map.of("level", "HIGH", 
                       "name", "Высокий",
                       "description", "Опечатки + сленг + code-switching + грамматические ошибки")
        );
        return ResponseEntity.ok(levels);
    }
}