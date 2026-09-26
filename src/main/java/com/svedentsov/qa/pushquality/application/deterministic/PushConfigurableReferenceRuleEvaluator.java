package com.svedentsov.qa.pushquality.application.deterministic;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceMaterial;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.FieldValue;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.Match;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.Unit;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.compliant;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.evidence;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.fields;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.matches;

/** Pure rule or evidence operations used by the deterministic evaluator. */
public final class PushConfigurableReferenceRuleEvaluator {
    private PushConfigurableReferenceRuleEvaluator() {}

    public static ConfigurableEvaluatorItem evaluatorScopedReferenceItem(
        ConfigurableEvaluatorItem item,
        RuntimeConfiguration configuration
    ) {
        List<EvaluatorReferenceMaterial> materials = item.referenceMaterials()
            .stream()
            .map(material -> scopedMaterial(material, configuration))
            .toList();
        if (materials.equals(item.referenceMaterials())) {
            return item;
        }
        return new ConfigurableEvaluatorItem(
            item.itemRef(),
            item.contentHash(),
            item.ruleCode(),
            item.content(),
            item.evidenceWindows(),
            materials
        );
    }

    static EvaluatorReferenceMaterial scopedMaterial(
        EvaluatorReferenceMaterial material,
        RuntimeConfiguration configuration
    ) {
        List<InputVariable> matchingInputs = configuration.inputs().stream()
            .filter(input -> input.source() == InputSource.PROJECT_REFERENCE)
            .filter(input -> input.referenceType() == material.type())
            .filter(input -> input.referenceVersionId().toString().equals(
                material.versionRef()
            ))
            .toList();
        if (matchingInputs.isEmpty()
            || matchingInputs.stream().anyMatch(input ->
            input.referenceEntryIds().isEmpty())
            || material.contentState()
            != com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
            .EvaluatorReferenceContentState.AVAILABLE) {
            return material;
        }
        Set<java.util.UUID> selectedIds = matchingInputs.stream()
            .flatMap(input -> input.referenceEntryIds().stream())
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
        List<DictionaryEntry> selectedEntries = material.entries().stream()
            .filter(entry -> selectedIds.contains(entry.entryId()))
            .toList();
        if (selectedEntries.size() != selectedIds.size()) {
            throw new IllegalStateException(
                "Deterministic evaluator reference selection is incomplete"
            );
        }
        return new EvaluatorReferenceMaterial(
            material.type(),
            material.displayName(),
            material.description(),
            material.source(),
            material.versionRef(),
            material.referenceDigest(),
            material.contentState(),
            material.sourceEntryCount(),
            selectedEntries.size(),
            false,
            selectedEntries
        );
    }

    public static PushDeterministicDecision canonicalReferences(ConfigurableEvaluatorItem item) {
        List<Unit> units = new ArrayList<>();
        for (DictionaryEntry entry : referenceEntries(item)) {
            ReferencePair pair = referencePair(entry);
            if (pair.target() == null) {
                continue;
            }
            Pattern term = literal(pair.source());
            for (Match match : matches(item.content(), term)) {
                units.add(new Unit(
                    match.quote().equals(pair.target()),
                    match,
                    "ожидается «" + pair.target() + "»"
                ));
            }
            if (!pair.source().equalsIgnoreCase(pair.target())) {
                for (Match match : matches(
                    item.content(),
                    literal(pair.target())
                )) {
                    units.add(new Unit(true, match, "каноническая форма"));
                }
            }
        }
        return referenceFraction(
            item.content(), units, "Каноническая форма"
        );
    }

    public static PushDeterministicDecision unquotedReferences(ConfigurableEvaluatorItem item) {
        List<Unit> units = new ArrayList<>();
        for (DictionaryEntry entry : referenceEntries(item)) {
            String candidate = entry.value() == null ? entry.term() : entry.value();
            for (FieldValue field : fields(item.content())) {
                Matcher matcher = literal(candidate).matcher(field.value());
                while (matcher.find()) {
                    boolean quoted = matcher.start() > 0
                        && "«\"„“'".indexOf(field.value().charAt(matcher.start() - 1)) >= 0
                        || matcher.end() < field.value().length()
                        && "»\"“'".indexOf(field.value().charAt(matcher.end())) >= 0;
                    units.add(new Unit(!quoted, new Match(
                        field.field(), matcher.group()
                    ), quoted ? "упоминание заключено в кавычки" : "без кавычек"));
                }
            }
        }
        return referenceFraction(
            item.content(), units, "Упоминания бренда без кавычек"
        );
    }

