package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.RendererConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorExample;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreAnchor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.LinkedHashMap;

/**
 * Deterministic, family-agnostic rendering of stored visible configuration.
 * This class deliberately contains no business prompt wording.
 */
@Component
public final class PushGlobalEvaluatorRenderer {

    public static final String VERSION = "push-evaluator-template-renderer-v2";
    public String render(String evaluatorCode, GlobalEvaluatorContent content) {
        return render(evaluatorCode, content, null);
    }

    public String render(
        String evaluatorCode,
        GlobalEvaluatorContent content,
        RuntimeConfiguration runtimeConfiguration
    ) {
        String code = com.svedentsov.qa.pushquality.domain
            .PushGlobalEvaluatorContracts.evaluatorCode(evaluatorCode);
        Objects.requireNonNull(content, "content");
        if (!content.renderable()) {
            throw new IllegalArgumentException(
                "Global evaluator content has no stored renderer configuration"
            );
        }
        RendererConfiguration configuration = content.rendererConfiguration();
        if (content.numeric()) {
            return renderNumeric(
                code,
                content,
                configuration,
                Objects.requireNonNull(
                    runtimeConfiguration,
                    "numeric evaluator runtimeConfiguration"
                )
            );
        }
        Map<String, String> values = new LinkedHashMap<>();
        values.put("evaluatorCode", code);
        values.put("objective", content.objective());
        values.put(
            "applicability",
            list(configuration, content.applicability())
        );
        values.put(
            "violationCriteria",
            list(configuration, content.violationCriteria())
        );
        values.put(
            "compliantCriteria",
            list(configuration, content.compliantCriteria())
        );
        values.put("exclusions", list(configuration, content.exclusions()));
        values.put("exceptions", list(configuration, content.exceptions()));
        values.put(
            "requiredContext",
            list(configuration, content.requiredContext())
        );
        values.put(
            "missingContextDecision",
            configuration.missingContextDecisions().resolve(
                content.missingContextOutcome()
            )
        );
        values.put("examples", examples(configuration, content.examples()));
        return substitute(configuration.promptTemplate(), values).strip();
    }

    private static String renderNumeric(
        String evaluatorCode,
        GlobalEvaluatorContent content,
        RendererConfiguration configuration,
        RuntimeConfiguration runtimeConfiguration
    ) {
        var scoreScale = runtimeConfiguration.output().scoreScale();
        if (!RuntimeConfiguration.NUMERIC_VERSION.equals(
            runtimeConfiguration.configurationVersion()
        ) || scoreScale == null) {
            throw new IllegalArgumentException(
                "Numeric evaluator requires an anchored numeric runtime"
            );
        }
        if (configuration.composedNumeric()
            && "{{additionalInstructions}}".equals(
                configuration.promptTemplate().trim()
            )) {
            return Objects.requireNonNullElse(
                configuration.additionalInstructions(),
                ""
            );
        }
        var rubric = content.numericRubric();
        Map<String, String> values = new LinkedHashMap<>();
        values.put("evaluatorCode", evaluatorCode);
        values.put("objective", content.objective());
        values.put(
            "additionalInstructions",
            configuration.additionalInstructions() == null
                ? ""
                : configuration.additionalInstructions()
        );
        values.put("judgeRole", rubric.judgeRole());
        values.put("metricDefinition", rubric.metricDefinition());
        values.put("allowedInputs", list(
            configuration,
            rubric.allowedInputs()
        ));
        values.put("applicability", list(
            configuration,
            content.applicability()
        ));
        values.put("procedure", list(configuration, rubric.procedure()));
        values.put("highScoreCriteria", list(
            configuration,
            rubric.highScoreCriteria()
        ));
        values.put("lowScoreCriteria", list(
            configuration,
            rubric.lowScoreCriteria()
        ));
        values.put("reasonPolicy", rubric.reasonPolicy());
        values.put("evidencePolicy", rubric.evidencePolicy());
        values.put("exclusions", list(
            configuration,
            content.exclusions()
        ));
        values.put("exceptions", list(
            configuration,
            content.exceptions()
        ));
        values.put("requiredContext", list(
            configuration,
            content.requiredContext()
        ));
        values.put("anchors", anchors(
            configuration,
            scoreScale.anchors()
        ));
        values.put("examples", examples(configuration, content.examples()));
        return substitute(configuration.promptTemplate(), values).strip();
    }

    private static String list(
        RendererConfiguration configuration,
        List<String> values
    ) {
        if (values.isEmpty()) {
            return configuration.emptyListText();
        }
        return values.stream()
            .map(value -> substitute(
                configuration.listItemTemplate(),
                Map.of("item", value)
            ))
            .collect(java.util.stream.Collectors.joining("\n"));
    }

    private static String examples(
        RendererConfiguration configuration,
        List<GlobalEvaluatorExample> values
    ) {
        if (values.isEmpty()) {
            return configuration.emptyListText();
        }
        return values.stream()
            .map(example -> example(configuration, example))
            .collect(java.util.stream.Collectors.joining("\n"));
    }

    private static String anchors(
        RendererConfiguration configuration,
        List<ScoreAnchor> values
    ) {
        return values.stream().map(anchor -> substitute(
            configuration.anchorTemplate(),
            Map.of(
                "value", anchor.value().toPlainString(),
                "label", escaped(anchor.label()),
                "description", escaped(anchor.description())
            )
        )).collect(java.util.stream.Collectors.joining("\n"));
    }

    private static String example(
        RendererConfiguration configuration,
        GlobalEvaluatorExample example
    ) {
        String context = exampleContext(configuration, example.context());
        String evidence = example.expectedEvidence().isEmpty()
            ? ""
            : example.expectedEvidence().stream()
            .map(value -> "\n" + substitute(
                configuration.evidenceTemplate(),
                Map.of(
                    "field", value.field().wireValue(),
                    "exactExcerpt",
                    escaped(value.exactExcerpt())
                )
            ))
            .collect(java.util.stream.Collectors.joining());
        Map<String, String> values = new LinkedHashMap<>();
        values.put("kind", example.kind().name());
        values.put("title", escaped(example.title()));
        values.put("description", escaped(example.description()));
        values.put("context", context);
        values.put("evidence", evidence);
        if (example.expectedScore() != null) {
            values.put(
                "expectedScore",
                example.expectedScore().toPlainString()
            );
            values.put("expectedReason", escaped(example.expectedReason()));
        } else {
            values.put("expectedOutcome", example.expectedOutcome().name());
            values.put("reasonCodes", example.expectedReasonCodes().stream()
                .map(Enum::name)
                .collect(java.util.stream.Collectors.joining(", ")));
        }
        return substitute(configuration.exampleTemplate(), values);
    }

    private static String exampleContext(
        RendererConfiguration configuration,
        Map<String, String> context
    ) {
        if (context.isEmpty()) {
            return "";
        }
        return context.entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .map(entry -> "\n" + substitute(
                configuration.contextEntryTemplate(),
                Map.of(
                    "key", escaped(entry.getKey()),
                    "value", escaped(entry.getValue())
                )
            ))
            .collect(java.util.stream.Collectors.joining());
    }

    private static String substitute(
        String template,
        Map<String, String> values
    ) {
        String rendered = template;
        for (Map.Entry<String, String> value : values.entrySet()) {
            rendered = rendered.replace(
                "{{" + value.getKey() + "}}",
                value.getValue()
            );
        }
        return rendered;
    }

    private static String escaped(String value) {
        return value
            .replace("\\", "\\\\")
            .replace("\r", "\\r")
            .replace("\n", "\\n")
            .replace("\"", "\\\"");
    }
}
