package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.shared.config.SystemSettingsService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SystemSettingsCommandExecutorTest {

    @Test
    void updatesSystemSettingValue() {
        SystemSettingsService settingsService = mock(SystemSettingsService.class);
        SystemSettingsCommandExecutor executor = new SystemSettingsCommandExecutor(settingsService);
        when(settingsService.getAllSettings()).thenReturn(Mono.just(Map.of("app.reranking.enabled", "true")));
        when(settingsService.updateSetting("app.reranking.enabled", "false")).thenReturn(Mono.empty());

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "value",
                        "false"
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo("true");
                    assertThat(result.newValue()).isEqualTo("false");
                    assertThat(result.details()).containsEntry("settingKey", "app.reranking.enabled");
                })
                .verifyComplete();

        verify(settingsService).updateSetting("app.reranking.enabled", "false");
    }

    @Test
    void disablesSystemSettingAsFalseValue() {
        SystemSettingsService settingsService = mock(SystemSettingsService.class);
        SystemSettingsCommandExecutor executor = new SystemSettingsCommandExecutor(settingsService);
        when(settingsService.getAllSettings()).thenReturn(Mono.just(Map.of("app.reranking.enabled", "true")));
        when(settingsService.updateSetting("app.reranking.enabled", "false")).thenReturn(Mono.empty());

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.DISABLE,
                        "",
                        ""
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo("true");
                    assertThat(result.newValue()).isEqualTo("false");
                })
                .verifyComplete();

        verify(settingsService).updateSetting("app.reranking.enabled", "false");
    }

    @Test
    void rejectsUpdateWithoutValue() {
        SystemSettingsCommandExecutor executor = new SystemSettingsCommandExecutor(mock(SystemSettingsService.class));

        DeterministicCommandValidationResult result = executor.validate(new DeterministicCommandExecutionRequest(command(
                DeterministicCommandIntent.UPDATE_FIELD,
                "value",
                ""
        )));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("System setting value is required");
    }

    private DeterministicCommandExtraction command(
            DeterministicCommandIntent intent,
            String field,
            String value
    ) {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.SETTINGS,
                intent,
                "systemSettings",
                "app.reranking.enabled",
                field,
                value,
                DeterministicCommandRisk.HIGH,
                true,
                0.92d,
                "test",
                "test command",
                Map.of()
        );
    }
}
