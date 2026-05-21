package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.SignalContractResponse;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractField;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SignalContractDiffService {

    private static final Set<String> NUMERIC_TYPES = Set.of("integer", "number");

    public SignalContractDiffResult compare(
            List<AgentOpsSignalContractField> fromFields,
            List<AgentOpsSignalContractField> toFields
    ) {
        Map<String, AgentOpsSignalContractField> fromByPath = fromFields.stream()
                .collect(Collectors.toMap(AgentOpsSignalContractField::getFieldPath, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<String, AgentOpsSignalContractField> toByPath = toFields.stream()
                .collect(Collectors.toMap(AgentOpsSignalContractField::getFieldPath, Function.identity(), (left, right) -> left, LinkedHashMap::new));

        Map<String, SignalContractResponse.SignalContractFieldChangeDto> changes = new LinkedHashMap<>();

        for (AgentOpsSignalContractField target : toFields) {
            AgentOpsSignalContractField source = fromByPath.get(target.getFieldPath());
            if (source == null) {
                boolean breaking = target.isRequired();
                changes.put(target.getFieldPath(), SignalContractResponse.SignalContractFieldChangeDto.builder()
                        .fieldPath(target.getFieldPath())
                        .changeType("added")
                        .toType(target.getJsonType())
                        .toRequired(target.isRequired())
                        .compatibility(breaking ? "breaking" : "compatible")
                        .breaking(breaking)
                        .description(breaking ? "Добавлено новое обязательное поле" : "Добавлено новое опциональное поле")
                        .build());
            } else if (fieldChanged(source, target)) {
                ChangeClassification classification = classifyChange(source, target);
                changes.put(target.getFieldPath(), SignalContractResponse.SignalContractFieldChangeDto.builder()
                        .fieldPath(target.getFieldPath())
                        .changeType("changed")
                        .fromType(source.getJsonType())
                        .toType(target.getJsonType())
                        .fromRequired(source.isRequired())
                        .toRequired(target.isRequired())
                        .compatibility(classification.compatibility())
                        .breaking(classification.breaking())
                        .description(classification.description())
                        .build());
            }
        }

        for (AgentOpsSignalContractField source : fromFields) {
            if (!toByPath.containsKey(source.getFieldPath())) {
                changes.put(source.getFieldPath(), SignalContractResponse.SignalContractFieldChangeDto.builder()
                        .fieldPath(source.getFieldPath())
                        .changeType("removed")
                        .fromType(source.getJsonType())
                        .fromRequired(source.isRequired())
                        .compatibility("breaking")
                        .breaking(true)
                        .description("Поле удалено из версии контракта")
                        .build());
            }
        }

        List<SignalContractResponse.SignalContractFieldChangeDto> sortedChanges = changes.values().stream()
                .sorted(Comparator.comparing(SignalContractResponse.SignalContractFieldChangeDto::fieldPath))
                .toList();

        int added = count(sortedChanges, "added");
        int changed = count(sortedChanges, "changed");
        int removed = count(sortedChanges, "removed");
        int breaking = (int) sortedChanges.stream().filter(SignalContractResponse.SignalContractFieldChangeDto::breaking).count();
        int warnings = (int) sortedChanges.stream().filter(change -> "warning".equals(change.compatibility())).count();
        int compatible = sortedChanges.size() - breaking - warnings;

        return new SignalContractDiffResult(
                SignalContractResponse.SignalContractDiffSummaryDto.builder()
                        .added(added)
                        .changed(changed)
                        .removed(removed)
                        .compatible(compatible)
                        .warnings(warnings)
                        .breaking(breaking)
                        .build(),
                sortedChanges
        );
    }

    private boolean fieldChanged(AgentOpsSignalContractField source, AgentOpsSignalContractField target) {
        return !Objects.equals(source.getJsonType(), target.getJsonType())
                || !Objects.equals(source.getFormat(), target.getFormat())
                || source.isRequired() != target.isRequired()
                || source.isNullable() != target.isNullable()
                || !Objects.equals(source.getEnumValues() == null ? null : source.getEnumValues().asString(), target.getEnumValues() == null ? null : target.getEnumValues().asString());
    }

    private ChangeClassification classifyChange(AgentOpsSignalContractField source, AgentOpsSignalContractField target) {
        if (!Objects.equals(source.getJsonType(), target.getJsonType())) {
            boolean numericWidening = "integer".equals(source.getJsonType()) && "number".equals(target.getJsonType());
            if (numericWidening || (NUMERIC_TYPES.contains(source.getJsonType()) && NUMERIC_TYPES.contains(target.getJsonType()))) {
                return new ChangeClassification("warning", false, "Изменен числовой тип поля, требуется проверить потребителей");
            }
            return new ChangeClassification("breaking", true, "Тип поля изменен несовместимо");
        }
        if (!source.isRequired() && target.isRequired()) {
            return new ChangeClassification("breaking", true, "Опциональное поле стало обязательным");
        }
        if (source.isRequired() && !target.isRequired()) {
            return new ChangeClassification("compatible", false, "Обязательное поле стало опциональным");
        }
        if (source.isNullable() && !target.isNullable()) {
            return new ChangeClassification("warning", false, "Поле перестало принимать null");
        }
        return new ChangeClassification("warning", false, "Изменены ограничения или метаданные поля");
    }

    private int count(List<SignalContractResponse.SignalContractFieldChangeDto> changes, String type) {
        return (int) changes.stream().filter(change -> type.equals(change.changeType())).count();
    }

    public record SignalContractDiffResult(
            SignalContractResponse.SignalContractDiffSummaryDto summary,
            List<SignalContractResponse.SignalContractFieldChangeDto> changes
    ) {
    }

    private record ChangeClassification(String compatibility, boolean breaking, String description) {
    }
}
