package com.svedentsov.qa.audit.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Fail-closed validation for reversible Audit rollout controls. It prevents an accidental
 * environment toggle from enabling read UI, export, or a mutating operator command in the wrong phase.
 * Read-only reconciliation is the explicit exception: it may run alone in normal phases, but never
 * concurrently with retention, replay, repair or IAM backfill.
 * This is a technical guard and is not a substitute for Product/Security/Privacy/Ops sign-off.
 */
@Component
public final class AuditRolloutSafetyValidator implements InitializingBean {

    private static final Pattern CHANGE_REFERENCE = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_.:/-]{2,119}$");

    private final Phase phase;
    private final boolean uiEnabled;
    private final boolean readGatePassed;
    private final boolean exportEnabled;
    private final boolean exportGatePassed;
    private final boolean retentionCommandEnabled;
    private final boolean replayCommandEnabled;
    private final boolean repairCommandEnabled;
    private final boolean backfillCommandEnabled;
    private final boolean reconciliationCommandEnabled;
    private final boolean outboxProjectorEnabled;
    private final boolean agentRuntimeProjectorEnabled;
    private final boolean agentOpsProjectorEnabled;
    private final boolean legacyAgentProjectorEnabled;
    private final boolean scheduleProjectorEnabled;
    private final boolean assistantTurnProjectorEnabled;
    private final String changeReference;

    @Autowired
    public AuditRolloutSafetyValidator(
            @Value("${app.audit.rollout.phase:ADMIN_PREVIEW}") String phase,
            @Value("${app.audit.ui.enabled:true}") boolean uiEnabled,
            @Value("${app.audit.rollout.read-gate-passed:true}")
            boolean readGatePassed,
            @Value("${app.audit.export.enabled:false}") boolean exportEnabled,
            @Value("${app.audit.rollout.export-gate-passed:false}")
            boolean exportGatePassed,
            @Value("${app.audit.retention.run-on-startup:false}")
            boolean retentionCommandEnabled,
            @Value("${app.audit.outbox.replay.run-on-startup:false}")
            boolean replayCommandEnabled,
            @Value("${app.audit.repair.run-on-startup:false}")
            boolean repairCommandEnabled,
            @Value("${app.audit.iam-backfill.run-on-startup:false}")
            boolean backfillCommandEnabled,
            @Value("${app.audit.reconciliation.run-on-startup:false}")
            boolean reconciliationCommandEnabled,
            @Value("${app.audit.outbox.projector-enabled:true}")
            boolean outboxProjectorEnabled,
            @Value("${app.audit.agent-runtime.projector-enabled:true}")
            boolean agentRuntimeProjectorEnabled,
            @Value("${app.audit.agentops-legacy.projector-enabled:true}")
            boolean agentOpsProjectorEnabled,
            @Value("${app.audit.legacy-agent-history.projector-enabled:true}")
            boolean legacyAgentProjectorEnabled,
            @Value("${app.audit.schedule.projector-enabled:true}")
            boolean scheduleProjectorEnabled,
            @Value("${app.audit.assistant-turn.projector-enabled:true}")
            boolean assistantTurnProjectorEnabled,
            @Value("${app.audit.rollout.change-reference:PRODUCT-DEFAULT-AUDIT-UI}")
            String changeReference
    ) {
        this.phase = Phase.parse(phase);
        this.uiEnabled = uiEnabled;
        this.readGatePassed = readGatePassed;
        this.exportEnabled = exportEnabled;
        this.exportGatePassed = exportGatePassed;
        this.retentionCommandEnabled = retentionCommandEnabled;
        this.replayCommandEnabled = replayCommandEnabled;
        this.repairCommandEnabled = repairCommandEnabled;
        this.backfillCommandEnabled = backfillCommandEnabled;
        this.reconciliationCommandEnabled = reconciliationCommandEnabled;
        this.outboxProjectorEnabled = outboxProjectorEnabled;
        this.agentRuntimeProjectorEnabled = agentRuntimeProjectorEnabled;
        this.agentOpsProjectorEnabled = agentOpsProjectorEnabled;
        this.legacyAgentProjectorEnabled = legacyAgentProjectorEnabled;
        this.scheduleProjectorEnabled = scheduleProjectorEnabled;
        this.assistantTurnProjectorEnabled = assistantTurnProjectorEnabled;
        this.changeReference = changeReference == null ? "" : changeReference.trim();
    }

    public AuditRolloutSafetyValidator(
            String phase,
            boolean uiEnabled,
            boolean readGatePassed,
            boolean exportEnabled,
            boolean exportGatePassed,
            boolean retentionCommandEnabled,
            boolean replayCommandEnabled,
            boolean repairCommandEnabled,
            String changeReference
    ) {
        this(
                phase, uiEnabled, readGatePassed, exportEnabled, exportGatePassed,
                retentionCommandEnabled, replayCommandEnabled, repairCommandEnabled,
                false, false, true, true, true, true, true, true, changeReference
        );
    }

    public AuditRolloutSafetyValidator(
            String phase,
            boolean uiEnabled,
            boolean readGatePassed,
            boolean exportEnabled,
            boolean exportGatePassed,
            boolean retentionCommandEnabled,
            boolean replayCommandEnabled,
            boolean repairCommandEnabled,
            boolean backfillCommandEnabled,
            boolean reconciliationCommandEnabled,
            boolean outboxProjectorEnabled,
            boolean agentRuntimeProjectorEnabled,
            boolean agentOpsProjectorEnabled,
            boolean legacyAgentProjectorEnabled,
            boolean scheduleProjectorEnabled,
            String changeReference
    ) {
        this(
                phase, uiEnabled, readGatePassed, exportEnabled, exportGatePassed,
                retentionCommandEnabled, replayCommandEnabled, repairCommandEnabled,
                backfillCommandEnabled, reconciliationCommandEnabled,
                outboxProjectorEnabled, agentRuntimeProjectorEnabled, agentOpsProjectorEnabled,
                legacyAgentProjectorEnabled, scheduleProjectorEnabled, true, changeReference
        );
    }

    @Override
    public void afterPropertiesSet() {
        validate();
    }

    public void validate() {
        if (uiEnabled && phase != Phase.ADMIN_PREVIEW && phase != Phase.PRODUCTION) {
            throw invalid("Audit UI can be enabled only in ADMIN_PREVIEW or PRODUCTION phase");
        }
        if (uiEnabled && !readGatePassed) {
            throw invalid("Audit UI requires the technical read gate marker");
        }
        if (exportEnabled && phase != Phase.PRODUCTION) {
            throw invalid("Audit export can be enabled only in PRODUCTION phase");
        }
        if (exportEnabled && !exportGatePassed) {
            throw invalid("Audit export requires the conditional export gate marker");
        }

        int commands = (retentionCommandEnabled ? 1 : 0)
                + (replayCommandEnabled ? 1 : 0)
                + (repairCommandEnabled ? 1 : 0)
                + (backfillCommandEnabled ? 1 : 0);
        if (commands > 1) {
            throw invalid("Only one Audit maintenance command may run in a process");
        }
        if (commands > 0 && phase != Phase.MAINTENANCE) {
            throw invalid("Audit operator commands require MAINTENANCE phase");
        }
        if (commands > 0 && reconciliationCommandEnabled) {
            throw invalid("Audit reconciliation must run before or after, not concurrently with a mutating command");
        }
        if (phase == Phase.MAINTENANCE && (uiEnabled || exportEnabled)) {
            throw invalid("Audit UI and export must remain disabled in MAINTENANCE phase");
        }
        if (phase == Phase.ROLLBACK && (uiEnabled || exportEnabled || commands > 0)) {
            throw invalid("Audit rollback process must keep UI, export and maintenance commands disabled");
        }
        if (phase == Phase.ROLLBACK && (
                outboxProjectorEnabled || agentRuntimeProjectorEnabled || agentOpsProjectorEnabled
                        || legacyAgentProjectorEnabled || scheduleProjectorEnabled
                        || assistantTurnProjectorEnabled
        )) {
            throw invalid("Audit rollback requires every projector flag to be disabled");
        }
        if ((uiEnabled || exportEnabled || commands > 0 || phase == Phase.ROLLBACK)
                && !CHANGE_REFERENCE.matcher(changeReference).matches()) {
            throw invalid("Elevated Audit rollout controls require a bounded change reference");
        }
    }

    public Phase phase() {
        return phase;
    }

    public boolean uiEnabled() {
        return uiEnabled;
    }

    public boolean exportEnabled() {
        return exportEnabled;
    }

    private static IllegalStateException invalid(String message) {
        return new IllegalStateException("Unsafe Audit rollout configuration: " + message);
    }

    public enum Phase {
        DARK_LAUNCH,
        ADMIN_PREVIEW,
        PRODUCTION,
        MAINTENANCE,
        ROLLBACK;

        static Phase parse(String value) {
            try {
                return Phase.valueOf(value == null ? "" : value.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw invalid("unknown rollout phase");
            }
        }
    }
}
