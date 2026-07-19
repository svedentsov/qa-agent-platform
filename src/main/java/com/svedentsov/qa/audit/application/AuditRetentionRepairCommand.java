package com.svedentsov.qa.audit.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@ConditionalOnProperty(prefix = "app.audit.repair", name = "run-on-startup", havingValue = "true")
public final class AuditRetentionRepairCommand implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AuditRetentionRepairCommand.class);

    private final AuditRetentionRepairService service;
    private final long expectedMissing;
    private final int hardMax;
    private final String confirmation;
    private final Duration timeout;

    public AuditRetentionRepairCommand(
            AuditRetentionRepairService service,
            @Value("${app.audit.repair.expected-missing:0}") long expectedMissing,
            @Value("${app.audit.repair.hard-max:100}") int hardMax,
            @Value("${app.audit.repair.confirm:}") String confirmation,
            @Value("${app.audit.repair.timeout:PT2M}") Duration timeout
    ) {
        this.service = service;
        this.expectedMissing = expectedMissing;
        this.hardMax = hardMax;
        this.confirmation = confirmation;
        if (timeout == null || timeout.isNegative() || timeout.isZero()
                || timeout.compareTo(Duration.ofMinutes(10)) > 0) {
            throw new IllegalArgumentException("Audit repair timeout must be between 1ms and 10m");
        }
        this.timeout = timeout;
    }

    @Override
    public void run(ApplicationArguments args) {
        AuditRetentionRepairReport report = service.repair(
                expectedMissing, hardMax, confirmation
        ).block(timeout);
        if (report == null || report.remainingMissing() != 0) {
            throw new IllegalStateException("Audit retention receipt repair did not converge");
        }
        log.info(
                "Audit retention receipt repair completed: expectedMissing={}, repaired={}, remaining={}",
                report.expectedMissing(), report.repaired(), report.remainingMissing()
        );
    }
}
