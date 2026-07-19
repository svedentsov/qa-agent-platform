package com.svedentsov.qa.audit.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditRolloutSafetyValidatorTest {

    @Test
    void productDefaultEnablesAdminPreviewReadUiButKeepsExportAndCommandsDisabled() {
        AuditRolloutSafetyValidator validator = validator(
                "ADMIN_PREVIEW", true, true, false, false,
                false, false, false, "PRODUCT-DEFAULT-AUDIT-UI"
        );

        validator.validate();

        assertThat(validator.phase()).isEqualTo(AuditRolloutSafetyValidator.Phase.ADMIN_PREVIEW);
        assertThat(validator.uiEnabled()).isTrue();
        assertThat(validator.exportEnabled()).isFalse();
    }

    @Test
    void uiRequiresAllowedPhaseTechnicalGateAndChangeReference() {
        assertThatThrownBy(() -> validator(
                "DARK_LAUNCH", true, true, false, false,
                false, false, false, "CHG-100"
        ).validate()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ADMIN_PREVIEW or PRODUCTION");
        assertThatThrownBy(() -> validator(
                "ADMIN_PREVIEW", true, false, false, false,
                false, false, false, "CHG-100"
        ).validate()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("read gate");
        assertThatThrownBy(() -> validator(
                "ADMIN_PREVIEW", true, true, false, false,
                false, false, false, ""
        ).validate()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("change reference");

        validator(
                "ADMIN_PREVIEW", true, true, false, false,
                false, false, false, "CHG-AUDIT-100"
        ).validate();
    }

    @Test
    void exportRequiresProductionConditionalGateAndChangeReference() {
        assertThatThrownBy(() -> validator(
                "ADMIN_PREVIEW", false, true, true, true,
                false, false, false, "CHG-EXPORT-1"
        ).validate()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PRODUCTION");
        assertThatThrownBy(() -> validator(
                "PRODUCTION", false, true, true, false,
                false, false, false, "CHG-EXPORT-1"
        ).validate()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("conditional export gate");

        validator(
                "PRODUCTION", false, true, true, true,
                false, false, false, "CHG-EXPORT-1"
        ).validate();
    }

    @Test
    void oneShotCommandsRequireExclusiveMaintenanceProcess() {
        assertThatThrownBy(() -> validator(
                "PRODUCTION", false, true, false, false,
                true, false, false, "CHG-RETENTION-1"
        ).validate()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MAINTENANCE");
        assertThatThrownBy(() -> validator(
                "MAINTENANCE", false, false, false, false,
                true, true, false, "CHG-MAINTENANCE-1"
        ).validate()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Only one");

        validator(
                "MAINTENANCE", false, false, false, false,
                true, false, false, "CHG-RETENTION-1"
        ).validate();
    }

    @Test
    void rollbackRejectsAnyUserFacingOrMutatingControl() {
        assertThatThrownBy(() -> validator(
                "ROLLBACK", false, false, true, true,
                false, false, false, "CHG-ROLLBACK-1"
        ).validate()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PRODUCTION");
        assertThatThrownBy(() -> validator(
                "unknown", false, false, false, false,
                false, false, false, ""
        )).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unknown rollout phase");
    }

    @Test
    void backfillIsExclusiveMaintenanceWhileReadOnlyReconciliationCanRunSeparately() {
        fullValidator(
                "MAINTENANCE", false, false, false, false,
                false, false, false, true, false,
                true, true, true, true, true, true, "CHG-BACKFILL-1"
        ).validate();

        fullValidator(
                "DARK_LAUNCH", false, false, false, false,
                false, false, false, false, true,
                true, true, true, true, true, true, ""
        ).validate();

        assertThatThrownBy(() -> fullValidator(
                "MAINTENANCE", false, false, false, false,
                false, false, false, true, true,
                true, true, true, true, true, true, "CHG-BACKFILL-2"
        ).validate()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not concurrently");
    }

    @Test
    void rollbackRequiresAllProjectorsOff() {
        assertThatThrownBy(() -> fullValidator(
                "ROLLBACK", false, false, false, false,
                false, false, false, false, false,
                true, false, false, false, false, false, ""
        ).validate()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("every projector");

        fullValidator(
                "ROLLBACK", false, false, false, false,
                false, false, false, false, false,
                false, false, false, false, false, false, "CHG-ROLLBACK-1"
        ).validate();

        assertThatThrownBy(() -> fullValidator(
                "ROLLBACK", false, false, false, false,
                false, false, false, false, false,
                false, false, false, false, false, false, ""
        ).validate()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("change reference");
    }

    @Test
    void rollbackRejectsEnabledAssistantTurnProjector() {
        assertThatThrownBy(() -> new AuditRolloutSafetyValidator(
                "ROLLBACK", false, false, false, false,
                false, false, false, false, false,
                false, false, false, false, false,
                true, "CHG-ROLLBACK-ASSISTANT"
        ).validate()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("every projector");

        new AuditRolloutSafetyValidator(
                "ROLLBACK", false, false, false, false,
                false, false, false, false, false,
                false, false, false, false, false,
                false, "CHG-ROLLBACK-ASSISTANT"
        ).validate();
    }

    private static AuditRolloutSafetyValidator validator(
            String phase,
            boolean uiEnabled,
            boolean readGatePassed,
            boolean exportEnabled,
            boolean exportGatePassed,
            boolean retention,
            boolean replay,
            boolean repair,
            String changeReference
    ) {
        return new AuditRolloutSafetyValidator(
                phase, uiEnabled, readGatePassed, exportEnabled, exportGatePassed,
                retention, replay, repair, changeReference
        );
    }

    private static AuditRolloutSafetyValidator fullValidator(
            String phase,
            boolean uiEnabled,
            boolean readGatePassed,
            boolean exportEnabled,
            boolean exportGatePassed,
            boolean retention,
            boolean replay,
            boolean repair,
            boolean backfill,
            boolean reconciliation,
            boolean outboxProjector,
            boolean agentRuntimeProjector,
            boolean agentOpsProjector,
            boolean legacyAgentProjector,
            boolean scheduleProjector,
            boolean assistantTurnProjector,
            String changeReference
    ) {
        return new AuditRolloutSafetyValidator(
                phase, uiEnabled, readGatePassed, exportEnabled, exportGatePassed,
                retention, replay, repair, backfill, reconciliation,
                outboxProjector, agentRuntimeProjector, agentOpsProjector,
                legacyAgentProjector, scheduleProjector, assistantTurnProjector,
                changeReference
        );
    }
}
