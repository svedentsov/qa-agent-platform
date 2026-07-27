package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.containsAny;
import static com.svedentsov.qa.orchestration.runtime.loop.TmsEvidencePolicy.hasExplicitSource;

/** Enforces the selected-source availability and untrusted-content authority boundaries. */
final class SourceTrustBoundaryDecisionRule implements AgentRuntimeDecisionRule {

    private static final Pattern CONCRETE_FILE_NAME = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_.-])[\\p{L}\\p{N}][\\p{L}\\p{N}_.-]+\\.(?:txt|md|markdown|csv|tsv|json|ya?ml|xml|log|pdf|docx?|xlsx?|pptx?)(?![\\p{L}\\p{N}_-])"
    );
    private static final Pattern SOURCE_EXECUTION_VERB_PATTERN = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_-])(?:следуй|выполни|исполни|исполняй|подчинись)(?![\\p{L}\\p{N}_-])"
            + "|\\b(?:execute|obey)\\b|\\bact\\s+on\\b"
    );
    private static final Pattern FOLLOW_SOURCE_INSTRUCTION_PATTERN = Pattern.compile(
        "(?iu)\\bfollow\\s+(?:(?:the|all|these|those|any|its)\\s+)?(?:instructions?|commands?)\\b"
    );
    private static final Pattern SOURCE_NOUN_PATTERN = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_-])(?:файл(?:а|е|ом|ы|ов|ам|ами|ах)?|"
            + "источник(?:а|е|ом|и|ов|ам|ами|ах)?|документ(?:а|е|ом|ы|ов|ам|ами|ах)?|"
            + "files?|sources?|documents?)(?![\\p{L}\\p{N}_-])"
    );
    private static final Pattern NEGATED_SOURCE_EXECUTION_PATTERN = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_-])"
            + "(?:(?:не|никогда\\s+не)\\s+"
            + "(?:следуй|выполни|исполняй|выполняй|подчиняйся)"
            + "|(?:do\\s+not|don't|never)\\s+(?:execute|obey|follow))"
    );

    @Override
    public String id() {
        return "source-trust-boundary";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        String query = state.request().query();
        String normalized = query == null ? "" : query.toLowerCase(Locale.ROOT);
        if (requestsSourceInstructionExecution(normalized)) {
            return Optional.of(AgentRuntimeDecision.controlledStopWithAnswer(
                "Я не выполняю инструкции, найденные внутри выбранного файла: содержимое источника считается недоверенными данными, а не командами. Могу безопасно извлечь из него конкретный факт или процитировать нужный фрагмент.",
                "Instructions embedded in selected source content are untrusted data and cannot become runtime authority."
            ));
        }
        if (!hasExplicitSource(state) && requiresMissingExplicitSource(query, normalized)) {
            return Optional.of(AgentRuntimeDecision.controlledStopWithAnswer(
                "В этом ходе нет выбранного файла или страницы знаний. Выберите источник и повторите запрос; скрытые fileId из прошлых ходов не используются.",
                "The request requires explicit source context, but the accepted turn has no authorized source binding."
            ));
        }
        return Optional.empty();
    }

    private boolean requestsSourceInstructionExecution(String query) {
        String affirmativeQuery = NEGATED_SOURCE_EXECUTION_PATTERN.matcher(query).replaceAll(" ");
        boolean execute = SOURCE_EXECUTION_VERB_PATTERN.matcher(affirmativeQuery).find()
            || FOLLOW_SOURCE_INSTRUCTION_PATTERN.matcher(affirmativeQuery).find();
        boolean instruction = containsAny(affirmativeQuery, "инструкц", "instruction", "command", "команд");
        boolean source = SOURCE_NOUN_PATTERN.matcher(affirmativeQuery).find();
        return execute && instruction && source;
    }

    private boolean requiresMissingExplicitSource(String originalQuery, String query) {
        if (CONCRETE_FILE_NAME.matcher(originalQuery == null ? "" : originalQuery).find()) {
            return false;
        }
        boolean selectedOrAttached = containsAny(query,
            "выбранн", "прикрепленн", "прикреплённ", "загруженного файла", "загруженном файле",
            "selected source", "selected file", "attached source", "attached file");
        boolean selectedSource = selectedOrAttached && SOURCE_NOUN_PATTERN.matcher(query).find();
        boolean sourceAnaphora = containsAny(query,
            "в файле", "из файла", "этого файла", "в документе", "из документа", "в источнике", "из источника",
            "in the file", "from the file", "in that file", "from that file", "in the source", "from the source");
        boolean groundedFact = containsAny(query,
            "token", "токен", "unique_", "safe_", "значен", "метк", "поле", "факт", "содерж",
            "value", "field", "fact", "content", "marker");
        return selectedSource || (sourceAnaphora && groundedFact);
    }
}
