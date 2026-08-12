package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .MissingContextOutcome;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts
        .ExampleKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts
        .MissingContextDecisions;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts
        .RendererConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts
        .TemplateContent;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts
        .TemplateEvidence;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts
        .TemplateExample;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorTemplateContracts.CONTENT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorTemplateContracts.LEGACY_CONTENT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorTemplateContracts.RENDERER_CONFIGURATION_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorTemplateRendererTest {

    @Test
    void rendersStoredStructureContextAndEvidenceDeterministically() {
        var content = new TemplateContent(
                CONTENT_VERSION,
                "objective-value",
                List.of("applicability-value"),
                List.of("violation-value"),
                List.of("compliant-value"),
                List.of(),
                List.of(),
                List.of("required-context-value"),
                MissingContextOutcome.NOT_APPLICABLE,
                List.of(new TemplateExample(
                        ExampleKind.VIOLATION,
                        "title-value",
                        "description-value",
                        Map.of(
                                "referenceVersion", "editorial-v7",
                                "referenceEntry", "entry-value"
                        ),
                        EvaluatorOutcome.VIOLATION,
                        List.of(EvaluatorReasonCode
                                .RULE_VIOLATION_OBSERVED),
                        List.of(new TemplateEvidence(
                                SemanticContentField.TITLE,
                                "evidence-value"
                        ))
                )),
                rendererConfiguration()
        );

        String rendered = new PushEvaluatorTemplateRenderer().render(
                "QUALITY_TERM_EXPLANATION",
                content
        );

        assertThat(rendered).contains(
                "QUALITY_TERM_EXPLANATION",
                "objective-value",
                "referenceEntry=entry-value",
                "referenceVersion=editorial-v7",
                "RULE_VIOLATION_OBSERVED",
                "title=evidence-value"
        );
    }

    @Test
    void rendersOnlyStoredStructureAndRejectsLegacyContent() {
        RendererConfiguration base = rendererConfiguration();
        RendererConfiguration configured = new RendererConfiguration(
                base.configurationVersion(),
                "BEGIN {{evaluatorCode}}\n{{objective}}\n"
                        + "{{applicability}}\n{{violationCriteria}}\n"
                        + "{{compliantCriteria}}\n{{exclusions}}\n"
                        + "{{exceptions}}\n{{requiredContext}}\n"
                        + "{{missingContextDecision}}\n{{examples}}\nEND",
                base.listItemTemplate(),
                base.emptyListText(),
                base.exampleTemplate(),
                base.contextEntryTemplate(),
                base.evidenceTemplate(),
                base.missingContextDecisions()
        );

        assertThat(new PushEvaluatorTemplateRenderer().render(
                "QUALITY_VISIBLE_CONFIGURATION",
                content(CONTENT_VERSION, configured)
        )).startsWith("BEGIN QUALITY_VISIBLE_CONFIGURATION")
                .endsWith("END")
                .doesNotContain("built-in");

        assertThatThrownBy(() -> new PushEvaluatorTemplateRenderer().render(
                "QUALITY_VISIBLE_CONFIGURATION",
                content(LEGACY_CONTENT_VERSION, null)
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no stored renderer configuration");
    }

    @Test
    void rejectsMissingOrUnknownPlaceholders() {
        RendererConfiguration base = rendererConfiguration();
        assertThatThrownBy(() -> new RendererConfiguration(
                base.configurationVersion(),
                "{{evaluatorCode}} {{objective}} {{unknown}}",
                base.listItemTemplate(),
                base.emptyListText(),
                base.exampleTemplate(),
                base.contextEntryTemplate(),
                base.evidenceTemplate(),
                base.missingContextDecisions()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("documented placeholders");
    }

    private static TemplateContent content(
            String contentVersion,
            RendererConfiguration configuration
    ) {
        return new TemplateContent(
                contentVersion,
                "objective-value",
                List.of(),
                List.of("violation-value"),
                List.of("compliant-value"),
                List.of(),
                List.of(),
                List.of(),
                MissingContextOutcome.NO_CONTEXT_REQUIRED,
                List.of(),
                configuration
        );
    }

    private static RendererConfiguration rendererConfiguration() {
        return new RendererConfiguration(
                RENDERER_CONFIGURATION_VERSION,
                "{{evaluatorCode}}\n{{objective}}\n{{applicability}}\n"
                        + "{{violationCriteria}}\n{{compliantCriteria}}\n"
                        + "{{exclusions}}\n{{exceptions}}\n"
                        + "{{requiredContext}}\n{{missingContextDecision}}\n"
                        + "{{examples}}",
                "[{{item}}]",
                "<empty>",
                "{{kind}}|{{title}}|{{description}}|{{context}}|"
                        + "{{expectedOutcome}}|{{reasonCodes}}|{{evidence}}",
                "{{key}}={{value}}",
                "{{field}}={{exactExcerpt}}",
                new MissingContextDecisions(
                        "NO_CONTEXT_REQUIRED",
                        "NOT_APPLICABLE",
                        "REVIEW",
                        "REVIEW_FACT_CHECK",
                        "DEFERRED"
                )
        );
    }
}