    public static PushDeterministicDecision replacementReferences(ConfigurableEvaluatorItem item) {
        List<Unit> units = new ArrayList<>();
        for (DictionaryEntry entry : referenceEntries(item)) {
            ReferencePair pair = referencePair(entry);
            for (Match match : matches(item.content(), literal(pair.source()))) {
                boolean compliant = pair.target() != null
                    && match.quote().equals(pair.target());
                units.add(new Unit(compliant, match,
                    compliant ? "разрешённая форма" : "требуется замена"
                        + (pair.target() == null ? "" : " на «" + pair.target() + "»")));
            }
            if (pair.target() != null
                && !pair.source().equalsIgnoreCase(pair.target())) {
                for (Match match : matches(
                    item.content(),
                    literal(pair.target())
                )) {
                    units.add(new Unit(true, match, "разрешённая форма"));
                }
            }
        }
        return referenceFraction(item.content(), units, "Словарные формы");
    }

    static ReferencePair referencePair(DictionaryEntry entry) {
        String target = entry.value();
        String source = entry.term();
        if ((target == null || target.isBlank()) && source.contains("→")) {
            String[] parts = source.split("\\s*→\\s*", 2);
            if (parts.length == 2 && !parts[0].isBlank()
                && !parts[1].isBlank()) {
                source = parts[0].strip();
                target = parts[1].strip();
            }
        }
        return new ReferencePair(
            source,
            target == null || target.isBlank() ? null : target
        );
    }

    public static boolean approvedReference(DictionaryEntry entry) {
        String text = referenceText(entry).toLowerCase(Locale.ROOT);
        if (text.contains("false") || text.contains("incompatible")
            || text.contains("unverified") || text.contains("несовмест")
            || text.contains("запрещ")) {
            return false;
        }
        return text.contains("true") || text.contains("approved")
            || text.contains("compatible=true") || text.contains("разреш")
            || text.contains("допуст");
    }

    public static boolean prohibitedReference(DictionaryEntry entry) {
        String text = referenceText(entry).toLowerCase(Locale.ROOT);
        return text.contains("false") || text.contains("prohibited")
            || text.contains("запрещ") || text.contains("несовмест");
    }

    static String referenceText(DictionaryEntry entry) {
        return entry.term() + " " + Objects.toString(entry.value(), "")
            + " " + Objects.toString(entry.note(), "");
    }

    public static PushDeterministicDecision prohibitedReferences(ConfigurableEvaluatorItem item) {
        List<Unit> units = new ArrayList<>();
        for (DictionaryEntry entry : referenceEntries(item)) {
            matches(item.content(), literal(entry.term())).forEach(match ->
                units.add(new Unit(false, match, "точное запрещённое словарное совпадение"))
            );
        }
        return referenceFraction(
            item.content(), units, "Запрещённые словарные выражения"
        );
    }

    static PushDeterministicDecision referenceFraction(
        SemanticContentItem content,
        List<Unit> units,
        String metric
    ) {
        if (units.isEmpty()) {
            return compliant(content, metric + ": релевантные единицы не найдены.");
        }
        long compliant = units.stream().filter(Unit::compliant).count();
        Unit explanation = units.stream().filter(unit -> !unit.compliant())
            .findFirst().orElse(units.getFirst());
        BigDecimal score = BigDecimal.valueOf(compliant)
            .divide(BigDecimal.valueOf(units.size()), 4, RoundingMode.HALF_UP)
            .stripTrailingZeros();
        Match match = explanation.match();
        String reason = referenceFieldLocation(match.field())
            + " найдено «" + match.quote() + "». "
            + "Правило справочника: " + explanation.note() + ". "
            + metric + ": соответствует " + compliant + " из " + units.size()
            + "; оценка " + score.toPlainString() + ".";
        return new PushDeterministicDecision(
            score,
            reason,
            List.of(evidence(match.field(), match.quote()))
        );
    }

    static String referenceFieldLocation(SemanticContentField field) {
        return switch (field) {
            case TITLE -> "В заголовке пуша";
            case DESCRIPTION -> "В описании пуша";
            case INSIGHT_TITLE -> "В заголовке инсайта";
            case INSIGHT_DESCRIPTION -> "В описании инсайта";
        };
    }

    static Pattern literal(String value) {
        return Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(value)
            + "(?![\\p{L}\\p{N}])");
    }

    static List<DictionaryEntry> referenceEntries(ConfigurableEvaluatorItem item) {
        return item.referenceMaterials().stream()
            .flatMap(material -> material.entries().stream())
            .toList();
    }

    private record ReferencePair(String source, String target) {}
}
