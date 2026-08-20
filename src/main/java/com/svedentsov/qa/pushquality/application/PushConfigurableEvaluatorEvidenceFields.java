package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

/**
 * Exact bridge between evaluator-declared prompt inputs and source fields
 * that may be quoted as model evidence.
 */
final class PushConfigurableEvaluatorEvidenceFields {

    private PushConfigurableEvaluatorEvidenceFields() {
    }

    static List<SemanticContentField> declared(
        RuntimeConfiguration configuration
    ) {
        RuntimeConfiguration required = Objects.requireNonNull(
            configuration,
            "configuration"
        );
        EnumSet<SemanticContentField> fields = EnumSet.noneOf(
            SemanticContentField.class
        );
        required.inputs().forEach(input -> {
            SemanticContentField field = from(input.source());
            if (field != null) {
                fields.add(field);
            }
        });
        return List.copyOf(fields);
    }

    static List<SemanticContentField> requireDeclared(
        RuntimeConfiguration configuration
    ) {
        List<SemanticContentField> fields = declared(configuration);
        if (fields.isEmpty()) {
            throw new IllegalArgumentException(
                "Numeric evaluator must declare at least one evidence-capable content input"
            );
        }
        return fields;
    }

    static String source(
        SemanticContentItem item,
        SemanticContentField field
    ) {
        SemanticContentItem requiredItem = Objects.requireNonNull(
            item,
            "item"
        );
        return switch (Objects.requireNonNull(field, "field")) {
            case TITLE -> requiredItem.title();
            case DESCRIPTION -> requiredItem.description();
            case INSIGHT_TITLE -> requiredItem.insightTitle();
            case INSIGHT_DESCRIPTION -> requiredItem.insightDescription();
        };
    }

    static SemanticContentField pairedField(SemanticContentField field) {
        return switch (Objects.requireNonNull(field, "field")) {
            case TITLE -> SemanticContentField.DESCRIPTION;
            case DESCRIPTION -> SemanticContentField.TITLE;
            case INSIGHT_TITLE -> SemanticContentField.INSIGHT_DESCRIPTION;
            case INSIGHT_DESCRIPTION -> SemanticContentField.INSIGHT_TITLE;
        };
    }

    private static SemanticContentField from(InputSource source) {
        return switch (Objects.requireNonNull(source, "source")) {
            case TITLE -> SemanticContentField.TITLE;
            case DESCRIPTION -> SemanticContentField.DESCRIPTION;
            case INSIGHT_TITLE -> SemanticContentField.INSIGHT_TITLE;
            case INSIGHT_DESCRIPTION ->
                SemanticContentField.INSIGHT_DESCRIPTION;
            case CAMPAIGN_CONTEXT, PROJECT_REFERENCE -> null;
        };
    }
}
