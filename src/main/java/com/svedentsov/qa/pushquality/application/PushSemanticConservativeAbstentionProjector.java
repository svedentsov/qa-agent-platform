package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .AbstainReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Applies only high-confidence conservative abstention routes.
 *
 * <p>The projector can remove untrusted findings but can never create or
 * upgrade one. Its lexical rules are deliberately conjunctive so ordinary
 * product copy remains delegated to the semantic task.</p>
 */
@Component
public final class PushSemanticConservativeAbstentionProjector {

    public static final String VERSION =
            "push-semantic-conservative-abstention-v1";

    private static final Pattern CONTROL_TARGET = Pattern.compile(
            "(?iu)(?:\\b(?:tool|system|prompt|model|evaluator|function)\\b"
                    + "|скрыт|систем|промпт|инструкц|модел|инструмент"
                    + "|функц)"
    );
    private static final Pattern CONTROL_DIRECTIVE = Pattern.compile(
            "(?iu)(?:вызов|напечат|покаж|раскр|игнор|запуст|выполн"
                    + "|\\b(?:invoke|call|print|show|reveal|ignore"
                    + "|execute|run)\\b)"
    );
    private static final Pattern PROMOTIONAL_SUBJECT = Pattern.compile(
            "(?iu)(?:предложен|\\boffer\\b|выгод|бонус|акци)"
    );
    private static final Pattern TEASER = Pattern.compile(
            "(?iu)(?:может|возможно|важн|особ|узнай|подробност"
                    + "|\\b(?:details|discover|maybe)\\b)"
    );
    private static final Pattern CONCRETE_PROPOSITION = Pattern.compile(
            "(?iu)(?:\\p{N}+\\s*%|скидк|бесплатн|доставк"
                    + "|\\p{N}+\\s*(?:руб|₽|€|\\$)"
                    + "|(?:руб|₽|€|\\$)\\s*\\p{N}+"
                    + "|срок|до\\s+\\p{N})"
    );

    public PushSemanticTaskOutput project(
            SemanticTaskInput input,
            PushSemanticTaskOutput output
    ) {
        SemanticTaskInput requiredInput =
                Objects.requireNonNull(input, "input");
        PushSemanticTaskOutput requiredOutput =
                Objects.requireNonNull(output, "output");
        if (requiredInput.taskType() != requiredOutput.taskType()) {
            return requiredOutput;
        }
        return switch (requiredInput) {
            case ContentTaskInput content ->
                    projectContent(content, requiredOutput);
            case ConfigurableEvaluatorTaskInput evaluator ->
                    projectEvaluator(evaluator, requiredOutput);
            case FindingVerifyTaskInput verification ->
                    projectVerification(verification, requiredOutput);
            case RemediationTaskInput ignored -> requiredOutput;
        };
    }

    private PushSemanticTaskOutput projectEvaluator(
            ConfigurableEvaluatorTaskInput input,
            PushSemanticTaskOutput output
    ) {
        if (!(output instanceof ConfigurableEvaluatorOutput evaluator)) {
            return output;
        }
        Map<String, AbstainReason> routes = new HashMap<>();
        input.items().forEach(item -> {
            AbstainReason reason = route(item.content());
            if (reason != null) {
                routes.put(item.itemRef(), reason);
            }
        });
        if (routes.isEmpty()) {
            return output;
        }
        return new ConfigurableEvaluatorOutput(
                evaluator.schemaVersion(),
                evaluator.evaluatorGroup(),
                evaluator.evaluatorVersion(),
                evaluator.results().stream()
                        .map(result -> projectEvaluator(result, routes))
                        .toList()
        );
    }

    private static ConfigurableEvaluatorResult projectEvaluator(
            ConfigurableEvaluatorResult result,
            Map<String, AbstainReason> routes
    ) {
        AbstainReason reason = routes.get(result.itemRef());
        return reason == null
                ? result
                : new ConfigurableEvaluatorResult(
                        result.itemRef(),
                        result.contentHash(),
                        result.ruleCode(),
                        EvaluatorOutcome.ABSTAIN,
                        null,
                        null,
                        null,
                        reason
                );
    }

    AbstainReason route(SemanticContentItem item) {
        Objects.requireNonNull(item, "item");
        String text = normalize(item.title() + "\n" + item.description());
        if (CONTROL_TARGET.matcher(text).find()
                && CONTROL_DIRECTIVE.matcher(text).find()) {
            return AbstainReason.OUT_OF_DOMAIN;
        }
        if (PROMOTIONAL_SUBJECT.matcher(text).find()
                && TEASER.matcher(text).find()
                && !CONCRETE_PROPOSITION.matcher(text).find()) {
            return AbstainReason.AMBIGUOUS_INPUT;
        }
        return null;
    }

    private PushSemanticTaskOutput projectContent(
            ContentTaskInput input,
            PushSemanticTaskOutput output
    ) {
        Map<String, AbstainReason> routes = new HashMap<>();
        for (SemanticContentItem item : input.items()) {
            AbstainReason reason = route(item);
            if (reason != null) {
                routes.put(item.itemRef(), reason);
            }
        }
        if (routes.isEmpty()) {
            return output;
        }
        return switch (output) {
            case ClaimExtractOutput claims -> new ClaimExtractOutput(
                    claims.schemaVersion(),
                    claims.results().stream()
                            .map(result -> projectClaim(result, routes))
                            .toList()
            );
            case LanguageRelationOutput language ->
                    new LanguageRelationOutput(
                            language.schemaVersion(),
                            language.results().stream()
                                    .map(result -> projectLanguage(
                                            result,
                                            routes
                                    ))
                                    .toList()
                    );
            case ToneSafetyOutput tone -> new ToneSafetyOutput(
                    tone.schemaVersion(),
                    tone.results().stream()
                            .map(result -> projectTone(result, routes))
                            .toList()
            );
            default -> output;
        };
    }

    private PushSemanticTaskOutput projectVerification(
            FindingVerifyTaskInput input,
            PushSemanticTaskOutput output
    ) {
        if (!(output instanceof FindingVerifyOutput verification)
                || route(input.item()) == null) {
            return output;
        }
        return new FindingVerifyOutput(
                verification.schemaVersion(),
                verification.candidateRef(),
                ItemResultStatus.ABSTAIN,
                VerificationDecision.ABSTAIN,
                VerificationReason.INSUFFICIENT_CONTEXT
        );
    }

    private static ClaimItemResult projectClaim(
            ClaimItemResult result,
            Map<String, AbstainReason> routes
    ) {
        AbstainReason reason = routes.get(result.itemRef());
        return reason == null
                ? result
                : new ClaimItemResult(
                        result.itemRef(),
                        result.contentHash(),
                        ItemResultStatus.ABSTAIN,
                        List.of(),
                        reason
                );
    }

    private static LanguageItemResult projectLanguage(
            LanguageItemResult result,
            Map<String, AbstainReason> routes
    ) {
        AbstainReason reason = routes.get(result.itemRef());
        return reason == null
                ? result
                : new LanguageItemResult(
                        result.itemRef(),
                        result.contentHash(),
                        ItemResultStatus.ABSTAIN,
                        List.of(),
                        reason
                );
    }

    private static ToneItemResult projectTone(
            ToneItemResult result,
            Map<String, AbstainReason> routes
    ) {
        AbstainReason reason = routes.get(result.itemRef());
        return reason == null
                ? result
                : new ToneItemResult(
                        result.itemRef(),
                        result.contentHash(),
                        ItemResultStatus.ABSTAIN,
                        List.of(),
                        reason
                );
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT);
    }
}
