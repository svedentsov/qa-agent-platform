package com.svedentsov.qa.knowledge.decomposition.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionCategory;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.dto.CreateKnowledgeDecompositionCategoryRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategoryDiffDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategoryConflictDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategoryDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategoryMetadataDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategorySimulationRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategorySimulationResponse;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategorySuggestionResponse;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategoryValidationResult;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategoryVersionDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionCategoryVersionHistoryDto;
import com.svedentsov.qa.knowledge.decomposition.dto.ReorderKnowledgeDecompositionCategoriesRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.RollbackKnowledgeDecompositionCategoryRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.SuggestKnowledgeDecompositionCategoryRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.UpdateKnowledgeDecompositionCategoryRequest;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionCategoryRepository;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

@Service
@RequiredArgsConstructor
public class KnowledgeDecompositionCategoryService {

    private static final List<String> ALLOWED_FRAGMENT_TYPES = List.of(
            "OVERVIEW",
            "FEATURE_GOAL",
            "BUSINESS_RULE",
            "WORKFLOW",
            "INTEGRATION_FLOW",
            "INTEGRATION_EVENT",
            "API_CONTRACT",
            "CONFIGURATION",
            "DATA_CONTRACT",
            "TEST_DATA",
            "DEPENDENCY",
            "NON_FUNCTIONAL_REQUIREMENT",
            "OPEN_QUESTION",
            "REFERENCE",
            "REQUIREMENT"
    );

    private static final List<String> ALLOWED_REQUIREMENT_TYPES = List.of(
            "FUNCTIONAL",
            "NON_FUNCTIONAL",
            "BUSINESS_RULE",
            "CONSTRAINT",
            "SECURITY",
            "PERFORMANCE",
            "USABILITY",
            "AVAILABILITY"
    );

    private static final List<String> ALLOWED_PRIORITIES = List.of(
            "CRITICAL",
            "HIGH",
            "MEDIUM",
            "LOW",
            "OPTIONAL"
    );

    private static final List<String> ALLOWED_SCOPES = List.of(
            KnowledgeDecompositionCategory.SCOPE_GLOBAL,
            KnowledgeDecompositionCategory.SCOPE_SPACE,
            KnowledgeDecompositionCategory.SCOPE_PROJECT
    );

    private final KnowledgeDecompositionCategoryRepository repository;
    private final KnowledgeDecompositionRunRepository runRepository;
    private final ObjectMapper objectMapper;

    public KnowledgeDecompositionCategoryMetadataDto metadata() {
        return new KnowledgeDecompositionCategoryMetadataDto(
                ALLOWED_FRAGMENT_TYPES,
                ALLOWED_REQUIREMENT_TYPES,
                ALLOWED_PRIORITIES,
                ALLOWED_SCOPES
        );
    }

    public Flux<KnowledgeDecompositionCategoryDto> listCategories(
            UUID spaceId,
            UUID projectId,
            boolean includeDisabled) {

        Flux<KnowledgeDecompositionCategory> categories = spaceId == null && projectId == null
                ? repository.findAllOrdered(includeDisabled)
                : repository.findAvailable(spaceId, projectId, includeDisabled);

        return categories.map(this::toDto);
    }

    public Mono<List<KnowledgeDecompositionCategory>> effectiveCategories(UUID spaceId, UUID projectId) {
        return repository.findAvailable(spaceId, projectId, false)
                .collectList()
                .map(this::deduplicateByKey);
    }

    public Mono<KnowledgeDecompositionCategoryDto> getCategory(UUID id) {
        return repository.findById(id)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Категория декомпозиции знаний не найдена: " + id)))
                .map(this::toDto);
    }

