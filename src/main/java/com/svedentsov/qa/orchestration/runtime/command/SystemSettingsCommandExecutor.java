package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.shared.config.SystemSettingsService;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Описывает вложенный компонент System Settings Command Executor, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class SystemSettingsCommandExecutor implements DeterministicCommandExecutor {

    private static final String VALUE_FIELD = "value";

    private final SystemSettingsService settingsService;

    public SystemSettingsCommandExecutor(SystemSettingsService settingsService) {
        this.settingsService = settingsService;
    }

    @Override
    public boolean supports(DeterministicCommandExtraction command) {
        return command != null
                && command.domain() == DeterministicCommandDomain.SETTINGS
                && "systemSettings".equals(command.targetType())
                && (command.intent() == DeterministicCommandIntent.UPDATE_FIELD
                || command.intent() == DeterministicCommandIntent.ENABLE
                || command.intent() == DeterministicCommandIntent.DISABLE);
    }

    @Override
    public DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        if (!MultilingualCommandText.hasText(command.targetId())) {
            return DeterministicCommandValidationResult.invalid("System setting key is required.");
        }
        if (command.intent() == DeterministicCommandIntent.UPDATE_FIELD) {
            if (MultilingualCommandText.hasText(command.field()) && !VALUE_FIELD.equals(command.field())) {
                return DeterministicCommandValidationResult.invalid("Only system setting value can be updated.");
            }
            if (!MultilingualCommandText.hasText(command.value())) {
                return DeterministicCommandValidationResult.invalid("System setting value is required.");
            }
        }
        return DeterministicCommandValidationResult.ok();
    }

    @Override
    public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        String key = command.targetId();
        String newValue = switch (command.intent()) {
            case UPDATE_FIELD -> command.value();
            case ENABLE -> "true";
            case DISABLE -> "false";
            default -> null;
        };
        if (newValue == null) {
            return Mono.just(DeterministicCommandExecutionResult.unsupported(
                    "Unsupported system settings command: " + command.intent() + "."
            ));
        }
        String cleanedValue = MultilingualCommandText.stripOuterQuotes(
                MultilingualCommandText.stripTrailingPoliteSuffix(newValue)
        );
        return settingsService.getAllSettings()
                .defaultIfEmpty(Map.of())
                .flatMap(settings -> {
                    String oldValue = settings.get(key);
                    return settingsService.updateSetting(key, cleanedValue)
                            .thenReturn(DeterministicCommandExecutionResult.executed(
                                    oldValue,
                                    cleanedValue,
                                    details(command, key)
                            ));
                });
    }

    private Map<String, Object> details(DeterministicCommandExtraction command, String key) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("domain", command.domain().name());
        details.put("intent", command.intent().name());
        details.put("targetType", command.targetType());
        details.put("settingKey", key);
        details.put("field", VALUE_FIELD);
        return Map.copyOf(details);
    }
}
