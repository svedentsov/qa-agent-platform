package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .InputVariable;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
    .ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts
    .DictionaryEntry;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .EvaluatorReferenceContentState;

import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Expands authored reference markers in place as decision-relevant Markdown.
 * Transport metadata never becomes model-visible prompt content.
 */
final class PushEvaluatorReferencePromptRenderer {

    private static final Pattern REFERENCE_MARKER = Pattern.compile(
        "\\{\\{\\s*reference:([A-Z][A-Z0-9_]*)\\s*}}"
    );

    private PushEvaluatorReferencePromptRenderer() {
    }

    static String renderInstruction(
        String instruction,
        ConfigurableEvaluatorTaskInput input
    ) {
        String requiredInstruction = Objects.requireNonNull(
            instruction,
            "instruction"
        );
        ConfigurableEvaluatorTaskInput requiredInput = Objects.requireNonNull(
            input,
            "input"
        );
        Matcher matcher = REFERENCE_MARKER.matcher(requiredInstruction);
        StringBuffer rendered = new StringBuffer(requiredInstruction.length());
        while (matcher.find()) {
            ReferenceType referenceType;
            try {
                referenceType = ReferenceType.valueOf(matcher.group(1));
            } catch (IllegalArgumentException error) {
                matcher.appendReplacement(
                    rendered,
                    Matcher.quoteReplacement(matcher.group())
                );
                continue;
            }
            matcher.appendReplacement(
                rendered,
                Matcher.quoteReplacement(renderReference(
                    requiredInput,
                    referenceType
                ))
            );
        }
        matcher.appendTail(rendered);
        return rendered.toString();
    }

    private static String renderReference(
        ConfigurableEvaluatorTaskInput input,
        ReferenceType referenceType
    ) {
        List<InputVariable> variables = input.runtimeConfiguration()
            .inputs().stream()
            .filter(variable -> variable.source()
                == InputSource.PROJECT_REFERENCE)
            .filter(variable -> variable.referenceType() == referenceType)
            .toList();
        StringBuilder markdown = new StringBuilder();
        if (variables.isEmpty()) {
            appendPresentation(
                markdown,
                referenceType.name(),
                "Опубликованная версия справочника недоступна."
            );
            appendTableHeading(markdown, false);
            appendStateRow(markdown, "Справочник не подключён", false);
            return markdown.append('\n').toString();
        }
        boolean labelItem = input.items().size() > 1;
        for (InputVariable variable : variables) {
            var presentation = input.items().stream()
                .flatMap(item -> item.referenceMaterials().stream())
                .filter(candidate -> candidate.type()
                    == variable.referenceType())
                .filter(candidate -> candidate.versionRef().equals(
                    variable.referenceVersionId().toString()
                ))
                .findFirst();
            appendPresentation(
                markdown,
                presentation.map(material -> material.displayName())
                    .orElse(referenceType.name()),
                presentation.map(material -> material.description())
                    .orElse(
                        "Опубликованная версия справочника недоступна."
                    )
            );
            for (int itemIndex = 0;
                 itemIndex < input.items().size();
                 itemIndex++) {
                ConfigurableEvaluatorItem item = input.items().get(itemIndex);
                if (labelItem) {
                    markdown.append("\n#### Сообщение ")
                        .append(itemIndex + 1)
                        .append('\n');
                }
                appendReferenceTable(markdown, item, variable);
            }
        }
        return markdown.append('\n').toString();
    }

    private static void appendPresentation(
        StringBuilder markdown,
        String displayName,
        String description
    ) {
        markdown.append("\n\n### ")
            .append(markdownText(displayName))
            .append("\n\n")
            .append(markdownText(description))
            .append('\n');
    }

    private static void appendReferenceTable(
        StringBuilder markdown,
        ConfigurableEvaluatorItem item,
        InputVariable variable
    ) {
        var material = item.referenceMaterials().stream()
            .filter(candidate -> candidate.type()
                == variable.referenceType())
            .filter(candidate -> candidate.versionRef().equals(
                variable.referenceVersionId().toString()
            ))
            .findFirst();
        if (material.isEmpty()) {
            appendTableHeading(markdown, false);
            appendStateRow(markdown, "Справочник не передан", false);
            return;
        }
        var selected = material.orElseThrow();
        boolean hasReplacements = selected.entries().stream()
            .anyMatch(entry -> entry.value() != null
                && !entry.value().isBlank());
        appendTableHeading(markdown, hasReplacements);
        if (selected.contentState()
            != EvaluatorReferenceContentState.AVAILABLE) {
            appendStateRow(
                markdown,
                "Справочник недоступен",
                hasReplacements
            );
            return;
        }
        if (selected.entries().isEmpty()) {
            appendStateRow(
                markdown,
                "Подходящих записей нет",
                hasReplacements
            );
            return;
        }
        selected.entries().forEach(entry -> appendEntry(
            markdown,
            entry,
            hasReplacements
        ));
        if (selected.truncated()) {
            markdown.append("| _Показано ")
                .append(selected.entries().size())
                .append(" из ")
                .append(selected.matchedEntryCount())
                .append(" подходящих записей; таблица неполная_ | —")
                .append(hasReplacements ? " | —" : "")
                .append(" |\n");
        }
    }

    private static void appendTableHeading(
        StringBuilder markdown,
        boolean hasReplacements
    ) {
        if (hasReplacements) {
            markdown.append("\n| Значение | Замена | Комментарий |\n")
                .append("|---|---|---|\n");
            return;
        }
        markdown.append("\n| Значение | Комментарий |\n")
            .append("|---|---|\n");
    }

    private static void appendEntry(
        StringBuilder markdown,
        DictionaryEntry entry,
        boolean hasReplacements
    ) {
        markdown.append("| ")
            .append(cell(entry.term()));
        if (hasReplacements) {
            markdown.append(" | ")
                .append(cell(entry.value()));
        }
        markdown.append(" | ")
            .append(cell(entry.note()))
            .append(" |\n");
    }

    private static void appendStateRow(
        StringBuilder markdown,
        String state,
        boolean hasReplacements
    ) {
        markdown.append("| _")
            .append(state)
            .append("_ | —")
            .append(hasReplacements ? " | —" : "")
            .append(" |\n");
    }

    private static String cell(String value) {
        if (value == null || value.isBlank()) {
            return "—";
        }
        return value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\\", "\\\\")
            .replace("[", "\\[")
            .replace("]", "\\]")
            .replace("|", "\\|")
            .replace("`", "\\`")
            .replace("\r\n", "<br>")
            .replace("\r", "<br>")
            .replace("\n", "<br>");
    }

    private static String markdownText(String value) {
        return value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\\", "\\\\")
            .replace("[", "\\[")
            .replace("]", "\\]")
            .replace("*", "\\*")
            .replace("_", "\\_")
            .replace("`", "\\`")
            .replace("\r\n", "<br>")
            .replace("\r", "<br>")
            .replace("\n", "<br>");
    }
}
