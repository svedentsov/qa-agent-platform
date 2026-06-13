package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.domain.AgentTemplate;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactContract;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactSkill;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidator;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewRequest;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewResponse;
import com.svedentsov.qa.knowledge.artifact.repository.AgentTemplateRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactContractRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunEventRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactSkillRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidatorRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ArtifactRunOrchestratorService {

    private static final Set<String> CANCELLABLE_RUN_STATUSES = Set.of(
            ArtifactRun.STATUS_QUEUED,
            ArtifactRun.STATUS_RUNNING
    );

    private final AgentTemplateRepository templateRepository;
    private final ArtifactContractRepository contractRepository;
    private final ArtifactSkillRepository skillRepository;
    private final ArtifactValidatorRepository validatorRepository;
    private final ArtifactRunRepository runRepository;
    private final ArtifactRunEventRepository eventRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final SecurityContextAccessor securityContextAccessor;
    private final ArtifactJsonMapper jsonMapper;
    private final ArtifactDtoMapper dtoMapper;
    private final ArtifactRunPreviewService previewService;

    public Mono<ArtifactRunPreviewResponse> preview(UUID templateId, ArtifactRunPreviewRequest request) {
        return enqueuePreview(templateId, request)
                .flatMap(run -> previewService.executeQueuedRun(run.id()));
    }

    private Map<String, Object> skillSnapshot(ArtifactSkill skill) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("key", skill == null ? "" : skill.getKey());
        snapshot.put("name", skill == null ? "" : skill.getName());
        snapshot.put("type", skill == null ? "" : skill.getSkillType());
        snapshot.put("status", skill == null ? "" : skill.getStatus());
        snapshot.put("inputContract", skill == null || skill.getInputContractJson() == null
                ? "{}"
                : skill.getInputContractJson().asString());
        snapshot.put("outputContract", skill == null || skill.getOutputContractJson() == null
                ? "{}"
                : skill.getOutputContractJson().asString());
        return snapshot;
    }

    private Map<String, Object> contractSnapshot(ArtifactContract contract) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("artifactType", contract == null ? "" : contract.getArtifactType());
        snapshot.put("schemaVersion", contract == null ? "" : contract.getSchemaVersion());
        snapshot.put("status", contract == null ? "" : contract.getStatus());
        Map<String, Object> jsonSchema = contract == null ? Map.of() : jsonMapper.toMap(contract.getJsonSchemaJson());
        if (!jsonSchema.isEmpty()) {
            snapshot.put("jsonSchema", jsonSchema);
        }
        return snapshot;
    }

    @Transactional
    public Mono<ArtifactRunDto> enqueuePreview(UUID templateId, ArtifactRunPreviewRequest request) {
        String idempotencyKey = idempotencyKey(request);
        if (hasText(idempotencyKey)) {
            return runRepository.findFirstByTemplateIdAndIdempotencyKey(templateId, idempotencyKey)
                    .map(dtoMapper::toDto)
                    .switchIfEmpty(createQueuedRun(templateId, request, idempotencyKey));
        }
        return createQueuedRun(templateId, request, null);
    }

    public Mono<ArtifactRunPreviewResponse> retry(UUID runId) {
        return runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Запуск артефактного агента не найден: " + runId)))
                .flatMap(run -> {
                    UUID sourcePageId = firstSourcePageId(run);
                    ArtifactRunPreviewRequest request = new ArtifactRunPreviewRequest(
                            List.of(sourcePageId),
                            List.of(),
                            "PAGE",
                            Map.of(
                                    "skillKeys", keysFromSnapshot(run.getSkillSnapshotJson()),
                                    "validatorKeys", keysFromSnapshot(run.getValidatorSnapshotJson()),
                                    "retryOfRunId", run.getId().toString(),
                                    "idempotencyKey", "retry:" + run.getId()
                            )
                    );
                    return saveEvent(run.getId(), "RETRY_REQUESTED", ArtifactRunEvent.STATUS_COMPLETED,
                            "Запрошен повторный запуск артефактного агента.", Map.of())
                            .then(preview(run.getTemplateId(), request));
                });
    }

    @Transactional
    public Mono<ArtifactRunDto> resume(UUID runId) {
        return runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Запуск артефактного агента не найден: " + runId)))
                .flatMap(run -> {
                    String previousStatus = defaultString(run.getStatus());
                    if (ArtifactRun.STATUS_QUEUED.equals(previousStatus)
                            || ArtifactRun.STATUS_RUNNING.equals(previousStatus)) {
                        return saveEvent(run.getId(), "RESUME_OBSERVED", ArtifactRunEvent.STATUS_COMPLETED,
                                "Запуск уже находится в очереди или выполняется.",
                                Map.of("status", previousStatus))
                                .thenReturn(dtoMapper.toDto(run));
                    }
                    if (!ArtifactRun.STATUS_FAILED.equals(previousStatus)
                            && !ArtifactRun.STATUS_CANCELLED.equals(previousStatus)) {
                        return Mono.error(new IllegalStateException(
                                "Продолжить можно только упавший или отмененный запуск: " + run.getId()));
                    }
                    run.setStatus(ArtifactRun.STATUS_QUEUED);
                    run.setErrorMessage(null);
                    run.setQualityStatus(null);
                    run.setQualityScore(null);
                    run.setStartedAt(null);
                    run.setCompletedAt(null);
                    return runRepository.save(run)
                            .flatMap(savedRun -> saveEvent(savedRun.getId(), "RESUME_REQUESTED",
                                    ArtifactRunEvent.STATUS_COMPLETED,
                                    "Запуск возвращен в очередь для продолжения с сохраненными snapshot и options.",
                                    Map.of("previousStatus", previousStatus))
                                    .thenReturn(dtoMapper.toDto(savedRun)));
                });
    }

    @Transactional
    public Mono<ArtifactRunDto> cancelRun(UUID runId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(actor -> runRepository.findById(runId)
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Р—Р°РїСѓСЃРє Р°СЂС‚РµС„Р°РєС‚РЅРѕРіРѕ Р°РіРµРЅС‚Р° РЅРµ РЅР°Р№РґРµРЅ: " + runId)))
                        .flatMap(run -> {
                            String previousStatus = defaultString(run.getStatus());
                            if (ArtifactRun.STATUS_PUBLISHED.equals(previousStatus)) {
                                return Mono.error(new IllegalStateException("Published artifact runs cannot be cancelled."));
                            }
                            if (!CANCELLABLE_RUN_STATUSES.contains(previousStatus)) {
                                return saveEvent(run.getId(), "CANCEL_OBSERVED", ArtifactRunEvent.STATUS_COMPLETED,
                                        "Cancel request observed an already inactive artifact run.",
                                        Map.of("status", previousStatus, "actor", actor))
                                        .thenReturn(dtoMapper.toDto(run));
                            }
                            run.setStatus(ArtifactRun.STATUS_CANCELLED);
                            run.setCompletedAt(OffsetDateTime.now());
                            run.setErrorMessage("Cancelled by user.");
                            return runRepository.save(run)
                                    .flatMap(savedRun -> saveEvent(savedRun.getId(), "CANCEL_REQUESTED",
                                            ArtifactRunEvent.STATUS_COMPLETED,
                                            "Artifact run cancellation was requested.",
                                            Map.of("previousStatus", previousStatus, "actor", actor))
                                            .thenReturn(dtoMapper.toDto(savedRun)));
                        }));
    }

    private Mono<ArtifactRunDto> createQueuedRun(
            UUID templateId,
            ArtifactRunPreviewRequest request,
            String idempotencyKey) {

        UUID sourcePageId = firstSourcePageId(request);
        return securityContextAccessor.getCurrentUsername()
                .flatMap(actor -> Mono.zip(
                                loadTemplate(templateId),
                                knowledgePageRepository.findById(sourcePageId)
                                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Страница базы знаний не найдена: " + sourcePageId))),
                                loadContract(templateId),
                                loadSkills(templateId, request),
                                loadValidators(templateId, request)
                        )
                        .flatMap(tuple -> {
                            AgentTemplate template = tuple.getT1();
                            KnowledgePage page = tuple.getT2();
                            ArtifactContract contract = tuple.getT3();
                            List<ArtifactSkill> skills = tuple.getT4();
                            List<ArtifactValidator> validators = tuple.getT5();
                            requireContractJsonSchema(template, contract);
                            Map<String, Object> effectiveRequestOptions = requestOptions(template, request);
                            ArtifactRun run = ArtifactRun.builder()
                                    .templateId(template.getId())
                                    .artifactType(template.getArtifactType())
                                    .idempotencyKey(idempotencyKey)
                                    .sourceRefsJson(jsonMapper.toJson(List.of(Map.of(
                                            "type", "PAGE",
                                            "id", page.getId().toString(),
                                            "title", defaultString(page.getTitle())
                                    ))))
                                    .decompositionRunIdsJson(jsonMapper.toJson(decompositionRunIdStrings(effectiveRequestOptions)))
                                    .selectedFragmentIdsJson(jsonMapper.toJson(List.of()))
                                    .skillSnapshotJson(jsonMapper.toJson(skills.stream()
                                            .map(this::skillSnapshot)
                                            .toList()))
                                    .validatorSnapshotJson(jsonMapper.toJson(validators.stream()
                                            .map(validator -> Map.of(
                                                    "key", validator.getKey(),
                                                    "name", validator.getName(),
                                                    "severity", validator.getSeverity(),
                                                    "blocking", Boolean.TRUE.equals(validator.getBlocking())))
                                            .toList()))
                                    .contractSnapshotJson(jsonMapper.toJson(contractSnapshot(contract)))
                                    .requestOptionsJson(jsonMapper.toJson(effectiveRequestOptions))
                                    .status(ArtifactRun.STATUS_QUEUED)
                                    .requestedBy(actor)
                                    .build();
                            return runRepository.save(run)
                                    .flatMap(savedRun -> saveEvent(savedRun.getId(), "RUN_CREATED", ArtifactRunEvent.STATUS_COMPLETED,
                                            "Запуск предпросмотра артефакта поставлен в очередь.", Map.of(
                                                    "templateKey", template.getKey(),
                                                    "idempotencyKey", defaultString(idempotencyKey)
                                            ))
                                            .then(saveEvent(savedRun.getId(), "SOURCE_REQUESTED", ArtifactRunEvent.STATUS_COMPLETED,
                                                    "Источник запуска зафиксирован для worker-обработки.",
                                                    Map.of("sourcePageId", page.getId().toString())))
                                            .then(saveEvent(savedRun.getId(), "SKILL_SELECTION", ArtifactRunEvent.STATUS_COMPLETED,
                                                    "Выбраны навыки артефактного агента.",
                                                    Map.of("skillKeys", skills.stream().map(ArtifactSkill::getKey).toList())))
                                            .then(saveEvent(savedRun.getId(), "CONTRACT_BINDING", ArtifactRunEvent.STATUS_COMPLETED,
                                                    "Контракт артефакта привязан к запуску.",
                                                    Map.of("artifactType", contract.getArtifactType(),
                                                            "schemaVersion", contract.getSchemaVersion(),
                                                            "validatorKeys", validators.stream().map(ArtifactValidator::getKey).toList())))
                                            .thenReturn(dtoMapper.toDto(savedRun)));
                        }));
    }

    private void requireContractJsonSchema(AgentTemplate template, ArtifactContract contract) {
        Map<String, Object> jsonSchema = contract == null ? Map.of() : jsonMapper.toMap(contract.getJsonSchemaJson());
        if (ArtifactSchemaCoverage.hasUsablePayloadSchema(jsonSchema)) {
            return;
        }
        String templateKey = template == null ? "" : defaultString(template.getKey());
        String artifactType = template == null ? "" : defaultString(template.getArtifactType());
        String contractId = contract == null || contract.getId() == null ? "" : contract.getId().toString();
        throw new IllegalStateException(
                "Artifact schema coverage gate failed: template=" + templateKey
                        + ", artifactType=" + artifactType
                        + ", contractId=" + contractId
                        + " must define jsonSchema.properties before OpenAI json_schema generation.");
    }

    private Mono<AgentTemplate> loadTemplate(UUID templateId) {
        return templateRepository.findById(templateId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Шаблон артефактного агента не найден: " + templateId)))
                .filter(template -> Boolean.TRUE.equals(template.getEnabled()))
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Шаблон артефактного агента отключен: " + templateId)));
    }

    private Mono<ArtifactContract> loadContract(UUID templateId) {
        return templateRepository.findById(templateId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Шаблон артефактного агента не найден: " + templateId)))
                .flatMap(template -> {
                    if (template.getArtifactContractId() != null) {
                        return contractRepository.findById(template.getArtifactContractId());
                    }
                    return contractRepository.findLatestActiveByArtifactType(template.getArtifactType());
                })
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Контракт артефакта не найден для шаблона: " + templateId)));
    }

    private Mono<List<ArtifactSkill>> loadSkills(UUID templateId, ArtifactRunPreviewRequest request) {
        Set<String> selectedKeys = optionKeys(request, "skillKeys");
        Flux<ArtifactSkill> source = !optionProvided(request, "skillKeys")
                ? skillRepository.findEnabledByTemplateId(templateId)
                : skillRepository.findActiveOrderByName()
                .filter(skill -> selectedKeys.contains(skill.getKey()));
        return source.collectList();
    }

    private Mono<List<ArtifactValidator>> loadValidators(UUID templateId, ArtifactRunPreviewRequest request) {
        Set<String> selectedKeys = optionKeys(request, "validatorKeys");
        Flux<ArtifactValidator> source = !optionProvided(request, "validatorKeys")
                ? validatorRepository.findEnabledByTemplateId(templateId)
                : validatorRepository.findActiveOrderByName()
                .filter(validator -> selectedKeys.contains(validator.getKey()));
        return source.collectList();
    }

    private Mono<ArtifactRunEvent> saveEvent(
            UUID runId,
            String stage,
            String status,
            String message,
            Map<String, Object> payload) {

        return eventRepository.save(ArtifactRunEvent.builder()
                .runId(runId)
                .stage(stage)
                .status(status)
                .message(message)
                .payloadJson(jsonMapper.toJson(payload == null ? Map.of() : payload))
                .build());
    }

    private UUID firstSourcePageId(ArtifactRunPreviewRequest request) {
        if (request == null || request.sourcePageIds() == null || request.sourcePageIds().isEmpty()) {
            throw new IllegalArgumentException("Для предпросмотра артефакта нужна хотя бы одна sourcePageId.");
        }
        return request.sourcePageIds().get(0);
    }

    @SuppressWarnings("unchecked")
    private UUID firstSourcePageId(ArtifactRun run) {
        return jsonMapper.toList(run.getSourceRefsJson()).stream()
                .filter(Map.class::isInstance)
                .map(item -> (Map<String, Object>) item)
                .filter(item -> "PAGE".equalsIgnoreCase(valueAsString(item.get("type"), "")))
                .map(item -> valueAsString(item.get("id"), null))
                .filter(this::hasText)
                .findFirst()
                .map(UUID::fromString)
                .orElseThrow(() -> new IllegalArgumentException("В запуске артефакта нет ссылки на исходную PAGE."));
    }

    private boolean optionProvided(ArtifactRunPreviewRequest request, String optionName) {
        return request != null && request.options() != null && request.options().containsKey(optionName);
    }

    private Set<String> optionKeys(ArtifactRunPreviewRequest request, String optionName) {
        if (request == null || request.options() == null) {
            return Set.of();
        }
        Object raw = request.options().get(optionName);
        if (raw instanceof List<?> list) {
            return list.stream()
                    .map(String::valueOf)
                    .map(String::trim)
                    .filter(this::hasText)
                    .collect(LinkedHashSet::new, Set::add, Set::addAll);
        }
        if (raw instanceof String text) {
            Set<String> keys = new LinkedHashSet<>();
            for (String item : text.split("[,;\\s]+")) {
                if (hasText(item)) {
                    keys.add(item.trim());
                }
            }
            return keys;
        }
        return Set.of();
    }

    @SuppressWarnings("unchecked")
    private List<String> keysFromSnapshot(io.r2dbc.postgresql.codec.Json snapshotJson) {
        return jsonMapper.toList(snapshotJson).stream()
                .filter(Map.class::isInstance)
                .map(item -> (Map<String, Object>) item)
                .map(item -> valueAsString(item.get("key"), null))
                .filter(this::hasText)
                .distinct()
                .toList();
    }

    private Map<String, Object> requestOptions(ArtifactRunPreviewRequest request) {
        if (request == null || request.options() == null || request.options().isEmpty()) {
            return Map.of();
        }
        return new LinkedHashMap<>(request.options());
    }

    private Map<String, Object> requestOptions(AgentTemplate template, ArtifactRunPreviewRequest request) {
        Map<String, Object> effectiveOptions = templateRequestOptions(template);
        Map<String, Object> requestOptions = requestOptions(request);
        if (requestOptions.isEmpty()) {
            return effectiveOptions;
        }
        return mergeConfig(effectiveOptions, requestOptions);
    }

    private Map<String, Object> templateRequestOptions(AgentTemplate template) {
        if (template == null) {
            return Map.of();
        }
        Map<String, Object> inputPolicy = jsonMapper.toMap(template.getInputPolicyJson());
        if (inputPolicy.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> options = new LinkedHashMap<>();
        Map<String, Object> decompositionConfig = mapValue(inputPolicy.get("decompositionConfig"));
        if (!decompositionConfig.isEmpty()) {
            options.put("decompositionConfig", decompositionConfig);
        }
        for (String key : List.of("artifactGeneration", "llm")) {
            Map<String, Object> nested = mapValue(inputPolicy.get(key));
            if (!nested.isEmpty()) {
                options.put(key, nested);
            }
        }
        for (String key : List.of(
                "decompositionProfileId",
                "decompositionProfileVersionId",
                "decompositionRunId",
                "decompositionRunIds",
                "decompositionReusePolicy",
                "forceDecomposition",
                "skipDecomposition",
                "useDecomposition",
                "llmProvider",
                "provider",
                "llmModel",
                "model")) {
            if (inputPolicy.containsKey(key)) {
                options.put(key, inputPolicy.get(key));
            }
        }
        return options;
    }

    private Map<String, Object> mergeConfig(Map<String, Object> base, Map<String, Object> overrides) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (base != null) {
            merged.putAll(base);
        }
        if (overrides == null) {
            return merged;
        }
        overrides.forEach((key, value) -> {
            Object current = merged.get(key);
            if (current instanceof Map<?, ?> currentMap && value instanceof Map<?, ?> valueMap) {
                merged.put(key, mergeConfig(mapValue(currentMap), mapValue(valueMap)));
            } else {
                merged.put(key, value);
            }
        });
        return merged;
    }

    private Map<String, Object> mapValue(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, mapValue) -> result.put(String.valueOf(key), mapValue));
        return result;
    }

    private List<String> decompositionRunIdStrings(Map<String, Object> options) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        collectDecompositionRunIdStrings(values, options == null ? null : options.get("decompositionRunId"));
        collectDecompositionRunIdStrings(values, options == null ? null : options.get("decompositionRunIds"));
        return values.stream().toList();
    }

    private void collectDecompositionRunIdStrings(Set<String> values, Object raw) {
        if (raw == null) {
            return;
        }
        if (raw instanceof List<?> list) {
            list.forEach(item -> collectDecompositionRunIdStrings(values, item));
            return;
        }
        String text = String.valueOf(raw).trim();
        if (!hasText(text)) {
            return;
        }
        for (String item : text.split("[,;\\s]+")) {
            if (hasText(item)) {
                values.add(item.trim());
            }
        }
    }

    private String idempotencyKey(ArtifactRunPreviewRequest request) {
        if (request == null || request.options() == null) {
            return null;
        }
        String key = valueAsString(request.options().get("idempotencyKey"), null);
        if (!hasText(key)) {
            return null;
        }
        return key.length() > 160 ? key.substring(0, 160) : key;
    }

    private String defaultString(String value) {
        return value == null ? "" : value;
    }

    private String valueAsString(Object value, String fallback) {
        return value == null || !hasText(String.valueOf(value)) ? fallback : String.valueOf(value).trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
