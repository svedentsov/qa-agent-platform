package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.request.SignalContractFieldRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalContractUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalContractVersionUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalContractValidationRequest;
import com.svedentsov.qa.agentops.api.dto.response.SignalContractResponse;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContract;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractConsumer;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractField;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractVersion;
import com.svedentsov.qa.agentops.domain.signalcontract.repository.AgentOpsSignalContractConsumerRepository;
import com.svedentsov.qa.agentops.domain.signalcontract.repository.AgentOpsSignalContractFieldRepository;
import com.svedentsov.qa.agentops.domain.signalcontract.repository.AgentOpsSignalContractRepository;
import com.svedentsov.qa.agentops.domain.signalcontract.repository.AgentOpsSignalContractVersionRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalSource;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalSourceRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SignalContractRegistryService {

    private static final int MAX_PAGE_SIZE = 10_000;
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final Set<String> CONTRACT_STATUSES = Set.of("draft", "active", "deprecated", "archived");
    private static final Set<String> FIELD_TYPES = Set.of("string", "integer", "number", "boolean", "object", "array");

    private final AgentOpsSignalContractRepository contractRepository;
    private final AgentOpsSignalContractVersionRepository versionRepository;
    private final AgentOpsSignalContractFieldRepository fieldRepository;
    private final AgentOpsSignalContractConsumerRepository consumerRepository;
    private final AgentOpsSignalSourceRepository sourceRepository;
    private final AgentOpsRawSignalRepository rawSignalRepository;
    private final SignalContractSchemaMaterializer schemaMaterializer;
    private final SignalContractDiffService diffService;
    private final SignalContractImpactService impactService;
    private final SignalContractValidationService validationService;
    private final AgentOpsAuditService auditService;
    private final AgentOpsActorResolver actorResolver;
    private final AgentOpsJsonService jsonService;

    public Mono<SignalContractResponse> searchContracts(
            String query,
            UUID sourceId,
            String status,
            String validationStatus,
            Boolean showDeprecated,
            int offset,
            int limit,
            String sort
    ) {
        int safeOffset = Math.max(offset, 0);
        int safeLimit = Math.min(Math.max(limit, 1), MAX_PAGE_SIZE);
        return Mono.zip(
                        contractRepository.findAllByOrderByCodeAsc().collectList(),
                        versionRepository.findAll().collectList(),
                        sourceRepository.findAll().collectList(),
                        consumerRepository.findAll().collectList()
                )
                .map(tuple -> {
                    List<AgentOpsSignalContract> contracts = tuple.getT1();
                    List<AgentOpsSignalContractVersion> versions = tuple.getT2();
                    Map<UUID, AgentOpsSignalSource> sources = tuple.getT3().stream()
                            .collect(Collectors.toMap(AgentOpsSignalSource::getId, Function.identity(), (left, right) -> left));
                    Map<UUID, AgentOpsSignalContractVersion> versionsById = versions.stream()
                            .collect(Collectors.toMap(AgentOpsSignalContractVersion::getId, Function.identity(), (left, right) -> left));
                    Map<UUID, List<AgentOpsSignalContractConsumer>> consumersByContract = tuple.getT4().stream()
                            .collect(Collectors.groupingBy(AgentOpsSignalContractConsumer::getContractId, LinkedHashMap::new, Collectors.toList()));

                    List<SignalContractResponse.SignalContractSummaryDto> allSummaries = contracts.stream()
                            .map(contract -> mapSummary(
                                    contract,
                                    currentVersion(contract, versions, versionsById),
                                    sources.get(contract.getSourceId()),
                                    consumersByContract.getOrDefault(contract.getId(), List.of())
                            ))
                            .toList();

                    List<SignalContractResponse.SignalContractSummaryDto> filtered = allSummaries.stream()
                            .filter(summary -> matchesQuery(summary, query))
                            .filter(summary -> sourceId == null || (summary.source() != null && sourceId.equals(summary.source().id())))
                            .filter(summary -> matchesValue(summary.status(), status))
                            .filter(summary -> matchesValue(summary.validationStatus(), validationStatus))
                            .filter(summary -> Boolean.TRUE.equals(showDeprecated) || !"deprecated".equals(summary.status()))
                            .sorted(summaryComparator(sort))
                            .toList();

                    List<SignalContractResponse.SignalContractSummaryDto> page = filtered.stream()
                            .skip(safeOffset)
                            .limit(safeLimit)
                            .toList();

                    return SignalContractResponse.builder()
                            .items(page)
                            .sources(buildSourceFacets(contracts, sources))
                            .counts(buildCounts(allSummaries))
                            .facets(buildFacets(allSummaries))
                            .pageMeta(SignalContractResponse.PageMetaDto.builder()
                                    .offset(safeOffset)
                                    .limit(safeLimit)
                                    .returned(page.size())
                                    .total(filtered.size())
                                    .hasMore(safeOffset + page.size() < filtered.size())
                                    .build())
                            .build();
                });
    }

    public Mono<SignalContractResponse.SignalContractDetailResponse> getDetail(UUID contractId) {
        return contractRepository.findById(contractId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal contract not found: " + contractId)))
                .flatMap(contract -> Mono.zip(
                                versionRepository.findByContractIdOrderByVersionOrderAsc(contractId).collectList(),
                                sourceRepository.findAll().collectList(),
                                consumerRepository.findByContractIdOrderByConsumerTypeAscConsumerCodeAsc(contractId).collectList()
                        )
                        .flatMap(tuple -> {
                            List<AgentOpsSignalContractVersion> versions = tuple.getT1();
                            Map<UUID, AgentOpsSignalSource> sources = tuple.getT2().stream()
                                    .collect(Collectors.toMap(AgentOpsSignalSource::getId, Function.identity(), (left, right) -> left));
                            AgentOpsSignalContractVersion current = currentVersion(contract, versions, versions.stream()
                                    .collect(Collectors.toMap(AgentOpsSignalContractVersion::getId, Function.identity(), (left, right) -> left)));
                            if (current == null) {
                                return Mono.just(emptyDetail(contract, sources.get(contract.getSourceId()), tuple.getT3(), versions));
                            }
                            return buildDetail(contract, current, versions, sources.get(contract.getSourceId()), tuple.getT3());
                        }));
    }

    public Mono<SignalContractResponse.SignalContractDetailResponse> createContract(SignalContractUpsertRequest request) {
        validateContractRequest(request);
        String code = normalizeCode(request.code());
        return actorResolver.resolve(request.changedBy())
                .flatMap(actor -> contractRepository.findByCode(code)
                        .flatMap(existing -> Mono.<AgentOpsSignalContract>error(new IllegalArgumentException("Signal contract code already exists: " + code)))
                        .switchIfEmpty(resolveSource(request.sourceId())
                                .flatMap(source -> {
                                    AgentOpsSignalContract contract = AgentOpsSignalContract.builder()
                                            .id(UUID.randomUUID())
                                            .code(code)
                                            .displayName(request.displayName().trim())
                                            .description(blankToNull(request.description()))
                                            .sourceId(request.sourceId())
                                            .owner(blankToNull(request.owner()))
                                            .domain(blankToNull(request.domain()))
                                            .status(normalizeStatus(request.status(), "draft"))
                                            .createdAt(now())
                                            .updatedAt(now())
                                            .changedBy(actor)
                                            .build();
                                    return contractRepository.save(contract)
                                            .flatMap(saved -> auditService.record(null, "signal_contract", saved.getId(), "created", actor, Map.of("code", saved.getCode()))
                                                    .thenReturn(saved));
                                }))
                        .flatMap(saved -> getDetail(saved.getId())));
    }

    public Mono<SignalContractResponse.SignalContractDetailResponse> createVersion(
            UUID contractId,
            SignalContractVersionUpsertRequest request
    ) {
        validateVersionRequest(request);
        return contractRepository.findById(contractId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal contract not found: " + contractId)))
                .flatMap(contract -> actorResolver.resolve(request.changedBy())
                        .flatMap(actor -> versionRepository.findByContractIdOrderByVersionOrderAsc(contractId).collectList()
                                .flatMap(existingVersions -> {
                                    if (existingVersions.stream().anyMatch(version -> version.getVersion().equalsIgnoreCase(request.version().trim()))) {
                                        return Mono.error(new IllegalArgumentException("Version already exists for contract: " + request.version()));
                                    }
                                    AgentOpsSignalContractVersion previous = resolvePreviousVersion(existingVersions, contract, request.previousVersionId()).orElse(null);
                                    int nextOrder = existingVersions.stream()
                                            .mapToInt(AgentOpsSignalContractVersion::getVersionOrder)
                                            .max()
                                            .orElse(0) + 1;
                                    return resolveFields(contract, previous, request.fields())
                                            .flatMap(fields -> saveVersion(contract, previous, request.version().trim(), nextOrder, fields, actor));
                                })));
    }

    public Mono<SignalContractResponse.SignalContractDetailResponse> updateVersion(
            UUID versionId,
            SignalContractVersionUpsertRequest request
    ) {
        return versionRepository.findById(versionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal contract version not found: " + versionId)))
                .flatMap(version -> contractRepository.findById(version.getContractId())
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal contract not found: " + version.getContractId())))
                        .flatMap(contract -> actorResolver.resolve(request == null ? null : request.changedBy())
                                .flatMap(actor -> Mono.zip(
                                                fieldRepository.findByVersionIdOrderBySortOrderAsc(versionId).collectList(),
                                                version.getPreviousVersionId() == null
                                                        ? Mono.just(Optional.<AgentOpsSignalContractVersion>empty())
                                                        : versionRepository.findById(version.getPreviousVersionId()).map(Optional::of).defaultIfEmpty(Optional.empty())
                                        )
                                        .flatMap(tuple -> {
                                            List<SignalContractFieldRequest> requestedFields = request == null ? null : request.fields();
                                            List<AgentOpsSignalContractField> fields = requestedFields == null
                                                    ? tuple.getT1()
                                                    : mapFieldRequests(requestedFields, versionId);
                                            version.setVersion(request != null && request.version() != null && !request.version().isBlank()
                                                    ? request.version().trim()
                                                    : version.getVersion());
                                            version.setLifecycleStatus(normalizeLifecycle(request == null ? null : request.lifecycleStatus(), version.getLifecycleStatus()));
                                            version.setChangedBy(actor);
                                            version.setUpdatedAt(now());
                                            return saveExistingVersion(contract, tuple.getT2().orElse(null), version, fields, actor);
                                        }))));
    }

    public Mono<SignalContractResponse.SignalContractDetailResponse> publishVersion(UUID versionId, String requestedBy) {
        return versionRepository.findById(versionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal contract version not found: " + versionId)))
                .flatMap(version -> contractRepository.findById(version.getContractId())
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal contract not found: " + version.getContractId())))
                        .flatMap(contract -> actorResolver.resolve(requestedBy)
                                .flatMap(actor -> versionRepository.findByContractIdOrderByVersionOrderAsc(contract.getId()).collectList()
                                        .flatMap(versions -> {
                                            OffsetDateTime now = now();
                                            versions.stream()
                                                    .filter(existing -> !existing.getId().equals(version.getId()) && "current".equals(existing.getLifecycleStatus()))
                                                    .forEach(existing -> {
                                                        existing.setLifecycleStatus("deprecated");
                                                        existing.setUpdatedAt(now);
                                                        existing.setChangedBy(actor);
                                                    });
                                            version.setLifecycleStatus("current");
                                            version.setPublishedAt(now);
                                            version.setUpdatedAt(now);
                                            version.setChangedBy(actor);
                                            contract.setCurrentVersionId(version.getId());
                                            contract.setStatus("active");
                                            contract.setUpdatedAt(now);
                                            contract.setChangedBy(actor);
                                            return Flux.fromIterable(versions.stream().filter(existing -> !existing.getId().equals(version.getId())).toList())
                                                    .flatMap(versionRepository::save)
                                                    .then(versionRepository.save(version))
                                                    .then(contractRepository.save(contract))
                                                    .flatMap(saved -> auditService.record(null, "signal_contract_version", version.getId(), "published", actor, Map.of("contractId", contract.getId().toString(), "version", version.getVersion()))
                                                            .then(getDetail(contract.getId())));
                                        }))));
    }

    public Mono<SignalContractResponse.SignalContractCompareResponse> compare(
            UUID contractId,
            UUID fromVersionId,
            UUID toVersionId
    ) {
        return contractRepository.findById(contractId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal contract not found: " + contractId)))
                .flatMap(contract -> versionRepository.findByContractIdOrderByVersionOrderAsc(contractId).collectList()
                        .flatMap(versions -> {
                            AgentOpsSignalContractVersion toVersion = resolveVersionForCompare(contract, versions, toVersionId, true);
                            AgentOpsSignalContractVersion fromVersion = resolveVersionForCompare(contract, versions, fromVersionId, false);
                            if (toVersion == null || fromVersion == null) {
                                return Mono.error(new IllegalArgumentException("Not enough versions to compare for contract: " + contractId));
                            }
                            return Mono.zip(
                                            fieldRepository.findByVersionIdOrderBySortOrderAsc(fromVersion.getId()).collectList(),
                                            fieldRepository.findByVersionIdOrderBySortOrderAsc(toVersion.getId()).collectList(),
                                            consumerRepository.findByContractIdOrderByConsumerTypeAscConsumerCodeAsc(contractId).collectList()
                                    )
                                    .map(tuple -> buildCompare(fromVersion, toVersion, tuple.getT1(), tuple.getT2(), tuple.getT3()));
                        }));
    }

    public Mono<SignalContractResponse.SignalContractValidationRunDto> validate(
            UUID versionId,
            SignalContractValidationRequest request
    ) {
        return validationService.validate(versionId, request);
    }

    private Mono<SignalContractResponse.SignalContractDetailResponse> buildDetail(
            AgentOpsSignalContract contract,
            AgentOpsSignalContractVersion current,
            List<AgentOpsSignalContractVersion> versions,
            AgentOpsSignalSource source,
            List<AgentOpsSignalContractConsumer> consumers
    ) {
        Mono<List<AgentOpsSignalContractField>> fieldsMono = fieldRepository.findByVersionIdOrderBySortOrderAsc(current.getId()).collectList();
        Mono<Optional<SignalContractResponse.SignalContractValidationRunDto>> latestValidationMono = validationService.getLatestValidation(current.getId())
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<Optional<SignalContractResponse.SignalContractCompareResponse>> compareMono = current.getPreviousVersionId() == null
                ? Mono.just(Optional.empty())
                : compare(contract.getId(), current.getPreviousVersionId(), current.getId())
                        .map(Optional::of)
                        .defaultIfEmpty(Optional.empty());

        return Mono.zip(fieldsMono, latestValidationMono, compareMono)
                .map(tuple -> {
                    List<AgentOpsSignalContractField> fields = tuple.getT1();
                    SignalContractResponse.SignalContractValidationRunDto latestValidation = tuple.getT2().orElse(null);
                    SignalContractResponse.SignalContractCompareResponse compare = tuple.getT3().orElse(null);
                    List<AgentOpsSignalContractConsumer> versionConsumers = consumers.stream()
                            .filter(consumer -> current.getId().equals(consumer.getVersionId()))
                            .toList();
                    return SignalContractResponse.SignalContractDetailResponse.builder()
                            .contract(mapSummary(contract, current, source, versionConsumers))
                            .fields(fields.stream().map(this::mapField).toList())
                            .jsonSchema(jsonService.toMap(current.getJsonSchema()))
                            .latestValidation(latestValidation)
                            .consumers(versionConsumers.stream().map(consumer -> impactService.mapConsumer(consumer, false)).toList())
                            .impact(impactService.buildImpact(versionConsumers, compare == null ? List.of() : compare.changes()))
                            .versions(versions.stream().map(this::mapVersion).toList())
                            .compare(compare)
                            .build();
                });
    }

    private SignalContractResponse.SignalContractDetailResponse emptyDetail(
            AgentOpsSignalContract contract,
            AgentOpsSignalSource source,
            List<AgentOpsSignalContractConsumer> consumers,
            List<AgentOpsSignalContractVersion> versions
    ) {
        return SignalContractResponse.SignalContractDetailResponse.builder()
                .contract(mapSummary(contract, null, source, consumers))
                .fields(List.of())
                .jsonSchema(Map.of())
                .latestValidation(null)
                .consumers(consumers.stream().map(consumer -> impactService.mapConsumer(consumer, false)).toList())
                .impact(impactService.buildImpact(consumers, List.of()))
                .versions(versions.stream().map(this::mapVersion).toList())
                .compare(null)
                .build();
    }

    private Mono<SignalContractResponse.SignalContractDetailResponse> saveVersion(
            AgentOpsSignalContract contract,
            AgentOpsSignalContractVersion previous,
            String versionLabel,
            int versionOrder,
            List<AgentOpsSignalContractField> fields,
            String actor
    ) {
        AgentOpsSignalContractVersion version = AgentOpsSignalContractVersion.builder()
                .id(UUID.randomUUID())
                .contractId(contract.getId())
                .version(versionLabel)
                .versionOrder(versionOrder)
                .lifecycleStatus("draft")
                .compatibilityStatus("compatible")
                .validationStatus("unknown")
                .breakingChangeCount(0)
                .previousVersionId(previous == null ? null : previous.getId())
                .changeSummary(jsonService.toJson(Map.of("added", fields.size(), "changed", 0, "removed", 0)))
                .createdAt(now())
                .updatedAt(now())
                .changedBy(actor)
                .build();
        List<AgentOpsSignalContractField> versionFields = fields.stream()
                .map(field -> copyField(field, version.getId()))
                .toList();
        return applyDiffAndSchema(contract, previous, version, versionFields)
                .flatMap(prepared -> versionRepository.save(prepared)
                        .flatMap(saved -> fieldRepository.saveAll(versionFields).collectList()
                                .then(copyConsumers(contract.getId(), previous, saved.getId()))
                                .then(auditService.record(null, "signal_contract_version", saved.getId(), "created", actor, Map.of("contractId", contract.getId().toString(), "version", saved.getVersion())))
                                .then(getDetail(contract.getId()))));
    }

    private Mono<SignalContractResponse.SignalContractDetailResponse> saveExistingVersion(
            AgentOpsSignalContract contract,
            AgentOpsSignalContractVersion previous,
            AgentOpsSignalContractVersion version,
            List<AgentOpsSignalContractField> fields,
            String actor
    ) {
        List<AgentOpsSignalContractField> versionFields = fields.stream()
                .map(field -> copyField(field, version.getId()))
                .toList();
        return applyDiffAndSchema(contract, previous, version, versionFields)
                .flatMap(prepared -> fieldRepository.deleteByVersionId(version.getId())
                        .then(versionRepository.save(prepared))
                        .flatMap(saved -> fieldRepository.saveAll(versionFields).collectList()
                                .then(auditService.record(null, "signal_contract_version", saved.getId(), "updated", actor, Map.of("contractId", contract.getId().toString(), "version", saved.getVersion())))
                                .then(getDetail(contract.getId()))));
    }

    private Mono<AgentOpsSignalContractVersion> applyDiffAndSchema(
            AgentOpsSignalContract contract,
            AgentOpsSignalContractVersion previous,
            AgentOpsSignalContractVersion version,
            List<AgentOpsSignalContractField> fields
    ) {
        Mono<List<AgentOpsSignalContractField>> previousFieldsMono = previous == null
                ? Mono.just(List.of())
                : fieldRepository.findByVersionIdOrderBySortOrderAsc(previous.getId()).collectList();
        return previousFieldsMono.map(previousFields -> {
            SignalContractDiffService.SignalContractDiffResult diff = diffService.compare(previousFields, fields);
            version.setBreakingChangeCount(diff.summary().breaking());
            version.setCompatibilityStatus(diff.summary().breaking() > 0 ? "breaking" : diff.summary().warnings() > 0 ? "warning" : "compatible");
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("added", diff.summary().added());
            summary.put("changed", diff.summary().changed());
            summary.put("removed", diff.summary().removed());
            summary.put("breaking", diff.summary().breaking());
            summary.put("warnings", diff.summary().warnings());
            version.setChangeSummary(jsonService.toJson(summary));
            return schemaMaterializer.applySchema(contract, version, fields);
        });
    }

    private Mono<Void> copyConsumers(UUID contractId, AgentOpsSignalContractVersion previous, UUID versionId) {
        if (previous == null) {
            return Mono.empty();
        }
        return consumerRepository.findByVersionIdOrderByConsumerTypeAscConsumerCodeAsc(previous.getId())
                .map(consumer -> AgentOpsSignalContractConsumer.builder()
                        .id(UUID.randomUUID())
                        .contractId(contractId)
                        .versionId(versionId)
                        .consumerType(consumer.getConsumerType())
                        .consumerId(consumer.getConsumerId())
                        .consumerCode(consumer.getConsumerCode())
                        .consumerName(consumer.getConsumerName())
                        .relationRole(consumer.getRelationRole())
                        .impactLevel(consumer.getImpactLevel())
                        .requiresUpdate(consumer.isRequiresUpdate())
                        .details(consumer.getDetails())
                        .createdAt(now())
                        .updatedAt(now())
                        .build())
                .collectList()
                .flatMap(consumers -> consumers.isEmpty() ? Mono.empty() : consumerRepository.saveAll(consumers).then());
    }

    private Mono<List<AgentOpsSignalContractField>> resolveFields(
            AgentOpsSignalContract contract,
            AgentOpsSignalContractVersion previous,
            List<SignalContractFieldRequest> requestedFields
    ) {
        if (requestedFields != null && !requestedFields.isEmpty()) {
            return Mono.just(mapFieldRequests(requestedFields, UUID.randomUUID()));
        }
        if (previous != null) {
            return fieldRepository.findByVersionIdOrderBySortOrderAsc(previous.getId()).collectList();
        }
        if (contract.getSourceId() == null) {
            return Mono.just(List.of());
        }
        return rawSignalRepository.findAllByOrderByCodeAsc()
                .filter(signal -> contract.getSourceId().equals(signal.getSourceId()))
                .collectList()
                .map(this::fieldsFromSignals);
    }

    private List<AgentOpsSignalContractField> fieldsFromSignals(List<AgentOpsRawSignal> signals) {
        List<AgentOpsSignalContractField> fields = new ArrayList<>();
        fields.add(baseField("event_id", "string", null, true, "Unique event identifier.", 10));
        fields.add(baseField("timestamp", "string", "date-time", true, "Event timestamp in UTC.", 20));
        int order = 100;
        for (AgentOpsRawSignal signal : signals) {
            fields.add(AgentOpsSignalContractField.builder()
                    .id(UUID.randomUUID())
                    .fieldPath(signal.getCode())
                    .fieldName(signal.getCode())
                    .jsonType(jsonType(signal.getDataType()))
                    .required(signal.isRequired())
                    .nullable(false)
                    .enumValues(jsonService.toJson(List.of()))
                    .description(signal.getDescription())
                    .sourceSignalId(signal.getId())
                    .sourceSignalCode(signal.getCode())
                    .sortOrder(order++)
                    .createdAt(now())
                    .build());
        }
        return fields;
    }

    private AgentOpsSignalContractField baseField(String path, String type, String format, boolean required, String description, int sortOrder) {
        return AgentOpsSignalContractField.builder()
                .id(UUID.randomUUID())
                .fieldPath(path)
                .fieldName(path)
                .jsonType(type)
                .format(format)
                .required(required)
                .nullable(false)
                .enumValues(jsonService.toJson(List.of()))
                .description(description)
                .sortOrder(sortOrder)
                .createdAt(now())
                .build();
    }

    private List<AgentOpsSignalContractField> mapFieldRequests(List<SignalContractFieldRequest> requests, UUID versionId) {
        List<AgentOpsSignalContractField> fields = new ArrayList<>();
        int index = 0;
        for (SignalContractFieldRequest request : requests) {
            if (request.fieldPath() == null || request.fieldPath().isBlank()) {
                throw new IllegalArgumentException("Field path is required");
            }
            String type = request.jsonType() == null || request.jsonType().isBlank() ? "string" : request.jsonType().trim().toLowerCase(Locale.ROOT);
            if (!FIELD_TYPES.contains(type)) {
                throw new IllegalArgumentException("Unsupported field type: " + request.jsonType());
            }
            fields.add(AgentOpsSignalContractField.builder()
                    .id(UUID.randomUUID())
                    .versionId(versionId)
                    .fieldPath(request.fieldPath().trim())
                    .fieldName(request.fieldName() == null || request.fieldName().isBlank() ? request.fieldPath().trim() : request.fieldName().trim())
                    .parentPath(blankToNull(request.parentPath()))
                    .jsonType(type)
                    .format(blankToNull(request.format()))
                    .required(Boolean.TRUE.equals(request.required()))
                    .nullable(Boolean.TRUE.equals(request.nullable()))
                    .enumValues(jsonService.toJson(request.enumValues() == null ? List.of() : request.enumValues()))
                    .description(blankToNull(request.description()))
                    .sourceSignalId(request.sourceSignalId())
                    .sourceSignalCode(blankToNull(request.sourceSignalCode()))
                    .sortOrder(request.sortOrder() == null ? index : request.sortOrder())
                    .createdAt(now())
                    .build());
            index++;
        }
        return fields;
    }

    private SignalContractResponse.SignalContractCompareResponse buildCompare(
            AgentOpsSignalContractVersion fromVersion,
            AgentOpsSignalContractVersion toVersion,
            List<AgentOpsSignalContractField> fromFields,
            List<AgentOpsSignalContractField> toFields,
            List<AgentOpsSignalContractConsumer> consumers
    ) {
        SignalContractDiffService.SignalContractDiffResult diff = diffService.compare(fromFields, toFields);
        return SignalContractResponse.SignalContractCompareResponse.builder()
                .fromVersion(mapVersion(fromVersion))
                .toVersion(mapVersion(toVersion))
                .summary(diff.summary())
                .changes(diff.changes())
                .impact(impactService.buildImpact(consumers, diff.changes()))
                .build();
    }

    private SignalContractResponse.SignalContractSummaryDto mapSummary(
            AgentOpsSignalContract contract,
            AgentOpsSignalContractVersion version,
            AgentOpsSignalSource source,
            List<AgentOpsSignalContractConsumer> consumers
    ) {
        int compatibleMetricCount = (int) consumers.stream()
                .filter(consumer -> "metric".equals(consumer.getConsumerType()))
                .filter(consumer -> !consumer.isRequiresUpdate())
                .count();
        return SignalContractResponse.SignalContractSummaryDto.builder()
                .id(contract.getId())
                .code(contract.getCode())
                .displayName(contract.getDisplayName())
                .description(contract.getDescription())
                .status(contract.getStatus())
                .domain(contract.getDomain())
                .currentVersionId(version == null ? null : version.getId())
                .version(version == null ? null : version.getVersion())
                .lifecycleStatus(version == null ? null : version.getLifecycleStatus())
                .fieldCount(version == null ? 0 : version.getFieldCount())
                .requiredFieldCount(version == null ? 0 : version.getRequiredCount())
                .compatibleMetricCount(compatibleMetricCount)
                .breakingChangeCount(version == null ? 0 : version.getBreakingChangeCount())
                .compatibilityStatus(version == null ? "unknown" : version.getCompatibilityStatus())
                .validationStatus(version == null ? "unknown" : version.getValidationStatus())
                .source(mapSource(source))
                .owner(contract.getOwner())
                .changedBy(contract.getChangedBy())
                .updatedAt(contract.getUpdatedAt())
                .build();
    }

    private SignalContractResponse.SignalContractVersionDto mapVersion(AgentOpsSignalContractVersion version) {
        return SignalContractResponse.SignalContractVersionDto.builder()
                .id(version.getId())
                .version(version.getVersion())
                .versionOrder(version.getVersionOrder())
                .lifecycleStatus(version.getLifecycleStatus())
                .compatibilityStatus(version.getCompatibilityStatus())
                .validationStatus(version.getValidationStatus())
                .fieldCount(version.getFieldCount())
                .requiredCount(version.getRequiredCount())
                .breakingChangeCount(version.getBreakingChangeCount())
                .previousVersionId(version.getPreviousVersionId())
                .changeSummary(jsonService.toMap(version.getChangeSummary()))
                .publishedAt(version.getPublishedAt())
                .updatedAt(version.getUpdatedAt())
                .build();
    }

    private SignalContractResponse.SignalContractFieldDto mapField(AgentOpsSignalContractField field) {
        return SignalContractResponse.SignalContractFieldDto.builder()
                .id(field.getId())
                .versionId(field.getVersionId())
                .fieldPath(field.getFieldPath())
                .fieldName(field.getFieldName())
                .parentPath(field.getParentPath())
                .jsonType(field.getJsonType())
                .format(field.getFormat())
                .required(field.isRequired())
                .nullable(field.isNullable())
                .enumValues(jsonService.toStringList(field.getEnumValues()))
                .description(field.getDescription())
                .sourceSignalId(field.getSourceSignalId())
                .sourceSignalCode(field.getSourceSignalCode())
                .sortOrder(field.getSortOrder())
                .build();
    }

    private SignalContractResponse.SourceDto mapSource(AgentOpsSignalSource source) {
        if (source == null) {
            return null;
        }
        return SignalContractResponse.SourceDto.builder()
                .id(source.getId())
                .code(source.getCode())
                .name(source.getName())
                .sourceType(source.getSourceType())
                .owner(source.getOwner())
                .schemaVersion(source.getSchemaVersion())
                .build();
    }

    private AgentOpsSignalContractVersion currentVersion(
            AgentOpsSignalContract contract,
            List<AgentOpsSignalContractVersion> versions,
            Map<UUID, AgentOpsSignalContractVersion> versionsById
    ) {
        if (contract.getCurrentVersionId() != null && versionsById.containsKey(contract.getCurrentVersionId())) {
            return versionsById.get(contract.getCurrentVersionId());
        }
        return versions.stream()
                .filter(version -> contract.getId().equals(version.getContractId()))
                .max(Comparator.comparingInt(AgentOpsSignalContractVersion::getVersionOrder))
                .orElse(null);
    }

    private Optional<AgentOpsSignalContractVersion> resolvePreviousVersion(
            List<AgentOpsSignalContractVersion> existingVersions,
            AgentOpsSignalContract contract,
            UUID previousVersionId
    ) {
        if (previousVersionId != null) {
            return existingVersions.stream().filter(version -> previousVersionId.equals(version.getId())).findFirst();
        }
        if (contract.getCurrentVersionId() != null) {
            return existingVersions.stream().filter(version -> contract.getCurrentVersionId().equals(version.getId())).findFirst();
        }
        return existingVersions.stream().max(Comparator.comparingInt(AgentOpsSignalContractVersion::getVersionOrder));
    }

    private AgentOpsSignalContractVersion resolveVersionForCompare(
            AgentOpsSignalContract contract,
            List<AgentOpsSignalContractVersion> versions,
            UUID requestedVersionId,
            boolean target
    ) {
        if (requestedVersionId != null) {
            return versions.stream().filter(version -> requestedVersionId.equals(version.getId())).findFirst().orElse(null);
        }
        if (target) {
            return versions.stream()
                    .filter(version -> Objects.equals(contract.getCurrentVersionId(), version.getId()))
                    .findFirst()
                    .orElseGet(() -> versions.stream().max(Comparator.comparingInt(AgentOpsSignalContractVersion::getVersionOrder)).orElse(null));
        }
        AgentOpsSignalContractVersion current = resolveVersionForCompare(contract, versions, null, true);
        if (current == null) {
            return null;
        }
        if (current.getPreviousVersionId() != null) {
            return versions.stream().filter(version -> current.getPreviousVersionId().equals(version.getId())).findFirst().orElse(null);
        }
        return versions.stream()
                .filter(version -> !version.getId().equals(current.getId()))
                .max(Comparator.comparingInt(AgentOpsSignalContractVersion::getVersionOrder))
                .orElse(null);
    }

    private AgentOpsSignalContractField copyField(AgentOpsSignalContractField field, UUID versionId) {
        return AgentOpsSignalContractField.builder()
                .id(UUID.randomUUID())
                .versionId(versionId)
                .fieldPath(field.getFieldPath())
                .fieldName(field.getFieldName())
                .parentPath(field.getParentPath())
                .jsonType(field.getJsonType())
                .format(field.getFormat())
                .required(field.isRequired())
                .nullable(field.isNullable())
                .enumValues(field.getEnumValues() == null ? jsonService.toJson(List.of()) : field.getEnumValues())
                .description(field.getDescription())
                .sourceSignalId(field.getSourceSignalId())
                .sourceSignalCode(field.getSourceSignalCode())
                .sortOrder(field.getSortOrder())
                .createdAt(now())
                .build();
    }

    private List<SignalContractResponse.SourceFacetDto> buildSourceFacets(
            List<AgentOpsSignalContract> contracts,
            Map<UUID, AgentOpsSignalSource> sources
    ) {
        Map<UUID, Long> counts = contracts.stream()
                .filter(contract -> contract.getSourceId() != null)
                .collect(Collectors.groupingBy(AgentOpsSignalContract::getSourceId, Collectors.counting()));
        return sources.values().stream()
                .sorted(Comparator.comparing(AgentOpsSignalSource::getCode))
                .map(source -> SignalContractResponse.SourceFacetDto.builder()
                        .id(source.getId())
                        .code(source.getCode())
                        .name(source.getName())
                        .sourceType(source.getSourceType())
                        .contractCount(counts.getOrDefault(source.getId(), 0L))
                        .build())
                .toList();
    }

    private SignalContractResponse.CountsDto buildCounts(List<SignalContractResponse.SignalContractSummaryDto> summaries) {
        return SignalContractResponse.CountsDto.builder()
                .all(summaries.size())
                .current(summaries.stream().filter(summary -> "current".equals(summary.lifecycleStatus())).count())
                .deprecated(summaries.stream().filter(summary -> "deprecated".equals(summary.status())).count())
                .withWarnings(summaries.stream().filter(summary -> "warning".equals(summary.validationStatus())).count())
                .withErrors(summaries.stream().filter(summary -> "error".equals(summary.validationStatus())).count())
                .build();
    }

    private SignalContractResponse.FacetsDto buildFacets(List<SignalContractResponse.SignalContractSummaryDto> summaries) {
        return SignalContractResponse.FacetsDto.builder()
                .statuses(facet(summaries.stream().map(SignalContractResponse.SignalContractSummaryDto::status).toList()))
                .sources(facet(summaries.stream().map(summary -> summary.source() == null ? null : summary.source().code()).toList()))
                .domains(facet(summaries.stream().map(SignalContractResponse.SignalContractSummaryDto::domain).toList()))
                .owners(facet(summaries.stream().map(SignalContractResponse.SignalContractSummaryDto::owner).toList()))
                .validationStatuses(facet(summaries.stream().map(SignalContractResponse.SignalContractSummaryDto::validationStatus).toList()))
                .build();
    }

    private List<SignalContractResponse.FacetCountDto> facet(List<String> values) {
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()))
                .entrySet()
                .stream()
                .map(entry -> SignalContractResponse.FacetCountDto.builder().value(entry.getKey()).count(entry.getValue()).build())
                .toList();
    }

    private Comparator<SignalContractResponse.SignalContractSummaryDto> summaryComparator(String sort) {
        if ("updated_desc".equals(sort)) {
            return Comparator.comparing(
                    SignalContractResponse.SignalContractSummaryDto::updatedAt,
                    Comparator.nullsLast(Comparator.reverseOrder())
            );
        }
        if ("fields_desc".equals(sort)) {
            return Comparator.comparingInt(SignalContractResponse.SignalContractSummaryDto::fieldCount).reversed();
        }
        return Comparator.comparing(SignalContractResponse.SignalContractSummaryDto::code, Comparator.nullsLast(String::compareToIgnoreCase));
    }

    private boolean matchesQuery(SignalContractResponse.SignalContractSummaryDto summary, String query) {
        if (query == null || query.isBlank()) {
            return true;
        }
        String needle = query.toLowerCase(Locale.ROOT);
        return contains(summary.code(), needle)
                || contains(summary.displayName(), needle)
                || contains(summary.description(), needle)
                || (summary.source() != null && (contains(summary.source().code(), needle) || contains(summary.source().name(), needle)));
    }

    private boolean contains(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }

    private boolean matchesValue(String actual, String expected) {
        return expected == null || expected.isBlank() || Objects.equals(normalize(actual), normalize(expected));
    }

    private String normalize(String value) {
        return value == null ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    private void validateContractRequest(SignalContractUpsertRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Signal contract request is required");
        }
        if (request.code() == null || request.code().isBlank()) {
            throw new IllegalArgumentException("Signal contract code is required");
        }
        if (request.displayName() == null || request.displayName().isBlank()) {
            throw new IllegalArgumentException("Signal contract display name is required");
        }
        String status = normalizeStatus(request.status(), "draft");
        if (!CONTRACT_STATUSES.contains(status)) {
            throw new IllegalArgumentException("Unsupported signal contract status: " + request.status());
        }
    }

    private void validateVersionRequest(SignalContractVersionUpsertRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Signal contract version request is required");
        }
        if (request.version() == null || request.version().isBlank()) {
            throw new IllegalArgumentException("Signal contract version is required");
        }
    }

    private Mono<AgentOpsSignalSource> resolveSource(UUID sourceId) {
        if (sourceId == null) {
            return Mono.just(AgentOpsSignalSource.builder().build());
        }
        return sourceRepository.findById(sourceId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal source not found: " + sourceId)));
    }

    private String normalizeCode(String code) {
        return code.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]+", "_");
    }

    private String normalizeStatus(String status, String fallback) {
        return status == null || status.isBlank() ? fallback : status.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeLifecycle(String lifecycleStatus, String fallback) {
        return lifecycleStatus == null || lifecycleStatus.isBlank() ? fallback : lifecycleStatus.trim().toLowerCase(Locale.ROOT);
    }

    private String jsonType(String dataType) {
        if (dataType == null) {
            return "string";
        }
        return switch (dataType.toLowerCase(Locale.ROOT)) {
            case "integer", "long", "int" -> "integer";
            case "decimal", "double", "float", "number" -> "number";
            case "boolean", "bool" -> "boolean";
            case "object", "array" -> dataType.toLowerCase(Locale.ROOT);
            default -> "string";
        };
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now();
    }
}
