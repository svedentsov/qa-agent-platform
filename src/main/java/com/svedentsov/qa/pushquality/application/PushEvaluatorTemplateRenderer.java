package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.RendererConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateContent;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateExample;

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
public final class PushEvaluatorTemplateRenderer {

    public static final String VERSION = "push-evaluator-template-renderer-v2";

    public String render(String evaluatorCode, TemplateContent content) {
        String code = com.svedentsov.qa.pushquality.domain
            .PushEvaluatorTemplateContracts.evaluatorCode(evaluatorCode);
        Objects.requireNonNull(content, "content");
        if (!content.renderable()) {
            throw new IllegalArgumentException(
                    "Evaluator template content has no stored renderer configuration"
            );
        }
        RendererConfiguration configuration = content.rendererConfiguration();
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
            List<TemplateExample> values
    ) {
        if (values.isEmpty()) {
            return configuration.emptyListText();
        }
        return values.stream()
            .map(example -> example(configuration, example))
            .collect(java.util.stream.Collectors.joining("\n"));
    }

    private static String example(
            RendererConfiguration configuration,
            TemplateExample example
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
        return substitute(configuration.exampleTemplate(), Map.of(
                "kind", example.kind().name(),
                "title", escaped(example.title()),
                "description", escaped(example.description()),
                "context", context,
                "expectedOutcome", example.expectedOutcome().name(),
                "reasonCodes", example.expectedReasonCodes().stream()
                        .map(Enum::name)
                        .collect(java.util.stream.Collectors.joining(", ")),
                "evidence", evidence
        ));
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
