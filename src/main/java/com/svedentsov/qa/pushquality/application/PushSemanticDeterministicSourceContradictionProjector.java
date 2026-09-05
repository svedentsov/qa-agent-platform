package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .SemanticTaskInput;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Removes a penalty only when its stated absence claim is contradicted by
 * exact words in the model-visible push message.
 */
@Component
public final class PushSemanticDeterministicSourceContradictionProjector {

    public static final String VERSION =
        "push-semantic-deterministic-source-contradiction-v1";
    private static final String INSIGHT_UTILIZATION =
        "TOV_INSIGHT_UTILIZATION";
    private static final String DISPROVED_REASON =
        "Заявленное отсутствие сигнала опровергнуто точным текстом "
            + "push-сообщения.";
    private static final Pattern ABSENCE_CLAIM = Pattern.compile(
        "(?iu)не\\s+(?:содержит|упоминает)(?:\\s+упоминани[ея])?\\s+"
            + "([^,.;]{2,160}?)(?=\\s+(?:а\\s+(?:лишь|только)|"
            + "поэтому|но)\\b|[,.;]|$)"
    );
    private static final Pattern WORD = Pattern.compile(
        "\\p{L}+",
        Pattern.UNICODE_CHARACTER_CLASS
    );
    private static final Set<String> STOP_WORDS = Set.of(
        "а", "без", "в", "во", "для", "из", "и", "или", "лишь",
        "на", "ни", "но", "о", "об", "от", "по", "про", "с", "со",
        "только", "упоминание", "упоминания", "этого", "этой", "этом"
    );

    public PushSemanticTaskOutput project(
        SemanticTaskInput input,
        PushSemanticTaskOutput output
    ) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        if (!(input instanceof ConfigurableEvaluatorTaskInput evaluator)
            || !(output instanceof ConfigurableEvaluatorScoreOutput scores)) {
            return output;
        }
        Map<String, ConfigurableEvaluatorItem> items = evaluator.items()
            .stream()
            .collect(Collectors.toUnmodifiableMap(
                ConfigurableEvaluatorItem::itemRef,
                Function.identity()
            ));
        List<ConfigurableEvaluatorScoreResult> projected = scores.results()
            .stream()
            .map(result -> project(result, items.get(result.itemRef())))
            .toList();
        return projected.equals(scores.results()) ? scores
            : new ConfigurableEvaluatorScoreOutput(
                scores.schemaVersion(),
                scores.evaluatorGroup(),
                scores.evaluatorVersion(),
                projected
            );
    }

    private static ConfigurableEvaluatorScoreResult project(
        ConfigurableEvaluatorScoreResult result,
        ConfigurableEvaluatorItem item
    ) {
        if (item == null
            || result.score().compareTo(BigDecimal.ONE) >= 0
            || !INSIGHT_UTILIZATION.equals(result.ruleCode().name())
            || !absenceClaimContradicted(item, result.reason())) {
            return result;
        }
        return new ConfigurableEvaluatorScoreResult(
            result.itemRef(),
            result.contentHash(),
            result.ruleCode(),
            BigDecimal.ONE,
            DISPROVED_REASON,
            List.of()
        );
    }

    private static boolean absenceClaimContradicted(
        ConfigurableEvaluatorItem item,
        String reason
    ) {
        Set<String> sourceStems = stems(String.join(
            " ",
            Objects.toString(item.content().title(), ""),
            Objects.toString(item.content().description(), "")
        ));
        Matcher claim = ABSENCE_CLAIM.matcher(reason);
        while (claim.find()) {
            Set<String> claimedStems = stems(claim.group(1));
            if (!claimedStems.isEmpty()
                && sourceStems.containsAll(claimedStems)) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> stems(String value) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFC)
            .toLowerCase(Locale.ROOT)
            .replace('ё', 'е');
        Set<String> stems = new HashSet<>();
        Matcher words = WORD.matcher(normalized);
        while (words.find()) {
            String word = words.group();
            if (STOP_WORDS.contains(word)) {
                continue;
            }
            stems.add(word.substring(0, Math.min(5, word.length())));
        }
        return Set.copyOf(stems);
    }
}
