package com.svedentsov.qa.audit.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Opt-in one-shot command: --app.audit.iam-backfill.run-on-startup=true. */
@Component
@ConditionalOnProperty(
        prefix = "app.audit.iam-backfill",
        name = "run-on-startup",
        havingValue = "true"
)
public class IamAuditBackfillCommand implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IamAuditBackfillCommand.class);

    private final IamAuditBackfillService service;
    private final IamAuditBackfillProperties properties;
    private final IamAuditBackfillArtifactWriter artifactWriter;

    public IamAuditBackfillCommand(
            IamAuditBackfillService service,
            IamAuditBackfillProperties properties,
            IamAuditBackfillArtifactWriter artifactWriter
    ) {
        this.service = service;
        this.properties = properties;
        this.artifactWriter = artifactWriter;
    }

    @Override
    public void run(ApplicationArguments args) {
        IamAuditBackfillRequest request = properties.request();
        IamAuditBackfillReport report = service.run(request).block(properties.getTimeout());
        if (report == null) {
            throw new IllegalStateException("IAM Audit backfill returned no report");
        }
        artifactWriter.write(
                properties.getReportOutputPath(),
                properties.getCheckpointOutputPath(),
                request,
                report
        );
        log.info(
                "IAM Audit backfill: dryRun={}, exhausted={}, batches={}, scannedRows={}, "
                        + "expectedEvents={}, actualEvents={}, missingEvents={}, coverageKnown={}, "
                        + "coverageComplete={}, eligibleEvents={}, writtenEvents={}, skippedNative={}, "
                        + "skippedBackfill={}, conflicts={}, unmappableRows={}, resumeRequired={}, "
                        + "artifactsPublished=true",
                report.dryRun(), report.exhausted(), report.batches(), report.scannedRows(),
                report.expectedEvents(), report.actualEvents(), report.missingEvents(),
                report.coverageKnown(), report.coverageComplete(),
                report.eligibleEvents(), report.writtenEvents(),
                report.skippedNativeEvents(), report.skippedExistingBackfillEvents(),
                report.conflictingEvents(), report.unmappableRows(), !report.exhausted()
        );
        if (!report.healthy()) {
            throw new IllegalStateException("IAM Audit backfill detected source identity conflicts");
        }
    }
}
