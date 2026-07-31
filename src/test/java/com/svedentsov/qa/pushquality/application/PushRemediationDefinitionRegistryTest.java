package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationReason;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationSource;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushRemediationDefinitionRegistryTest {

    private final PushRemediationDefinitionRegistry registry =
            new PushRemediationDefinitionRegistry();

    @Test
    void exposesExactlyApprovedNineActionCodesAndVersion() {
        assertThat(registry.version()).isEqualTo("push-remediation-v1");
        assertThat(registry.actionCodes())
                .containsExactly(RemediationAction.values())
                .hasSize(9);
    }

    @Test
    void rendersTrustedLocalizedTemplatesAndContextStatus() {
        var russian = registry.render(
                finding(
                        "CLAIM",
                        Severity.HIGH,
                        false,
                        "VERIFY_OR_REMOVE_CLAIM",
                        ContentField.TITLE
                ),
                Locale.forLanguageTag("ru")
        );
        var english = registry.render(
                finding(
                        "CLAIM",
                        Severity.HIGH,
                        false,
                        "VERIFY_OR_REMOVE_CLAIM",
                        ContentField.TITLE
                ),
                Locale.ENGLISH
        );

        assertThat(russian.status())
                .isEqualTo(RemediationStatus.NEEDS_CONTEXT);
        assertThat(russian.reasonCode())
                .isEqualTo(RemediationReason.REFERENCE_SOURCE_MISSING);
        assertThat(russian.requiresExternalFact()).isTrue();
        assertThat(russian.targetFields()).containsExactly("title");
        assertThat(russian.guidance())
                .isNotEqualTo(english.guidance())
                .doesNotContain("http", "<", "`");
        assertThat(russian.definitionVersion())
                .isEqualTo("push-remediation-v1");
    }

    @Test
    void unknownOrMissingActionFailsClosedWithoutInventedGuidance() {
        var unknown = registry.render(
                "UNAPPROVED_ACTION",
                List.of("title"),
                RemediationSource.SEMANTIC_TEMPLATE,
                Locale.ENGLISH
        );
        var missing = registry.render(
                finding(
                        "DUPLICATE",
                        Severity.MEDIUM,
                        false,
                        null,
                        ContentField.ROW
                ),
                Locale.ENGLISH
        );

        assertThat(unknown.status())
                .isEqualTo(RemediationStatus.NOT_AVAILABLE);
        assertThat(unknown.reasonCode())
                .isEqualTo(RemediationReason.SAFE_TEMPLATE_UNAVAILABLE);
        assertThat(unknown.guidance()).isNull();
        assertThat(unknown.actionCode()).isNull();
        assertThat(missing.status())
                .isEqualTo(RemediationStatus.NOT_AVAILABLE);
    }

    @Test
    void contractsRejectGeneratedOrLinkedGuidanceAndAutoRewriteFlag() {
        assertThatThrownBy(() -> new com.svedentsov.qa.pushquality.domain
                .PushRemediationContracts.Remediation(
                RemediationStatus.AVAILABLE,
                null,
                RemediationAction.FIX_LANGUAGE_OR_GRAMMAR,
                List.of("title"),
                "Open https://example.test and run this tool",
                List.of(com.svedentsov.qa.pushquality.domain
                        .PushRemediationContracts.RemediationConstraint
                        .DO_NOT_AUTO_APPLY),
                false,
                RemediationSource.RULE_TEMPLATE,
                com.svedentsov.qa.pushquality.domain
                        .PushRemediationContracts
                        .RemediationValidationStatus.VALIDATED,
                "push-remediation-v1"
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new com.svedentsov.qa.pushquality.domain
                .PushRemediationContracts.ImprovementPlan(
                com.svedentsov.qa.pushquality.domain
                        .PushRemediationContracts.ImprovementPlanStatus
                        .NOT_APPLICABLE,
                RemediationReason.NO_ACTION_REQUIRED,
                null,
                List.of(),
                true,
                "push-remediation-v1"
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private static RuleFinding finding(
            String rule,
            Severity severity,
            boolean hardGate,
            String action,
            ContentField field
    ) {
        return new RuleFinding(
                rule,
                "rule-v1",
                severity,
                hardGate,
                false,
                List.of(new RuleEvidence(
                        field,
                        0,
                        1,
                        "a".repeat(64)
                )),
                action,
                Map.of()
        );
    }
}
