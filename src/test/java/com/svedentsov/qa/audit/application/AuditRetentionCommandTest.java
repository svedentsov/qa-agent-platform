package com.svedentsov.qa.audit.application;

import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class AuditRetentionCommandTest {

    @Test
    void rejectsUnknownModeWithoutCallingService() {
        AuditRetentionService service = mock(AuditRetentionService.class);
        AuditRetentionCommand command = new AuditRetentionCommand(
                service, "delete-all", "SYSTEM_OPERATION", 100, "operator-1",
                Duration.ofHours(1), "", "", 0, "", Duration.ofSeconds(1)
        );

        assertThatThrownBy(() -> command.run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dry-run or purge");
        verifyNoInteractions(service);
    }

    @Test
    void purgeRequiresValidExplicitManifestIdBeforeCallingService() {
        AuditRetentionService service = mock(AuditRetentionService.class);
        AuditRetentionCommand command = new AuditRetentionCommand(
                service, "purge", "", 100, "operator-1", Duration.ofHours(1),
                "not-a-uuid", "a".repeat(64), 1,
                AuditRetentionPurgeRequest.REQUIRED_CONFIRMATION, Duration.ofSeconds(1)
        );

        assertThatThrownBy(() -> command.run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("manifest-id");
        verifyNoInteractions(service);
    }
}
