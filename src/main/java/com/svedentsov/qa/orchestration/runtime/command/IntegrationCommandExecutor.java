package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.integrations.api.dto.IntegrationDto;
import com.svedentsov.qa.integrations.domain.IntegrationConfig;
import com.svedentsov.qa.integrations.service.IntegrationService;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Описывает вложенный компонент Integration Command Executor, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class IntegrationCommandExecutor implements DeterministicCommandExecutor {

    private final IntegrationService integrationService;

    public IntegrationCommandExecutor(IntegrationService integrationService) {
        this.integrationService = integrationService;
    }

    @Override
    public boolean supports(DeterministicCommandExtraction command) {
        return command != null
                && command.domain() == DeterministicCommandDomain.INTEGRATION
                && "integration".equals(command.targetType())
                && (command.intent() == DeterministicCommandIntent.UPDATE_FIELD
                || command.intent() == DeterministicCommandIntent.DELETE);
    }

    @Override
    public DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        if (!MultilingualCommandText.hasText(command.targetId())) {
            return DeterministicCommandValidationResult.invalid("Integration id is required.");
        }
        if (parseId(command.targetId()) == null) {
            return DeterministicCommandValidationResult.invalid("Integration id must be UUID.");
        }
        if (command.intent() == DeterministicCommandIntent.UPDATE_FIELD) {
            Optional<String> field = IntegrationCommandFields.canonical(command.field());
            if (field.isEmpty()) {
                return DeterministicCommandValidationResult.invalid("Unsupported integration field: " + command.field() + ".");
            }
            try {
                validateValue(field.get(), command.value());
            } catch (IllegalArgumentException error) {
                return DeterministicCommandValidationResult.invalid(error.getMessage());
            }
        }
        return DeterministicCommandValidationResult.ok();
    }

    @Override
    public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        UUID id = parseId(command.targetId());
        if (command.intent() == DeterministicCommandIntent.UPDATE_FIELD) {
            return updateField(id, command);
        }
        if (command.intent() == DeterministicCommandIntent.DELETE) {
            return delete(id, command);
        }
        return Mono.just(DeterministicCommandExecutionResult.unsupported(
                "Unsupported integration command: " + command.intent() + "."
        ));
    }

    private Mono<DeterministicCommandExecutionResult> updateField(UUID id, DeterministicCommandExtraction command) {
        String field = IntegrationCommandFields.canonical(command.field()).orElseThrow();
        return integrationService.getById(id)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Integration not found: " + id)))
                .flatMap(existing -> {
                    Object oldValue = fieldValue(existing, field);
                    IntegrationDto merged = withField(existing, field, command.value());
                    return integrationService.createOrUpdate(merged)
                            .map(updated -> DeterministicCommandExecutionResult.executed(
                                    oldValue,
                                    fieldValue(updated, field),
                                    details(command, id, field, "update")
                            ));
                });
    }

    private Mono<DeterministicCommandExecutionResult> delete(UUID id, DeterministicCommandExtraction command) {
        return integrationService.getById(id)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Integration not found: " + id)))
                .flatMap(existing -> integrationService.delete(id)
                        .thenReturn(DeterministicCommandExecutionResult.executed(
                                snapshot(existing),
                                null,
                                details(command, id, "", "delete")
                        )));
    }

    private IntegrationDto withField(IntegrationDto dto, String field, String value) {
        String name = dto.name();
        String type = dto.type();
        String baseUrl = dto.baseUrl();
        String description = dto.description();
        String authMethod = dto.authMethod();
        String username = dto.username();
        String token = dto.token();
        String syncFrequency = dto.syncFrequency();
        Integer maxArtifacts = dto.maxArtifacts();
        LocalDate syncStartDate = dto.syncStartDate();
        String customParams = dto.customParams();
        String accessRoles = dto.accessRoles();

        switch (field) {
            case IntegrationCommandFields.NAME -> name = requireText(value, field);
            case IntegrationCommandFields.TYPE -> type = enumName(IntegrationConfig.IntegrationType.class, value, field);
            case IntegrationCommandFields.BASE_URL -> baseUrl = requireText(value, field);
            case IntegrationCommandFields.DESCRIPTION -> description = value == null ? "" : value.trim();
            case IntegrationCommandFields.AUTH_METHOD -> authMethod = enumName(IntegrationConfig.AuthMethod.class, value, field);
            case IntegrationCommandFields.USERNAME -> username = requireText(value, field);
            case IntegrationCommandFields.TOKEN -> token = requireText(value, field);
            case IntegrationCommandFields.SYNC_FREQUENCY -> syncFrequency = requireText(value, field);
            case IntegrationCommandFields.MAX_ARTIFACTS -> maxArtifacts = integerValue(value, field);
            case IntegrationCommandFields.SYNC_START_DATE -> syncStartDate = dateValue(value, field);
            case IntegrationCommandFields.CUSTOM_PARAMS -> customParams = requireText(value, field);
            case IntegrationCommandFields.ACCESS_ROLES -> accessRoles = requireText(value, field);
            default -> throw new IllegalArgumentException("Unsupported integration field: " + field + ".");
        }

        return new IntegrationDto(
                dto.id(),
                name,
                type,
                baseUrl,
                description,
                authMethod,
                username,
                token,
                syncFrequency,
                maxArtifacts,
                syncStartDate,
                customParams,
                accessRoles,
                dto.preserveToken(),
                dto.isActive()
        );
    }

    private Object fieldValue(IntegrationDto dto, String field) {
        return switch (field) {
            case IntegrationCommandFields.NAME -> dto.name();
            case IntegrationCommandFields.TYPE -> dto.type();
            case IntegrationCommandFields.BASE_URL -> dto.baseUrl();
            case IntegrationCommandFields.DESCRIPTION -> dto.description();
            case IntegrationCommandFields.AUTH_METHOD -> dto.authMethod();
            case IntegrationCommandFields.USERNAME -> dto.username();
            case IntegrationCommandFields.TOKEN -> dto.token();
            case IntegrationCommandFields.SYNC_FREQUENCY -> dto.syncFrequency();
            case IntegrationCommandFields.MAX_ARTIFACTS -> dto.maxArtifacts();
            case IntegrationCommandFields.SYNC_START_DATE -> dto.syncStartDate();
            case IntegrationCommandFields.CUSTOM_PARAMS -> dto.customParams();
            case IntegrationCommandFields.ACCESS_ROLES -> dto.accessRoles();
            default -> null;
        };
    }

    private Map<String, Object> details(
            DeterministicCommandExtraction command,
            UUID id,
            String field,
            String action
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("domain", command.domain().name());
        details.put("intent", command.intent().name());
        details.put("targetType", command.targetType());
        details.put("integrationId", id.toString());
        details.put("action", action);
        if (MultilingualCommandText.hasText(field)) {
            details.put("field", field);
        }
        return Map.copyOf(details);
    }

    private Map<String, Object> snapshot(IntegrationDto dto) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("id", dto.id().toString());
        putIfPresent(snapshot, "name", dto.name());
        putIfPresent(snapshot, "type", dto.type());
        putIfPresent(snapshot, "baseUrl", dto.baseUrl());
        snapshot.put("active", dto.isActive());
        return Map.copyOf(snapshot);
    }

    private void validateValue(String field, String value) {
        switch (field) {
            case IntegrationCommandFields.TYPE -> enumName(IntegrationConfig.IntegrationType.class, value, field);
            case IntegrationCommandFields.AUTH_METHOD -> enumName(IntegrationConfig.AuthMethod.class, value, field);
            case IntegrationCommandFields.MAX_ARTIFACTS -> integerValue(value, field);
            case IntegrationCommandFields.SYNC_START_DATE -> dateValue(value, field);
            default -> requireText(value, field);
        }
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private UUID parseId(String value) {
        if (!MultilingualCommandText.hasText(value)) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String requireText(String value, String field) {
        String cleaned = MultilingualCommandText.stripOuterQuotes(MultilingualCommandText.stripTrailingPoliteSuffix(value));
        if (!MultilingualCommandText.hasText(cleaned)) {
            throw new IllegalArgumentException(field + " value is required.");
        }
        return cleaned;
    }

    private Integer integerValue(String value, String field) {
        String cleaned = requireText(value, field).replace("_", "");
        try {
            return Integer.parseInt(cleaned);
        } catch (NumberFormatException ignored) {
            throw new IllegalArgumentException(field + " value must be a number.");
        }
    }

    private LocalDate dateValue(String value, String field) {
        String cleaned = requireText(value, field);
        try {
            return LocalDate.parse(cleaned);
        } catch (RuntimeException ignored) {
            throw new IllegalArgumentException(field + " value must be ISO date yyyy-MM-dd.");
        }
    }

    private <T extends Enum<T>> String enumName(Class<T> type, String value, String field) {
        String token = MultilingualCommandText.normalizeEnumToken(requireText(value, field))
                .replace('-', '_')
                .replace(' ', '_')
                .toUpperCase(Locale.ROOT);
        try {
            return Enum.valueOf(type, token).name();
        } catch (IllegalArgumentException ignored) {
            throw new IllegalArgumentException(field + " value is not supported: " + value + ".");
        }
    }
}
