package com.svedentsov.qa.audit.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Opt-in one-shot command: --app.audit.reconciliation.run-on-startup=true. */
@Component
@ConditionalOnProperty(
        prefix = "app.audit.reconciliation",
        name = "run-on-startup",
        havingValue = "true"
)
public class AuditReconciliationCommand implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AuditReconciliationCommand.class);

    private final AuditReconciliationService reconciliationService;
    private final Duration timeout;

    public AuditReconciliationCommand(
            AuditReconciliationService reconciliationService,
            @Value("${app.audit.reconciliation.timeout:PT30S}") Duration timeout
    ) {
        this.reconciliationService = reconciliationService;
        this.timeout = timeout;
    }

    @Override
    public void run(ApplicationArguments args) {
        AuditReconciliationReport report = reconciliationService.reconcile().block(timeout);
        if (report == null) {
            throw new IllegalStateException("Audit reconciliation returned no report");
        }
        log.info(
                "Audit reconciliation: healthy={}, total={}, integrityMismatches={}, "
                        + "missingPublished={}, claimable={}, processing={}, quarantined={}, "
                        + "missingRetentionCompletionEvents={}, runtimeProbeAvailable={}, "
                        + "runtimeBreadthComplete={}, "
                        + "runtimeInstrumentedEventTypes={}, runtimeCatalogEventTypes={}, "
                        + "runtimeExpected={}, runtimeActual={}, runtimeMissing={}, "
                        + "runtimeDuplicates={}, runtimeTypeMismatches={}, runtimeIntegrityMismatches={}",
                report.healthy(), report.totalEvents(), report.integrityMismatches(),
                report.publishedOutboxWithoutEvent(), report.claimableOutbox(),
                report.processingOutbox(), report.quarantinedOutbox(),
                report.missingRetentionCompletionEvents(),
                report.runtimeCompleteness().probeAvailable(),
                report.runtimeCompleteness().breadthComplete(),
                report.runtimeCompleteness().instrumentedEventTypes(),
                report.runtimeCompleteness().catalogEventTypes(),
                report.runtimeCompleteness().expectedEvents(),
                report.runtimeCompleteness().actualEvents(),
                report.runtimeCompleteness().missingEvents(),
                report.runtimeCompleteness().duplicateEvents(),
                report.runtimeCompleteness().eventTypeMismatches(),
                report.runtimeCompleteness().integrityMismatches()
        );
        if (!report.healthy()) {
            throw new IllegalStateException("Audit reconciliation detected integrity or delivery violations");
        }
    }
}
