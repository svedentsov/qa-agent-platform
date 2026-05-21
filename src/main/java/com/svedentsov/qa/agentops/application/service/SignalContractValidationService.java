package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.request.SignalContractValidationRequest;
import com.svedentsov.qa.agentops.api.dto.response.SignalContractResponse;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContract;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractField;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractValidationResult;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractValidationRun;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractVersion;
import com.svedentsov.qa.agentops.domain.signalcontract.repository.AgentOpsSignalContractFieldRepository;
import com.svedentsov.qa.agentops.domain.signalcontract.repository.AgentOpsSignalContractRepository;
import com.svedentsov.qa.agentops.domain.signalcontract.repository.AgentOpsSignalContractValidationResultRepository;
import com.svedentsov.qa.agentops.domain.signalcontract.repository.AgentOpsSignalContractValidationRunRepository;
import com.svedentsov.qa.agentops.domain.signalcontract.repository.AgentOpsSignalContractVersionRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SignalContractValidationService {

    private static final TypeReference<Object> OBJECT_TYPE = new TypeReference<>() {
    };

    private final AgentOpsSignalContractRepository contractRepository;
    private final AgentOpsSignalContractVersionRepository versionRepository;
    private final AgentOpsSignalContractFieldRepository fieldRepository;
    private final AgentOpsSignalContractValidationRunRepository validationRunRepository;
    private final AgentOpsSignalContractValidationResultRepository validationResultRepository;
    private final AgentOpsActorResolver actorResolver;
    private final AgentOpsJsonService jsonService;

    public Mono<SignalContractResponse.SignalContractValidationRunDto> validate(
            UUID versionId,
            SignalContractValidationRequest request
    ) {
        Map<String, Object> payload = request != null && request.payload() != null ? request.payload() : Map.of();
        Map<String, Object> context = request != null && request.context() != null ? request.context() : Map.of();
        String requestedBy = request == null ? null : request.createdBy();

        return versionRepository.findById(versionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal contract version not found: " + versionId)))
                .flatMap(version -> contractRepository.findById(version.getContractId())
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal contract not found: " + version.getContractId())))
                        .flatMap(contract -> fieldRepository.findByVersionIdOrderBySortOrderAsc(versionId).collectList()
                                .flatMap(fields -> actorResolver.resolve(requestedBy)
                                        .flatMap(actor -> persistValidation(contract, version, fields, payload, context, actor)))));
    }

    public Mono<SignalContractResponse.SignalContractValidationRunDto> getLatestValidation(UUID versionId) {
        return validationRunRepository.findLatestByVersionId(versionId)
                .flatMap(run -> validationResultRepository.findByRunIdOrderBySeverityAscFieldPathAsc(run.getId()).collectList()
                        .map(results -> mapValidationRun(run, results)));
    }

    public SignalContractResponse.SignalContractValidationRunDto mapValidationRun(
            AgentOpsSignalContractValidationRun run,
            List<AgentOpsSignalContractValidationResult> results
    ) {
        return SignalContractResponse.SignalContractValidationRunDto.builder()
                .id(run.getId())
                .runScope(run.getRunScope())
                .status(run.getStatus())
                .errorCount(run.getErrorCount())
                .warningCount(run.getWarningCount())
                .sampleSize(run.getSampleSize())
                .completedAt(run.getCompletedAt())
                .context(jsonService.toMap(run.getContext()))
                .results(results.stream().map(this::mapValidationResult).toList())
                .build();
    }

    private Mono<SignalContractResponse.SignalContractValidationRunDto> persistValidation(
            AgentOpsSignalContract contract,
            AgentOpsSignalContractVersion version,
            List<AgentOpsSignalContractField> fields,
            Map<String, Object> payload,
            Map<String, Object> context,
            String actor
    ) {
        List<ValidationIssue> issues = validatePayload(fields, payload);
        int errorCount = (int) issues.stream().filter(issue -> "error".equals(issue.severity())).count();
        int warningCount = (int) issues.stream().filter(issue -> "warning".equals(issue.severity())).count();
        String status = errorCount > 0 ? "failed" : warningCount > 0 ? "warning" : "passed";
        OffsetDateTime now = OffsetDateTime.now();

        AgentOpsSignalContractValidationRun run = AgentOpsSignalContractValidationRun.builder()
                .id(UUID.randomUUID())
                .contractId(contract.getId())
                .versionId(version.getId())
                .runScope("payload")
                .status(status)
                .errorCount(errorCount)
                .warningCount(warningCount)
                .sampleSize(payload.isEmpty() ? 0 : 1)
                .startedAt(now)
                .completedAt(now)
                .createdBy(actor)
                .context(jsonService.toJson(context))
                .build();

        List<AgentOpsSignalContractValidationResult> results = issues.stream()
                .map(issue -> AgentOpsSignalContractValidationResult.builder()
                        .id(UUID.randomUUID())
                        .runId(run.getId())
                        .severity(issue.severity())
                        .fieldPath(issue.fieldPath())
                        .message(issue.message())
                        .expectedValue(jsonValue(issue.expectedValue()))
                        .actualValue(jsonValue(issue.actualValue()))
                        .sampleRef(issue.sampleRef())
                        .createdAt(now)
                        .build())
                .toList();

        version.setValidationStatus(errorCount > 0 ? "error" : warningCount > 0 ? "warning" : "valid");
        version.setUpdatedAt(now);

        return validationRunRepository.save(run)
                .flatMap(saved -> validationResultRepository.saveAll(results).collectList()
                        .flatMap(savedResults -> versionRepository.save(version)
                                .thenReturn(mapValidationRun(saved, savedResults))));
    }

    private List<ValidationIssue> validatePayload(List<AgentOpsSignalContractField> fields, Map<String, Object> payload) {
        List<ValidationIssue> issues = new ArrayList<>();
        Map<String, AgentOpsSignalContractField> fieldByPath = fields.stream()
                .collect(Collectors.toMap(AgentOpsSignalContractField::getFieldPath, Function.identity(), (left, right) -> left, LinkedHashMap::new));

        for (AgentOpsSignalContractField field : fields) {
            Object value = getPath(payload, field.getFieldPath());
            if (value == MissingValue.INSTANCE) {
                if (field.isRequired()) {
                    issues.add(new ValidationIssue(
                            "error",
                            field.getFieldPath(),
                            "Поле '" + field.getFieldPath() + "' обязательно, но отсутствует в событии",
                            "present",
                            null,
                            null
                    ));
                }
                continue;
            }
            if (value == null) {
                if (!field.isNullable()) {
                    issues.add(new ValidationIssue(
                            "error",
                            field.getFieldPath(),
                            "Поле '" + field.getFieldPath() + "' не допускает null",
                            "non-null",
                            null,
                            null
                    ));
                }
                continue;
            }
            if (!matchesType(field, value)) {
                issues.add(new ValidationIssue(
                        "error",
                        field.getFieldPath(),
                        "Поле '" + field.getFieldPath() + "' имеет тип, несовместимый со схемой",
                        field.getJsonType(),
                        value.getClass().getSimpleName(),
                        null
                ));
            }
            List<String> enumValues = jsonService.toStringList(field.getEnumValues());
            if (!enumValues.isEmpty() && !enumValues.contains(String.valueOf(value))) {
                issues.add(new ValidationIssue(
                        "warning",
                        field.getFieldPath(),
                        "Поле '" + field.getFieldPath() + "' содержит значение вне enum",
                        enumValues,
                        value,
                        null
                ));
            }
        }

        Set<String> topLevelFields = fieldByPath.keySet().stream()
                .map(path -> path.contains(".") ? path.substring(0, path.indexOf('.')) : path)
                .collect(Collectors.toSet());
        payload.keySet().stream()
                .filter(key -> !topLevelFields.contains(key))
                .sorted()
                .forEach(key -> issues.add(new ValidationIssue(
                        "warning",
                        key,
                        "Поле '" + key + "' не описано в контракте",
                        "declared field",
                        payload.get(key),
                        null
                )));

        return issues;
    }

    private boolean matchesType(AgentOpsSignalContractField field, Object value) {
        String type = field.getJsonType();
        if ("string".equals(type)) {
            return value instanceof String;
        }
        if ("integer".equals(type)) {
            return value instanceof Number number && Math.rint(number.doubleValue()) == number.doubleValue();
        }
        if ("number".equals(type)) {
            return value instanceof Number;
        }
        if ("boolean".equals(type)) {
            return value instanceof Boolean;
        }
        if ("array".equals(type)) {
            return value instanceof List<?>;
        }
        if ("object".equals(type)) {
            return value instanceof Map<?, ?>;
        }
        return true;
    }

    private Object getPath(Map<String, Object> payload, String path) {
        if (payload.containsKey(path)) {
            return payload.get(path);
        }
        Object current = payload;
        for (String segment : path.split("\\.")) {
            if (!(current instanceof Map<?, ?> map) || !map.containsKey(segment)) {
                return MissingValue.INSTANCE;
            }
            current = map.get(segment);
        }
        return current;
    }

    private Json jsonValue(Object value) {
        return jsonService.toJson(value == null ? null : value);
    }

    private SignalContractResponse.SignalContractValidationResultDto mapValidationResult(AgentOpsSignalContractValidationResult result) {
        return SignalContractResponse.SignalContractValidationResultDto.builder()
                .id(result.getId())
                .severity(result.getSeverity())
                .fieldPath(result.getFieldPath())
                .message(result.getMessage())
                .expectedValue(jsonService.read(result.getExpectedValue(), OBJECT_TYPE, null))
                .actualValue(jsonService.read(result.getActualValue(), OBJECT_TYPE, null))
                .sampleRef(result.getSampleRef())
                .build();
    }

    private record ValidationIssue(
            String severity,
            String fieldPath,
            String message,
            Object expectedValue,
            Object actualValue,
            String sampleRef
    ) {
    }

    private enum MissingValue {
        INSTANCE
    }
}
