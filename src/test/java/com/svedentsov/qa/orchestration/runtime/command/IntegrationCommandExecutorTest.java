package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.integrations.api.dto.IntegrationDto;
import com.svedentsov.qa.integrations.service.IntegrationService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IntegrationCommandExecutorTest {

    private static final UUID INTEGRATION_ID = UUID.fromString("4f8f0c5b-0d1e-4a5e-9bd2-1fb40f4c0c1a");

    @Test
    void updatesSingleFieldWithoutDroppingExistingDtoValues() {
        IntegrationService integrationService = mock(IntegrationService.class);
        IntegrationCommandExecutor executor = new IntegrationCommandExecutor(integrationService);
        IntegrationDto existing = integration("Jira", "https://old.example.test", "********");
        IntegrationDto updated = integration("Jira", "https://new.example.test", "********");

        when(integrationService.getById(INTEGRATION_ID)).thenReturn(Mono.just(existing));
        when(integrationService.createOrUpdate(any(IntegrationDto.class))).thenReturn(Mono.just(updated));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "base url",
                        "https://new.example.test"
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo("https://old.example.test");
                    assertThat(result.newValue()).isEqualTo("https://new.example.test");
                    assertThat(result.details()).containsEntry("field", "baseUrl");
                })
                .verifyComplete();

        ArgumentCaptor<IntegrationDto> dtoCaptor = ArgumentCaptor.forClass(IntegrationDto.class);
        verify(integrationService).createOrUpdate(dtoCaptor.capture());
        assertThat(dtoCaptor.getValue().id()).isEqualTo(INTEGRATION_ID);
        assertThat(dtoCaptor.getValue().baseUrl()).isEqualTo("https://new.example.test");
        assertThat(dtoCaptor.getValue().name()).isEqualTo("Jira");
        assertThat(dtoCaptor.getValue().token()).isEqualTo("********");
        assertThat(dtoCaptor.getValue().customParams()).isEqualTo("{\"spaceKey\":\"QA\"}");
    }

    @Test
    void deletesIntegrationThroughServiceAfterReadingSnapshot() {
        IntegrationService integrationService = mock(IntegrationService.class);
        IntegrationCommandExecutor executor = new IntegrationCommandExecutor(integrationService);
        IntegrationDto existing = integration("Jira", "https://jira.example.test", "********");

        when(integrationService.getById(INTEGRATION_ID)).thenReturn(Mono.just(existing));
        when(integrationService.delete(INTEGRATION_ID)).thenReturn(Mono.empty());

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.DELETE,
                        "",
                        ""
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isInstanceOf(Map.class);
                    assertThat(result.newValue()).isNull();
                    assertThat(result.details()).containsEntry("action", "delete");
                })
                .verifyComplete();

        verify(integrationService).delete(INTEGRATION_ID);
    }

    @Test
    void rejectsInvalidEnumValueBeforeExecution() {
        IntegrationCommandExecutor executor = new IntegrationCommandExecutor(mock(IntegrationService.class));

        DeterministicCommandValidationResult result = executor.validate(new DeterministicCommandExecutionRequest(command(
                DeterministicCommandIntent.UPDATE_FIELD,
                "auth method",
                "password"
        )));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("authMethod value is not supported");
    }

    private DeterministicCommandExtraction command(
            DeterministicCommandIntent intent,
            String field,
            String value
    ) {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.INTEGRATION,
                intent,
                "integration",
                INTEGRATION_ID.toString(),
                field,
                value,
                DeterministicCommandRisk.HIGH,
                true,
                0.93d,
                "test",
                "test command",
                Map.of()
        );
    }

    private IntegrationDto integration(String name, String baseUrl, String token) {
        return new IntegrationDto(
                INTEGRATION_ID,
                name,
                "JIRA",
                baseUrl,
                "Issue tracker",
                "BEARER",
                "qa-user",
                token,
                "0 0 * * * *",
                500,
                LocalDate.parse("2026-01-01"),
                "{\"spaceKey\":\"QA\"}",
                "QA,ADMIN",
                true,
                true
        );
    }
}
