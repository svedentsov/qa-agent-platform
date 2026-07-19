package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AuditOutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

/** Exact, opt-in quarantine replay. It cannot replay a range or edit payload content. */
@Component
@ConditionalOnProperty(prefix = "app.audit.outbox.replay", name = "run-on-startup", havingValue = "true")
public final class AuditOutboxReplayCommand implements ApplicationRunner {

    public static final String REQUIRED_CONFIRMATION = "REPLAY_EXACT_QUARANTINED_EVENT";
    private static final Logger log = LoggerFactory.getLogger(AuditOutboxReplayCommand.class);

    private final AuditOutboxRepository repository;
    private final String outboxId;
    private final String operatorId;
    private final String confirmation;
    private final Duration timeout;

    public AuditOutboxReplayCommand(
            AuditOutboxRepository repository,
            @Value("${app.audit.outbox.replay.outbox-id:}") String outboxId,
            @Value("${app.audit.outbox.replay.operator-id:}") String operatorId,
            @Value("${app.audit.outbox.replay.confirm:}") String confirmation,
            @Value("${app.audit.outbox.replay.timeout:PT30S}") Duration timeout
    ) {
        this.repository = repository;
        this.outboxId = outboxId;
        this.operatorId = operatorId;
        this.confirmation = confirmation;
        if (timeout == null || timeout.isNegative() || timeout.isZero()
                || timeout.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException("Audit replay timeout must be between 1ms and 5m");
        }
        this.timeout = timeout;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!REQUIRED_CONFIRMATION.equals(confirmation)) {
            throw new IllegalArgumentException("Explicit exact quarantine replay confirmation is required");
        }
        UUID parsedId;
        try {
            parsedId = UUID.fromString(outboxId == null ? "" : outboxId.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("A valid quarantined outbox id is required", exception);
        }
        Boolean replayed = repository.replayQuarantined(parsedId, operatorId).block(timeout);
        if (!Boolean.TRUE.equals(replayed)) {
            throw new IllegalStateException("Exact outbox row was absent or is not quarantined");
        }
        // The exact outbox coordinate is a restricted operator input. Keep it out of
        // application logs; the bounded evidence flow binds it through owner-only snapshots.
        log.info("Audit outbox quarantine replay accepted for one exact quarantined row");
    }
}
