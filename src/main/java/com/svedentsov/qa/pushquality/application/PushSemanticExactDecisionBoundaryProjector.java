package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorEvidence;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorExample;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Applies immutable reviewer decisions only to an exact complete model input.
 *
 * <p>The provider call still happens and its raw response remains part of the
 * stage-attempt evidence. This projector is a post-call safety boundary: it
 * cannot match a substring or a partial context, and it refuses ambiguous or
 * ungrounded published boundaries.</p>
 */
@Component
public final class PushSemanticExactDecisionBoundaryProjector {

    public static final String VERSION =
        "push-semantic-exact-boundary-projector-v1";

    public PushSemanticTaskOutput project(
        SemanticTaskInput input,
        PushSemanticTaskOutput output
    ) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        if (!(input instanceof ConfigurableEvaluatorTaskInput evaluator)
            || !(output instanceof ConfigurableEvaluatorScoreOutput numeric)) {
            return output;
        }
        Map<String, ConfigurableEvaluatorItem> items = new HashMap<>();
        evaluator.items().forEach(item -> items.put(item.itemRef(), item));
        boolean[] projected = {false};
        List<ConfigurableEvaluatorScoreResult> results = numeric.results()
            .stream()
            .map(result -> project(
                evaluator,
                items.get(result.itemRef()),
                result,
                projected
            ))
            .toList();
        if (!projected[0]) {
            return output;
        }
        return new ConfigurableEvaluatorScoreOutput(
            numeric.schemaVersion(),
            numeric.evaluatorGroup(),
            numeric.evaluatorVersion(),
            results
        );
    }

    private static ConfigurableEvaluatorScoreResult project(
        ConfigurableEvaluatorTaskInput input,
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result,
        boolean[] projected
    ) {
        if (item == null
            || !item.contentHash().equals(result.contentHash())
            || !item.ruleCode().equals(result.ruleCode())
            || item.exactDecisionBoundaries().isEmpty()) {
            return result;
        }
        List<GlobalEvaluatorExample> matches = item.exactDecisionBoundaries()
            .stream()
            .filter(boundary -> exactInputMatches(input, item, boundary))
            .toList();
        if (matches.isEmpty()) {
            return result;
        }
        if (matches.size() != 1) {
            throw new InvalidExactDecisionBoundaryException(
                "CONFIGURABLE_EVALUATOR_EXACT_BOUNDARY_AMBIGUOUS"
            );
        }
        GlobalEvaluatorExample boundary = matches.getFirst();
        projected[0] = true;
        return new ConfigurableEvaluatorScoreResult(
            result.itemRef(),
            result.contentHash(),
            result.ruleCode(),
            boundary.expectedScore(),
            boundary.expectedReason(),
            evidence(input, item, boundary.expectedEvidence())
        );
    }

    private static boolean exactInputMatches(
        ConfigurableEvaluatorTaskInput input,
        ConfigurableEvaluatorItem item,
        GlobalEvaluatorExample boundary
    ) {
        Set<String> consumedContext = new HashSet<>();
        for (InputVariable variable : input.runtimeConfiguration().inputs()) {
            if (variable.source() == InputSource.PROJECT_REFERENCE) {
                return false;
            }
            String expected;
            if (boundary.context().containsKey(variable.name())) {
                expected = boundary.context().get(variable.name());
                consumedContext.add(variable.name());
            } else {
                expected = switch (variable.source()) {
                    case TITLE, INSIGHT_TITLE -> boundary.title();
                    case DESCRIPTION, INSIGHT_DESCRIPTION ->
                        boundary.description();
                    case CAMPAIGN_CONTEXT, PROJECT_REFERENCE -> null;
                };
            }
            if (expected == null || !expected.equals(
                actual(item.content(), variable.source())
            )) {
                return false;
            }
        }
        return consumedContext.size() == boundary.context().size();
    }

    private static String actual(
        SemanticContentItem content,
        InputSource source
    ) {
        return switch (source) {
            case TITLE -> content.title();
            case DESCRIPTION -> content.description();
            case INSIGHT_TITLE -> content.insightTitle();
            case INSIGHT_DESCRIPTION -> content.insightDescription();
            case CAMPAIGN_CONTEXT -> content.campaignContext();
            case PROJECT_REFERENCE -> null;
        };
    }

    private static List<EvaluatorScoreEvidence> evidence(
        ConfigurableEvaluatorTaskInput input,
        ConfigurableEvaluatorItem item,
        List<GlobalEvaluatorEvidence> values
    ) {
        List<SemanticContentField> declared =
            PushConfigurableEvaluatorEvidenceFields.declared(
                input.runtimeConfiguration()
            );
        return values.stream().map(value -> evidence(
            item,
            declared,
            value
        )).toList();
    }

    private static EvaluatorScoreEvidence evidence(
        ConfigurableEvaluatorItem item,
        List<SemanticContentField> declared,
        GlobalEvaluatorEvidence value
    ) {
        if (!declared.contains(value.field())) {
            throw new InvalidExactDecisionBoundaryException(
                "CONFIGURABLE_EVALUATOR_EXACT_BOUNDARY_FIELD_UNDECLARED"
            );
        }
        String source = PushConfigurableEvaluatorEvidenceFields.source(
            item.content(),
            value.field()
        );
        if (source == null || occurrences(source, value.exactExcerpt()) != 1) {
            throw new InvalidExactDecisionBoundaryException(
                "CONFIGURABLE_EVALUATOR_EXACT_BOUNDARY_EVIDENCE_INVALID"
            );
        }
        return new EvaluatorScoreEvidence(
            value.field(),
            value.exactExcerpt(),
            1
        );
    }

    private static int occurrences(String source, String quote) {
        int count = 0;
        int offset = 0;
        while ((offset = source.indexOf(quote, offset)) >= 0) {
            count++;
            offset += quote.length();
        }
        return count;
    }

    public static final class InvalidExactDecisionBoundaryException
        extends IllegalArgumentException {

        private final String diagnosticCode;

        InvalidExactDecisionBoundaryException(String diagnosticCode) {
            super(diagnosticCode);
            this.diagnosticCode = diagnosticCode;
        }

        String diagnosticCode() {
            return diagnosticCode;
        }
    }
}
