package com.svedentsov.qa.audit.application;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRepository;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AuditOutboxReplayCommandTest {

    @Test
    void requiresExactConfirmationBeforeReplay() {
        AuditOutboxRepository repository = mock(AuditOutboxRepository.class);
        AuditOutboxReplayCommand command = new AuditOutboxReplayCommand(
                repository, UUID.randomUUID().toString(), "operator-1", "yes",
                Duration.ofSeconds(1)
        );

        assertThatThrownBy(() -> command.run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("confirmation");
        verifyNoInteractions(repository);
    }

    @Test
    void failsClosedWhenExactRowIsNotQuarantined() {
        AuditOutboxRepository repository = mock(AuditOutboxRepository.class);
        UUID outboxId = UUID.randomUUID();
        when(repository.replayQuarantined(outboxId, "operator-1")).thenReturn(Mono.just(false));
        AuditOutboxReplayCommand command = new AuditOutboxReplayCommand(
                repository, outboxId.toString(), "operator-1",
                AuditOutboxReplayCommand.REQUIRED_CONFIRMATION, Duration.ofSeconds(1)
        );

        assertThatThrownBy(() -> command.run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not quarantined");
        verify(repository).replayQuarantined(outboxId, "operator-1");
    }

    @Test
    void successfulReplayDoesNotWriteRestrictedCoordinatesToApplicationLog() {
        AuditOutboxRepository repository = mock(AuditOutboxRepository.class);
        UUID outboxId = UUID.randomUUID();
        String operatorId = "restricted-operator-coordinate";
        when(repository.replayQuarantined(outboxId, operatorId)).thenReturn(Mono.just(true));
        AuditOutboxReplayCommand command = new AuditOutboxReplayCommand(
                repository, outboxId.toString(), operatorId,
                AuditOutboxReplayCommand.REQUIRED_CONFIRMATION, Duration.ofSeconds(1)
        );
        Logger logger = (Logger) LoggerFactory.getLogger(AuditOutboxReplayCommand.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            command.run(mock(ApplicationArguments.class));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }

        assertThat(appender.list)
                .extracting(ILoggingEvent::getFormattedMessage)
                .allSatisfy(message -> assertThat(message)
                        .doesNotContain(outboxId.toString(), operatorId));
        verify(repository).replayQuarantined(outboxId, operatorId);
    }
}