    @Transactional
    public Mono<KnowledgeDecompositionCategoryDto> createCategory(CreateKnowledgeDecompositionCategoryRequest request) {
        CategoryInput input = normalize(request);
        KnowledgeDecompositionCategoryValidationResult validation = validateInput(input);
        if (!validation.valid()) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, String.join("; ", validation.errors())));
        }

        return ensureUnique(input, null)
                .then(resolveSortOrder(input))
                .flatMap(sortOrder -> repository.save(toNewEntity(input, sortOrder)))
                .map(this::toDto);
    }

    @Transactional
    public Mono<KnowledgeDecompositionCategoryDto> updateCategory(
            UUID id,
            UpdateKnowledgeDecompositionCategoryRequest request) {

        CategoryInput input = normalize(request);
        KnowledgeDecompositionCategoryValidationResult validation = validateInput(input);
        if (!validation.valid()) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, String.join("; ", validation.errors())));
        }

        return repository.findById(id)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Категория декомпозиции знаний не найдена: " + id)))
                .flatMap(existing -> ensureUnique(input, id).thenReturn(existing))
                .flatMap(existing -> repository.save(apply(existing, input)))
                .map(this::toDto);
    }

    public Mono<KnowledgeDecompositionCategoryDto> updateEnabled(UUID id, boolean enabled) {
        return repository.updateEnabled(id, enabled)
                .then(repository.findById(id))
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Категория декомпозиции знаний не найдена: " + id)))
                .map(this::toDto);
    }

    @Transactional
    public Mono<Void> deleteCategory(UUID id) {
        return repository.findById(id)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Категория декомпозиции знаний не найдена: " + id)))
                .flatMap(repository::delete);
    }

    @Transactional
    public Flux<KnowledgeDecompositionCategoryDto> reorder(ReorderKnowledgeDecompositionCategoriesRequest request) {
        List<UUID> ids = request == null || request.categoryIds() == null
                ? List.of()
                : request.categoryIds().stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Flux.empty();
        }

        return Flux.range(0, ids.size())
                .concatMap(index -> repository.updateSortOrder(ids.get(index), (index + 1) * 10))
                .thenMany(repository.findAllById(ids))
                .map(this::toDto);
    }

    public KnowledgeDecompositionCategoryValidationResult validate(CreateKnowledgeDecompositionCategoryRequest request) {
        return validateInput(normalize(request));
    }

    public Mono<KnowledgeDecompositionCategoryValidationResult> validateWithCatalog(CreateKnowledgeDecompositionCategoryRequest request) {
        CategoryInput input = normalize(request);
        KnowledgeDecompositionCategoryValidationResult base = validateInput(input);
        return repository.findAllOrdered(true)
                .collectList()
                .map(categories -> {
                    List<KnowledgeDecompositionCategoryConflictDto> conflicts = analyzeConflicts(input, categories, null);
                    List<String> warnings = new ArrayList<>(base.warnings());
                    if (!conflicts.isEmpty()) {
                        warnings.add("Найдены потенциальные пересечения с существующими категориями: " + conflicts.size() + ".");
                    }
                    return new KnowledgeDecompositionCategoryValidationResult(
                            base.valid(),
                            base.errors(),
                            warnings.stream().distinct().toList(),
                            base.fieldErrors(),
                            conflicts);
                });
    }

    public Mono<KnowledgeDecompositionCategorySimulationResponse> simulate(KnowledgeDecompositionCategorySimulationRequest request) {
        String text = request == null || request.text() == null ? "" : request.text();
        UUID spaceId = request == null ? null : request.spaceId();
        UUID projectId = request == null ? null : request.projectId();
        Map<String, Object> providedPayload = request == null || request.payload() == null ? Map.of() : request.payload();

        return effectiveCategories(spaceId, projectId)
                .map(categories -> simulate(text, providedPayload, categories));
    }

    public Mono<KnowledgeDecompositionCategorySuggestionResponse> suggest(
            SuggestKnowledgeDecompositionCategoryRequest request) {

        UUID categoryId = request == null ? null : request.categoryId();
        Mono<KnowledgeDecompositionCategory> categoryMono = categoryId == null
                ? Mono.empty()
                : repository.findById(categoryId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Категория декомпозиции знаний не найдена: " + categoryId)));

        return repository.findAllOrdered(true)
                .collectList()
                .flatMap(categories -> categoryMono
                        .map(category -> buildSuggestion(request, category, categories))
                        .switchIfEmpty(Mono.fromSupplier(() -> buildSuggestion(request, null, categories))));
    }

    public Mono<KnowledgeDecompositionCategoryVersionHistoryDto> versionHistory(UUID id, int limit) {
        int safeLimit = Math.max(10, Math.min(200, limit <= 0 ? 80 : limit));
        return repository.findById(id)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Категория декомпозиции знаний не найдена: " + id)))
                .flatMap(category -> runRepository.findRecent(safeLimit)
                        .collectList()
                        .map(runs -> buildVersionHistory(category, runs)));
    }

    @Transactional
    public Mono<KnowledgeDecompositionCategoryDto> rollback(
            UUID id,
            RollbackKnowledgeDecompositionCategoryRequest request) {

        if (request == null || request.runId() == null || !hasText(request.specHash())) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Для rollback нужны runId и specHash."));
        }

        return repository.findById(id)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Категория декомпозиции знаний не найдена: " + id)))
                .flatMap(category -> runRepository.findById(request.runId())
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Run декомпозиции не найден: " + request.runId())))
                        .map(run -> findSnapshotSpec(run, category.getKey(), request.specHash())
                                .orElseThrow(() -> new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Snapshot категории не найден в run: " + request.runId())))
                        .flatMap(snapshot -> {
                            CategoryInput input = inputFromSpec(snapshot, category);
                            KnowledgeDecompositionCategoryValidationResult validation = validateInput(input);
                            if (!validation.valid()) {
                                return Mono.error(new ResponseStatusException(
                                        HttpStatus.BAD_REQUEST,
                                        String.join("; ", validation.errors())));
                            }
                            return ensureUnique(input, id)
                                    .then(repository.save(apply(category, input)))
                                    .map(this::toDto);
                        }));
    }

    private List<KnowledgeDecompositionCategory> deduplicateByKey(List<KnowledgeDecompositionCategory> categories) {
        Map<String, KnowledgeDecompositionCategory> byKey = new LinkedHashMap<>();
        for (KnowledgeDecompositionCategory category : categories) {
            if (category.getKey() == null || category.getKey().isBlank()) {
                continue;
            }
            byKey.putIfAbsent(category.getKey(), category);
        }
        return new ArrayList<>(byKey.values());
    }

    private Mono<Void> ensureUnique(CategoryInput input, UUID currentId) {
        return repository.findByScopeAndKey(input.scopeType(), input.spaceId(), input.projectId(), input.key())
                .flatMap(existing -> {
                    if (currentId != null && currentId.equals(existing.getId())) {
                        return Mono.<Void>empty();
                    }
                    return Mono.error(new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Ключ категории уже существует в этой области: " + input.key()));
                })
                .then();
    }

    private Mono<Integer> resolveSortOrder(CategoryInput input) {
        if (input.sortOrder() != null) {
            return Mono.just(Math.max(0, input.sortOrder()));
        }
        return repository.findMaxSortOrder(input.scopeType(), input.spaceId(), input.projectId())
                .defaultIfEmpty(0)
                .map(value -> value + 10);
    }

    private KnowledgeDecompositionCategory toNewEntity(CategoryInput input, int sortOrder) {
        OffsetDateTime now = OffsetDateTime.now();
        return KnowledgeDecompositionCategory.builder()
                .key(input.key())
                .name(input.name())
                .description(input.description())
                .formationRules(input.formationRules())
                .outputTemplateJson(json(input.outputTemplate(), "{}"))
                .validationRulesJson(json(input.validationRules(), "{}"))
                .matchingHintsJson(json(input.matchingHints(), "{}"))
                .examplesJson(json(input.examples(), "[]"))
                .defaultFragmentType(input.defaultFragmentType())
                .defaultRequirementType(input.defaultRequirementType())
                .defaultPriority(input.defaultPriority())
                .enabled(input.enabled())
                .sortOrder(sortOrder)
                .scopeType(input.scopeType())
                .spaceId(input.spaceId())
                .projectId(input.projectId())
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private KnowledgeDecompositionCategory apply(KnowledgeDecompositionCategory category, CategoryInput input) {
        category.setKey(input.key());
        category.setName(input.name());
        category.setDescription(input.description());
        category.setFormationRules(input.formationRules());
        category.setOutputTemplateJson(json(input.outputTemplate(), "{}"));
        category.setValidationRulesJson(json(input.validationRules(), "{}"));
        category.setMatchingHintsJson(json(input.matchingHints(), "{}"));
        category.setExamplesJson(json(input.examples(), "[]"));
        category.setDefaultFragmentType(input.defaultFragmentType());
        category.setDefaultRequirementType(input.defaultRequirementType());
        category.setDefaultPriority(input.defaultPriority());
        category.setEnabled(input.enabled());
        category.setSortOrder(input.sortOrder() == null ? category.getSortOrder() : Math.max(0, input.sortOrder()));
        category.setScopeType(input.scopeType());
        category.setSpaceId(input.spaceId());
        category.setProjectId(input.projectId());
        category.setUpdatedAt(OffsetDateTime.now());
        return category;
    }

    private KnowledgeDecompositionCategoryDto toDto(KnowledgeDecompositionCategory category) {
        return KnowledgeDecompositionCategoryDto.from(
                category,
                mapFromJson(category.getOutputTemplateJson()),
                mapFromJson(category.getValidationRulesJson()),
                mapFromJson(category.getMatchingHintsJson()),
                objectFromJson(category.getExamplesJson(), List.of())
        );
    }

    private KnowledgeDecompositionCategorySuggestionResponse buildSuggestion(
            SuggestKnowledgeDecompositionCategoryRequest request,
            KnowledgeDecompositionCategory category,
            List<KnowledgeDecompositionCategory> categories) {

        String source = seedMaterial(request, category);
        List<String> keywords = inferKeywords(source);
        String fragmentType = category == null
                ? inferFragmentType(source)
                : nullToBlank(category.getDefaultFragmentType());
        Map<String, Object> outputTemplate = category == null || mapFromJson(category.getOutputTemplateJson()).isEmpty()
                ? suggestedTemplate(fragmentType, source)
                : mergeTemplate(mapFromJson(category.getOutputTemplateJson()), suggestedTemplate(fragmentType, source));
        List<String> requiredAny = suggestedRequiredFields(outputTemplate, fragmentType);
        Map<String, Object> validationRules = new LinkedHashMap<>(category == null
                ? Map.of()
                : mapFromJson(category.getValidationRulesJson()));
        validationRules.put("requiredAny", requiredAny);
        Map<String, Object> matchingHints = new LinkedHashMap<>(category == null
                ? Map.of()
                : mapFromJson(category.getMatchingHintsJson()));
        matchingHints.put("keywords", keywords);
        List<String> examples = source.isBlank()
                ? List.of()
                : List.of(source.length() > 240 ? source.substring(0, 240) : source);
        String key = category == null ? suggestedKey(source, fragmentType) : category.getKey();
        CreateKnowledgeDecompositionCategoryRequest suggestion = new CreateKnowledgeDecompositionCategoryRequest(
                key,
                category == null ? suggestedName(key, fragmentType) : category.getName(),
                category == null ? suggestedDescription(fragmentType, source) : category.getDescription(),
                category == null || !hasText(category.getFormationRules())
                        ? suggestedFormationRules(fragmentType)
                        : category.getFormationRules(),
                outputTemplate,
                validationRules,
                matchingHints,
                examples,
                fragmentType,
                inferRequirementType(source),
                inferPriority(source),
                category == null ? true : category.getEnabled(),
                category == null ? 0 : category.getSortOrder(),
                category == null ? (request != null && request.spaceId() != null ? KnowledgeDecompositionCategory.SCOPE_SPACE : KnowledgeDecompositionCategory.SCOPE_GLOBAL) : category.getScopeType(),
                category == null ? (request == null ? null : request.spaceId()) : category.getSpaceId(),
                category == null ? null : category.getProjectId());
        CategoryInput input = normalize(suggestion);
        List<KnowledgeDecompositionCategoryConflictDto> conflicts = analyzeConflicts(
                input,
                categories,
                category == null ? null : category.getId());
        List<String> rationale = new ArrayList<>();
        rationale.add("Предложение построено из текста, цели и текущего каталога категорий.");
        rationale.add("Выбраны keywords: " + String.join(", ", keywords) + ".");
        rationale.add("Шаблон результата содержит поля: " + String.join(", ", outputTemplate.keySet()) + ".");
        List<String> warnings = new ArrayList<>();
        if (source.isBlank()) {
            warnings.add("Недостаточно входного текста; предложение основано на цели и текущей категории.");
        }
        if (!conflicts.isEmpty()) {
            warnings.add("Есть пересечения с текущим каталогом: " + conflicts.size() + ".");
        }
        return new KnowledgeDecompositionCategorySuggestionResponse(suggestion, rationale, warnings, conflicts);
    }

    private KnowledgeDecompositionCategoryVersionHistoryDto buildVersionHistory(
            KnowledgeDecompositionCategory category,
            List<KnowledgeDecompositionRun> runs) {

        Map<String, Object> currentSpec = categorySpec(category);
        String currentSpecHash = specHash(currentSpec);
        List<KnowledgeDecompositionCategoryVersionDto> versions = new ArrayList<>();
        versions.add(new KnowledgeDecompositionCategoryVersionDto(
                "current",
                null,
                "CURRENT",
                "Текущая версия",
                category.getUpdatedAt() == null ? null : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(category.getUpdatedAt()),
                currentSpecHash,
                category.getUpdatedAt(),
                currentSpec,
                List.of()));
        for (KnowledgeDecompositionRun run : runs) {
            List<Map<String, Object>> snapshots = categorySnapshotSpecs(run);
            snapshots.stream()
                    .filter(spec -> category.getKey().equalsIgnoreCase(String.valueOf(spec.getOrDefault("key", ""))))
                    .forEach(spec -> {
                        String hash = String.valueOf(spec.getOrDefault("specHash", specHash(spec)));
                        versions.add(new KnowledgeDecompositionCategoryVersionDto(
                                run.getId() + ":" + hash,
                                run.getId(),
                                "RUN_SNAPSHOT",
                                "Run " + shortId(run.getId()) + " · " + nullToBlank(run.getRunMode()),
                                stringValue(spec.get("specVersion")),
                                hash,
                                run.getCreatedAt(),
                                spec,
                                diff(currentSpec, spec)));
                    });
        }
        List<KnowledgeDecompositionCategoryVersionDto> uniqueVersions = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (KnowledgeDecompositionCategoryVersionDto version : versions) {
            String key = version.versionId();
            if (seen.add(key)) {
                uniqueVersions.add(version);
            }
        }
        return new KnowledgeDecompositionCategoryVersionHistoryDto(
                category.getId(),
                category.getKey(),
                currentSpecHash,
                uniqueVersions);
    }

    private java.util.Optional<Map<String, Object>> findSnapshotSpec(
            KnowledgeDecompositionRun run,
            String categoryKey,
            String specHash) {

        return categorySnapshotSpecs(run).stream()
                .filter(spec -> categoryKey.equalsIgnoreCase(String.valueOf(spec.getOrDefault("key", ""))))
                .filter(spec -> specHash.equals(String.valueOf(spec.getOrDefault("specHash", specHash(spec)))))
                .findFirst();
    }

    private List<Map<String, Object>> categorySnapshotSpecs(KnowledgeDecompositionRun run) {
        Map<String, Object> config = mapFromJson(run.getConfigJson());
        Object raw = config.get("decompositionCategories");
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> specs = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> spec = new LinkedHashMap<>();
                map.forEach((key, value) -> spec.put(String.valueOf(key), value));
                specs.add(spec);
            }
        }
        return specs;
    }

    private CategoryInput inputFromSpec(Map<String, Object> spec, KnowledgeDecompositionCategory fallback) {
        return normalize(
                String.valueOf(spec.getOrDefault("key", fallback.getKey())),
                String.valueOf(spec.getOrDefault("name", fallback.getName())),
                String.valueOf(spec.getOrDefault("description", fallback.getDescription())),
                String.valueOf(spec.getOrDefault("formationRules", fallback.getFormationRules())),
                mapValue(spec.get("outputTemplate")),
                mapValue(spec.get("validationRules")),
                mapValue(spec.get("matchingHints")),
                spec.getOrDefault("examples", objectFromJson(fallback.getExamplesJson(), List.of())),
                String.valueOf(spec.getOrDefault("defaultFragmentType", fallback.getDefaultFragmentType())),
                stringValue(spec.getOrDefault("defaultRequirementType", fallback.getDefaultRequirementType())),
                stringValue(spec.getOrDefault("defaultPriority", fallback.getDefaultPriority())),
                fallback.getEnabled(),
                fallback.getSortOrder(),
                fallback.getScopeType(),
                fallback.getSpaceId(),
                fallback.getProjectId());
    }

    private Map<String, Object> categorySpec(KnowledgeDecompositionCategory category) {
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("id", category.getId() == null ? null : category.getId().toString());
        spec.put("key", category.getKey());
        spec.put("name", category.getName());
        spec.put("description", category.getDescription());
        spec.put("formationRules", category.getFormationRules());
        spec.put("outputTemplate", mapFromJson(category.getOutputTemplateJson()));
        spec.put("validationRules", mapFromJson(category.getValidationRulesJson()));
        spec.put("matchingHints", mapFromJson(category.getMatchingHintsJson()));
        spec.put("examples", objectFromJson(category.getExamplesJson(), List.of()));
        spec.put("defaultFragmentType", category.getDefaultFragmentType());
        spec.put("defaultRequirementType", category.getDefaultRequirementType());
        spec.put("defaultPriority", category.getDefaultPriority());
        spec.put("sortOrder", category.getSortOrder());
        spec.put("scopeType", category.getScopeType());
        spec.put("specVersion", category.getUpdatedAt() == null
                ? null
                : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(category.getUpdatedAt()));
        spec.put("specHash", specHash(spec));
        return spec;
    }

    private List<KnowledgeDecompositionCategoryDiffDto> diff(Map<String, Object> current, Map<String, Object> snapshot) {
        List<String> fields = List.of(
                "name",
                "description",
                "formationRules",
                "outputTemplate",
                "validationRules",
                "matchingHints",
                "examples",
                "defaultFragmentType",
                "defaultRequirementType",
                "defaultPriority");
        List<KnowledgeDecompositionCategoryDiffDto> result = new ArrayList<>();
        for (String field : fields) {
            Object currentValue = current.get(field);
            Object snapshotValue = snapshot.get(field);
            if (!Objects.equals(currentValue, snapshotValue)) {
                String changeType = currentValue == null ? "ADDED"
                        : snapshotValue == null ? "REMOVED"
                        : "CHANGED";
                result.add(new KnowledgeDecompositionCategoryDiffDto(field, currentValue, snapshotValue, changeType));
            }
        }
        return result;
    }

    private String seedMaterial(SuggestKnowledgeDecompositionCategoryRequest request, KnowledgeDecompositionCategory category) {
        List<String> parts = new ArrayList<>();
        if (request != null && hasText(request.goal())) {
            parts.add(request.goal());
        }
        if (request != null && hasText(request.seedText())) {
            parts.add(request.seedText());
        }
        if (category != null) {
            parts.add(nullToBlank(category.getName()));
            parts.add(nullToBlank(category.getDescription()));
            parts.add(nullToBlank(category.getFormationRules()));
            Object examples = objectFromJson(category.getExamplesJson(), List.of());
            if (examples instanceof List<?> list) {
                list.stream().limit(3).map(String::valueOf).forEach(parts::add);
            }
        }
        return String.join("\n", parts).trim();
    }

    private List<String> inferKeywords(String source) {
        String text = source == null ? "" : source.toLowerCase(Locale.ROOT);
        LinkedHashSet<String> keywords = new LinkedHashSet<>();
        Matcher endpoint = Pattern.compile("/[a-z0-9_./{}:-]+", Pattern.CASE_INSENSITIVE).matcher(source == null ? "" : source);
        while (endpoint.find() && keywords.size() < 8) {
            keywords.add(endpoint.group());
        }
        Matcher words = Pattern.compile("[a-zA-Zа-яА-Я0-9][a-zA-Zа-яА-Я0-9_-]{3,}").matcher(text);
        Set<String> stopWords = Set.of(
                "this", "that", "with", "from", "должен", "должна", "если", "когда", "данные",
                "пользователь", "система", "категория", "фрагмент", "правило", "требование");
        while (words.find() && keywords.size() < 10) {
            String value = words.group().trim();
            if (!stopWords.contains(value)) {
                keywords.add(value);
            }
        }
        if (keywords.isEmpty()) {
            keywords.add("requirement");
        }
        return new ArrayList<>(keywords);
    }

    private String inferFragmentType(String source) {
        String lower = source == null ? "" : source.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "api", "endpoint", "http", "rest", "graphql", "post ", "get ", "put ", "delete ")) {
            return "API_CONTRACT";
        }
        if (containsAny(lower, "kafka", "topic", "event", "событ", "очеред")) {
            return "INTEGRATION_EVENT";
        }
        if (containsAny(lower, "workflow", "шаг", "процесс", "сценарий", "поток")) {
            return "WORKFLOW";
        }
        if (containsAny(lower, "role", "permission", "security", "auth", "доступ", "роль", "безопас")) {
            return "BUSINESS_RULE";
        }
        if (containsAny(lower, "schema", "payload", "dto", "contract", "таблица")) {
            return "DATA_CONTRACT";
        }
        return "REQUIREMENT";
    }

    private Map<String, Object> suggestedTemplate(String fragmentType, String source) {
        Map<String, Object> template = new LinkedHashMap<>();
        switch (fragmentType == null ? "" : fragmentType) {
            case "API_CONTRACT" -> {
                template.put("method", "HTTP-метод");
                template.put("path", "endpoint path");
                template.put("request", "контракт запроса");
                template.put("response", "контракт ответа");
                template.put("errors", List.of());
            }
            case "INTEGRATION_EVENT" -> {
                template.put("topic", "topic/channel");
                template.put("eventName", "название события");
                template.put("producer", "источник события");
                template.put("consumer", "получатель события");
                template.put("payload", Map.of());
            }
            case "WORKFLOW" -> {
                template.put("actor", "роль или система");
                template.put("precondition", "предусловие");
                template.put("steps", List.of());
                template.put("result", "ожидаемый результат");
            }
            case "BUSINESS_RULE" -> {
                template.put("actor", "роль или субъект");
                template.put("condition", "условие применения");
                template.put("decision", "правило/решение");
                template.put("exception", "исключения");
            }
            case "DATA_CONTRACT" -> {
                template.put("entity", "сущность");
                template.put("fields", List.of());
                template.put("constraints", List.of());
                template.put("source", "источник данных");
            }
            default -> {
                template.put("subject", "объект требования");
                template.put("rule", "проверяемое правило");
                template.put("acceptanceCriteria", List.of());
            }
        }
        return template;
    }

    private Map<String, Object> mergeTemplate(Map<String, Object> current, Map<String, Object> suggested) {
        Map<String, Object> merged = new LinkedHashMap<>(current == null ? Map.of() : current);
        suggested.forEach(merged::putIfAbsent);
        return merged;
    }

    private List<String> suggestedRequiredFields(Map<String, Object> outputTemplate, String fragmentType) {
        List<String> keys = new ArrayList<>(outputTemplate.keySet());
        if ("API_CONTRACT".equals(fragmentType)) {
            return keys.stream().filter(key -> Set.of("method", "path", "response").contains(key)).toList();
        }
        if ("INTEGRATION_EVENT".equals(fragmentType)) {
            return keys.stream().filter(key -> Set.of("topic", "eventName", "payload").contains(key)).toList();
        }
        if ("WORKFLOW".equals(fragmentType)) {
            return keys.stream().filter(key -> Set.of("actor", "steps", "result").contains(key)).toList();
        }
        return keys.stream().limit(Math.min(3, keys.size())).toList();
    }

    private String suggestedKey(String source, String fragmentType) {
        List<String> keywords = inferKeywords(source).stream()
                .filter(keyword -> !keyword.startsWith("/"))
                .limit(3)
                .toList();
        String base = keywords.isEmpty() ? fragmentType : String.join("_", keywords);
        String normalized = normalizeEnum(base, fragmentType == null ? "CUSTOM_CATEGORY" : fragmentType);
        if (normalized.length() > 48) {
            normalized = normalized.substring(0, 48).replaceAll("_+$", "");
        }
        return normalized.isBlank() ? "CUSTOM_CATEGORY" : normalized;
    }

    private String suggestedName(String key, String fragmentType) {
        String source = key == null || key.isBlank() ? fragmentType : key;
        String normalized = source.toLowerCase(Locale.ROOT).replace('_', ' ');
        return normalized.substring(0, 1).toUpperCase(Locale.ROOT) + normalized.substring(1);
    }

    private String suggestedDescription(String fragmentType, String source) {
        return "Категория для фрагментов типа " + fragmentType
                + ", выделенная по реальным примерам требований и подсказкам сопоставления.";
    }

    private String suggestedFormationRules(String fragmentType) {
        return switch (fragmentType == null ? "" : fragmentType) {
            case "API_CONTRACT" -> "Один фрагмент описывает один endpoint или тесно связанную группу endpoints. Сохранять method/path/request/response, если они есть в источнике.";
            case "INTEGRATION_EVENT" -> "Один фрагмент описывает одно событие или topic. Сохранять producer, consumer и payload contract.";
            case "WORKFLOW" -> "Один фрагмент описывает один пользовательский или системный сценарий с понятными шагами и результатом.";
            case "BUSINESS_RULE" -> "Один фрагмент описывает одно проверяемое бизнес-правило, условие применения и ожидаемое решение.";
            case "DATA_CONTRACT" -> "Один фрагмент описывает одну сущность данных, поля и ограничения.";
            default -> "Один фрагмент должен быть атомарным, проверяемым и не смешивать независимые требования.";
        };
    }

    private String inferRequirementType(String source) {
        String lower = source == null ? "" : source.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "security", "auth", "role", "permission", "доступ", "безопас")) {
            return "SECURITY";
        }
        if (containsAny(lower, "latency", "performance", "throughput", "производ", "задерж")) {
            return "PERFORMANCE";
        }
        return "FUNCTIONAL";
    }

    private String inferPriority(String source) {
        String lower = source == null ? "" : source.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "critical", "blocker", "security", "payment", "деньги", "критич")) {
            return "CRITICAL";
        }
        if (containsAny(lower, "api", "integration", "auth", "интеграц")) {
            return "HIGH";
        }
        return "MEDIUM";
    }

    private boolean containsAny(String value, String... tokens) {
        for (String token : tokens) {
            if (value.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private Map<String, Object> mapValue(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, item) -> result.put(String.valueOf(key), item));
        return result;
    }

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value);
        return text.isBlank() ? null : text;
    }

    private String shortId(UUID id) {
        if (id == null) {
            return "";
        }
        String value = id.toString();
        return value.substring(0, Math.min(8, value.length()));
    }

    private String specHash(Map<String, Object> spec) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            Map<String, Object> hashableSpec = new LinkedHashMap<>(spec == null ? Map.of() : spec);
            hashableSpec.remove("specHash");
            String material = objectMapper.writeValueAsString(hashableSpec);
            byte[] hash = digest.digest(material.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < Math.min(hash.length, 8); i += 1) {
                result.append(String.format("%02x", hash[i]));
            }
            return result.toString();
        } catch (Exception ignored) {
            return Integer.toHexString(spec.hashCode());
        }
    }

    private KnowledgeDecompositionCategoryValidationResult validateInput(CategoryInput input) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Map<String, List<String>> fieldErrors = new LinkedHashMap<>();

        if (!hasText(input.key())) {
            addFieldError(fieldErrors, "key", "Ключ категории обязателен.");
        } else if (!input.key().matches("^[A-Z][A-Z0-9_]*$")) {
            addFieldError(fieldErrors, "key", "Ключ категории должен быть в формате UPPER_SNAKE_CASE.");
        }
        if (!hasText(input.name())) {
            addFieldError(fieldErrors, "name", "Название категории обязательно.");
        }
        if (!hasText(input.description())) {
            addFieldError(fieldErrors, "description", "Описание категории обязательно.");
        }
        if (!ALLOWED_FRAGMENT_TYPES.contains(nullToBlank(input.defaultFragmentType()))) {
            addFieldError(fieldErrors, "defaultFragmentType", "Неподдерживаемый fragment type по умолчанию: " + input.defaultFragmentType());
        }
        if (hasText(input.defaultRequirementType()) && !ALLOWED_REQUIREMENT_TYPES.contains(input.defaultRequirementType())) {
            addFieldError(fieldErrors, "defaultRequirementType", "Неподдерживаемый requirement type по умолчанию: " + input.defaultRequirementType());
        }
        if (hasText(input.defaultPriority()) && !ALLOWED_PRIORITIES.contains(input.defaultPriority())) {
            addFieldError(fieldErrors, "defaultPriority", "Неподдерживаемый приоритет по умолчанию: " + input.defaultPriority());
        }
        if (!ALLOWED_SCOPES.contains(input.scopeType())) {
            addFieldError(fieldErrors, "scopeType", "Неподдерживаемая область категории: " + input.scopeType());
        }
        if (KnowledgeDecompositionCategory.SCOPE_GLOBAL.equals(input.scopeType())
                && (input.spaceId() != null || input.projectId() != null)) {
            addFieldError(fieldErrors, "scopeType", "Категория GLOBAL не может иметь spaceId или projectId.");
        }
        if (KnowledgeDecompositionCategory.SCOPE_SPACE.equals(input.scopeType()) && input.spaceId() == null) {
            addFieldError(fieldErrors, "spaceId", "Категория SPACE требует spaceId.");
        }
        if (KnowledgeDecompositionCategory.SCOPE_PROJECT.equals(input.scopeType()) && input.projectId() == null) {
            addFieldError(fieldErrors, "projectId", "Категория PROJECT требует projectId.");
        }
        if (!hasText(input.formationRules())) {
            warnings.add("Правила формирования пустые; качество извлечения может быть ниже.");
        }
        if (input.outputTemplate() == null || input.outputTemplate().isEmpty()) {
            warnings.add("Шаблон результата пустой; агенты вернут только общие поля фрагмента.");
        }
        if (input.matchingHints() == null || input.matchingHints().isEmpty()) {
            warnings.add("Подсказки сопоставления пустые; структурный fallback не сможет уверенно выбрать эту категорию.");
        }
        List<String> keywords = stringList(input.matchingHints() == null ? null : input.matchingHints().get("keywords"));
        List<String> broadKeywords = keywords.stream()
                .filter(keyword -> keyword.length() < 3 || Set.of("api", "rule", "data", "test", "user").contains(keyword.toLowerCase(Locale.ROOT)))
                .toList();
        if (!broadKeywords.isEmpty()) {
            warnings.add("Слишком общие keywords могут давать ложные совпадения: " + String.join(", ", broadKeywords) + ".");
        }
        for (String pattern : stringList(input.matchingHints() == null ? null : input.matchingHints().get("patterns"))) {
            try {
                Pattern.compile(pattern);
            } catch (PatternSyntaxException error) {
                addFieldError(fieldErrors, "matchingHints", "Некорректный regex pattern `" + pattern + "`: " + error.getDescription());
            }
        }

        errors.addAll(fieldErrors.values().stream().flatMap(List::stream).toList());

        return new KnowledgeDecompositionCategoryValidationResult(
                errors.isEmpty(),
                errors,
                warnings,
                fieldErrors,
                List.of());
    }

    private CategoryInput normalize(CreateKnowledgeDecompositionCategoryRequest request) {
        return normalize(
                request == null ? null : request.key(),
                request == null ? null : request.name(),
                request == null ? null : request.description(),
                request == null ? null : request.formationRules(),
                request == null ? null : request.outputTemplate(),
                request == null ? null : request.validationRules(),
                request == null ? null : request.matchingHints(),
                request == null ? null : request.examples(),
                request == null ? null : request.defaultFragmentType(),
                request == null ? null : request.defaultRequirementType(),
                request == null ? null : request.defaultPriority(),
                request == null ? null : request.enabled(),
                request == null ? null : request.sortOrder(),
                request == null ? null : request.scopeType(),
                request == null ? null : request.spaceId(),
                request == null ? null : request.projectId()
        );
    }

    private CategoryInput normalize(UpdateKnowledgeDecompositionCategoryRequest request) {
        return normalize(
                request == null ? null : request.key(),
                request == null ? null : request.name(),
                request == null ? null : request.description(),
                request == null ? null : request.formationRules(),
                request == null ? null : request.outputTemplate(),
                request == null ? null : request.validationRules(),
                request == null ? null : request.matchingHints(),
                request == null ? null : request.examples(),
                request == null ? null : request.defaultFragmentType(),
                request == null ? null : request.defaultRequirementType(),
                request == null ? null : request.defaultPriority(),
                request == null ? null : request.enabled(),
                request == null ? null : request.sortOrder(),
                request == null ? null : request.scopeType(),
                request == null ? null : request.spaceId(),
                request == null ? null : request.projectId()
        );
    }

    private CategoryInput normalize(
            String key,
            String name,
            String description,
            String formationRules,
            Map<String, Object> outputTemplate,
            Map<String, Object> validationRules,
            Map<String, Object> matchingHints,
            Object examples,
            String defaultFragmentType,
            String defaultRequirementType,
            String defaultPriority,
            Boolean enabled,
            Integer sortOrder,
            String scopeType,
            UUID spaceId,
            UUID projectId) {

        String normalizedScope = normalizeEnum(scopeType, spaceId != null
                ? KnowledgeDecompositionCategory.SCOPE_SPACE
                : KnowledgeDecompositionCategory.SCOPE_GLOBAL);
        if (KnowledgeDecompositionCategory.SCOPE_GLOBAL.equals(normalizedScope)) {
            spaceId = null;
            projectId = null;
        } else if (KnowledgeDecompositionCategory.SCOPE_SPACE.equals(normalizedScope)) {
            projectId = null;
        }

        return new CategoryInput(
                normalizeEnum(key, ""),
                trim(name),
                trim(description),
                trim(formationRules),
                outputTemplate == null ? Map.of() : outputTemplate,
                validationRules == null ? Map.of() : validationRules,
                matchingHints == null ? Map.of() : matchingHints,
                examples == null ? List.of() : examples,
                normalizeEnum(defaultFragmentType, "REQUIREMENT"),
                normalizeNullableEnum(defaultRequirementType),
                normalizeNullableEnum(defaultPriority),
                enabled == null || enabled,
                sortOrder,
                normalizedScope,
                spaceId,
                projectId
        );
    }

    private String normalizeEnum(String value, String fallback) {
        if (!hasText(value)) {
            return fallback;
        }
        return value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }

    private String normalizeNullableEnum(String value) {
        return hasText(value) ? normalizeEnum(value, "") : null;
    }

    private KnowledgeDecompositionCategorySimulationResponse simulate(
            String text,
            Map<String, Object> providedPayload,
            List<KnowledgeDecompositionCategory> categories) {

        if (categories == null || categories.isEmpty()) {
            return new KnowledgeDecompositionCategorySimulationResponse(
                    null,
                    null,
                    0.0,
                    "Активные категории не найдены.",
                    List.of(),
                    List.of(),
                    Map.of(),
                    List.of(),
                    List.of(),
                    List.of("Создайте или включите хотя бы одну категорию перед симуляцией."),
                    List.of());
        }

        CategoryMatch best = categories.stream()
                .map(category -> scoreCategory(category, text))
                .max(java.util.Comparator.comparingDouble(CategoryMatch::score))
                .orElse(new CategoryMatch(null, 0.0, List.of(), List.of(), "Совпадения не найдены."));

        KnowledgeDecompositionCategory category = best.category();
        Map<String, Object> outputTemplate = mapFromJson(category.getOutputTemplateJson());
        Map<String, Object> validationRules = mapFromJson(category.getValidationRulesJson());
        Map<String, Object> extractedPayload = new LinkedHashMap<>(extractPayload(text, outputTemplate));
        providedPayload.forEach((key, value) -> {
            if (value != null && hasText(String.valueOf(value))) {
                extractedPayload.put(key, value);
            }
        });
        List<String> requiredFields = requiredFields(validationRules);
        List<String> missingRequiredFields = requiredFields.stream()
                .filter(field -> !payloadHasValue(extractedPayload, field))
                .toList();
        List<String> warnings = new ArrayList<>();
        if (best.score() <= 0.0) {
            warnings.add("Ни одна категория не совпала явно; выбран первый доступный вариант по порядку.");
        }
        if (!missingRequiredFields.isEmpty()) {
            warnings.add("Не заполнены обязательные поля payload: " + String.join(", ", missingRequiredFields) + ".");
        }
        return new KnowledgeDecompositionCategorySimulationResponse(
                category.getKey(),
                category.getName(),
                roundedScore(best.score()),
                best.reason(),
                best.matchedKeywords(),
                best.matchedPatterns(),
                extractedPayload,
                requiredFields,
                missingRequiredFields,
                warnings,
                analyzeConflicts(toInput(category), categories, category.getId()));
    }

    private CategoryMatch scoreCategory(KnowledgeDecompositionCategory category, String text) {
        String source = text == null ? "" : text;
        String lower = source.toLowerCase(Locale.ROOT);
        Map<String, Object> hints = mapFromJson(category.getMatchingHintsJson());
        List<String> matchedKeywords = new ArrayList<>();
        List<String> matchedPatterns = new ArrayList<>();
        double score = 0.0;

        for (String keyword : stringList(hints.get("keywords"))) {
            if (lower.contains(keyword.toLowerCase(Locale.ROOT))) {
                matchedKeywords.add(keyword);
                score += keyword.length() <= 3 ? 0.4 : 1.0;
            }
        }
        for (String pattern : stringList(hints.get("patterns"))) {
            try {
                if (Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(source).find()) {
                    matchedPatterns.add(pattern);
                    score += 2.5;
                }
            } catch (PatternSyntaxException ignored) {
                // Invalid patterns are reported by validation; simulation simply ignores them.
            }
        }
        if (hasText(category.getKey()) && lower.contains(category.getKey().toLowerCase(Locale.ROOT).replace('_', ' '))) {
            score += 2.0;
        }
        if (hasText(category.getName()) && lower.contains(category.getName().toLowerCase(Locale.ROOT))) {
            score += 1.5;
        }
        String reason = matchedKeywords.isEmpty() && matchedPatterns.isEmpty()
                ? "Выбрана ближайшая категория без явных keyword/pattern совпадений."
                : "Совпали keywords: " + String.join(", ", matchedKeywords)
                + (matchedPatterns.isEmpty() ? "" : "; patterns: " + String.join(", ", matchedPatterns));
        return new CategoryMatch(category, score, matchedKeywords, matchedPatterns, reason);
    }

    private Map<String, Object> extractPayload(String text, Map<String, Object> outputTemplate) {
        if (outputTemplate == null || outputTemplate.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        outputTemplate.keySet().forEach(field -> payload.put(field, inferPayloadValue(text, field)));
        return payload;
    }

    private Object inferPayloadValue(String text, String field) {
        String source = text == null ? "" : text;
        if (!hasText(field) || source.isBlank()) {
            return "";
        }
        Pattern explicit = Pattern.compile("(?im)^\\s*" + Pattern.quote(field) + "\\s*[:=]\\s*(.+)$");
        Matcher matcher = explicit.matcher(source);
        if (matcher.find()) {
            return matcher.group(1).trim();
        }
        String normalized = field.toLowerCase(Locale.ROOT);
        if (normalized.contains("method")) {
            Matcher method = Pattern.compile("\\b(GET|POST|PUT|PATCH|DELETE|OPTIONS|HEAD)\\b", Pattern.CASE_INSENSITIVE).matcher(source);
            return method.find() ? method.group(1).toUpperCase(Locale.ROOT) : "";
        }
        if (normalized.contains("path") || normalized.contains("endpoint") || normalized.contains("url")) {
            Matcher path = Pattern.compile("(?i)\\b(?:GET|POST|PUT|PATCH|DELETE)?\\s*(/[A-Za-z0-9_./{}:-]+)").matcher(source);
            return path.find() ? path.group(1).trim() : "";
        }
        if (normalized.contains("topic")) {
            Matcher topic = Pattern.compile("(?i)\\btopic\\s*[:=]\\s*([-\\w.]+)").matcher(source);
            return topic.find() ? topic.group(1).trim() : "";
        }
        if (normalized.contains("role")) {
            Matcher role = Pattern.compile("(?i)\\brole\\s*[:=]\\s*([-\\w. а-яА-Я]+)").matcher(source);
            return role.find() ? role.group(1).trim() : "";
        }
        return "";
    }

    private List<String> requiredFields(Map<String, Object> validationRules) {
        LinkedHashSet<String> fields = new LinkedHashSet<>();
        fields.addAll(stringList(validationRules == null ? null : validationRules.get("required")));
        fields.addAll(stringList(validationRules == null ? null : validationRules.get("requiredAll")));
        fields.addAll(stringList(validationRules == null ? null : validationRules.get("requiredAny")));
        return new ArrayList<>(fields);
    }

    private boolean payloadHasValue(Map<String, Object> payload, String field) {
        if (payload == null || !hasText(field)) {
            return false;
        }
        Object value = payload.get(field);
        if (value == null) {
            return false;
        }
        if (value instanceof String text) {
            return hasText(text);
        }
        if (value instanceof Iterable<?> iterable) {
            return iterable.iterator().hasNext();
        }
        if (value instanceof Map<?, ?> map) {
            return !map.isEmpty();
        }
        return true;
    }

    private List<KnowledgeDecompositionCategoryConflictDto> analyzeConflicts(
            CategoryInput input,
            List<KnowledgeDecompositionCategory> categories,
            UUID currentId) {

        if (input == null || categories == null || categories.isEmpty()) {
            return List.of();
        }
        List<KnowledgeDecompositionCategoryConflictDto> conflicts = new ArrayList<>();
        Set<String> inputKeywords = new LinkedHashSet<>(stringList(input.matchingHints().get("keywords")).stream()
                .map(item -> item.toLowerCase(Locale.ROOT))
                .toList());
        Set<String> inputPatterns = new LinkedHashSet<>(stringList(input.matchingHints().get("patterns")).stream()
                .map(item -> item.toLowerCase(Locale.ROOT))
                .toList());

        for (KnowledgeDecompositionCategory category : categories) {
            if (currentId != null && currentId.equals(category.getId())) {
                continue;
            }
            Map<String, Object> hints = mapFromJson(category.getMatchingHintsJson());
            Set<String> keywords = new LinkedHashSet<>(stringList(hints.get("keywords")).stream()
                    .map(item -> item.toLowerCase(Locale.ROOT))
                    .toList());
            Set<String> patterns = new LinkedHashSet<>(stringList(hints.get("patterns")).stream()
                    .map(item -> item.toLowerCase(Locale.ROOT))
                    .toList());
            inputKeywords.stream()
                    .filter(keywords::contains)
                    .forEach(keyword -> conflicts.add(new KnowledgeDecompositionCategoryConflictDto(
                            category.getKey(),
                            category.getName(),
                            "SHARED_KEYWORD",
                            "matchingKeywords",
                            keyword,
                            "Keyword уже используется категорией " + category.getKey()
                    )));
            inputPatterns.stream()
                    .filter(patterns::contains)
                    .forEach(pattern -> conflicts.add(new KnowledgeDecompositionCategoryConflictDto(
                            category.getKey(),
                            category.getName(),
                            "SHARED_PATTERN",
                            "matchingPatterns",
                            pattern,
                            "Pattern уже используется категорией " + category.getKey()
                    )));
            if (hasText(input.defaultFragmentType())
                    && input.defaultFragmentType().equals(category.getDefaultFragmentType())
                    && !inputKeywords.isEmpty()
                    && inputKeywords.stream().anyMatch(keywords::contains)) {
                conflicts.add(new KnowledgeDecompositionCategoryConflictDto(
                        category.getKey(),
                        category.getName(),
                        "SAME_FRAGMENT_TYPE_OVERLAP",
                        "defaultFragmentType",
                        input.defaultFragmentType(),
                        "Категория с тем же fragment type имеет пересекающиеся keywords."
                ));
            }
        }
        return conflicts.stream().limit(30).toList();
    }

    private CategoryInput toInput(KnowledgeDecompositionCategory category) {
        return new CategoryInput(
                category.getKey(),
                category.getName(),
                category.getDescription(),
                category.getFormationRules(),
                mapFromJson(category.getOutputTemplateJson()),
                mapFromJson(category.getValidationRulesJson()),
                mapFromJson(category.getMatchingHintsJson()),
                objectFromJson(category.getExamplesJson(), List.of()),
                category.getDefaultFragmentType(),
                category.getDefaultRequirementType(),
                category.getDefaultPriority(),
                category.getEnabled(),
                category.getSortOrder(),
                category.getScopeType(),
                category.getSpaceId(),
                category.getProjectId()
        );
    }

    private void addFieldError(Map<String, List<String>> fieldErrors, String field, String message) {
        fieldErrors.computeIfAbsent(field, key -> new ArrayList<>()).add(message);
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .map(String::valueOf)
                .map(String::trim)
                .filter(item -> !item.isBlank())
                .toList();
    }

    private double roundedScore(double score) {
        return Math.round(Math.max(0.0, Math.min(1.0, score / 6.0)) * 100.0) / 100.0;
    }

    private Json json(Object value, String fallback) {
        if (value == null) {
            return Json.of(fallback);
        }
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (JsonProcessingException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Поле категории не является JSON-совместимым.", e);
        }
    }

    private Map<String, Object> mapFromJson(Json json) {
        Object value = objectFromJson(json, Map.of());
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, item) -> result.put(String.valueOf(key), item));
            return result;
        }
        return Map.of();
    }

    private Object objectFromJson(Json json, Object fallback) {
        if (json == null || json.asString() == null || json.asString().isBlank()) {
            return fallback;
        }
        try {
            return objectMapper.readValue(json.asString(), new TypeReference<>() {
            });
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }

    private String nullToBlank(String value) {
        return value == null ? "" : value;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record CategoryInput(
            String key,
            String name,
            String description,
            String formationRules,
            Map<String, Object> outputTemplate,
            Map<String, Object> validationRules,
            Map<String, Object> matchingHints,
            Object examples,
            String defaultFragmentType,
            String defaultRequirementType,
            String defaultPriority,
            Boolean enabled,
            Integer sortOrder,
            String scopeType,
            UUID spaceId,
            UUID projectId
    ) {
    }

    private record CategoryMatch(
            KnowledgeDecompositionCategory category,
            double score,
            List<String> matchedKeywords,
            List<String> matchedPatterns,
            String reason
    ) {
    }
}
