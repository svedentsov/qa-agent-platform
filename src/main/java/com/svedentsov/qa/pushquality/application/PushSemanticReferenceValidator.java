package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.ExpectedReference;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public final class PushSemanticReferenceValidator {

    private final PushConfigurableSemanticOutputValidator configurable;

    public PushSemanticReferenceValidator() {
        this(new PushConfigurableSemanticOutputValidator());
    }

    @Autowired
    public PushSemanticReferenceValidator(
        PushConfigurableSemanticOutputValidator configurable
    ) {
        this.configurable = Objects.requireNonNull(
            configurable,
            "configurable"
        );
    }

    List<ExpectedReference> references(
        SemanticTaskInput input,
        PushSemanticTaskOutput output
    ) {
        return switch (input) {
            case ContentTaskInput content -> contentReferences(content, output);
            case ConfigurableEvaluatorTaskInput evaluator -> configurable.references(evaluator, output);
            case FindingVerifyTaskInput verification -> {
                var typed = requireType(
                    output,
                    com.svedentsov.qa.pushquality.domain
                        .PushSemanticOutputContracts
                        .FindingVerifyOutput.class
                );
                if (!typed.candidateRef().equals(
                    verification.candidate().candidateRef()
                )) {
                    throw PushSemanticOutputValidator.rejected(
                        "VERIFICATION_CANDIDATE_REFERENCE_MISMATCH"
                    );
                }
                yield List.of(new ExpectedReference(
                    verification.item().itemRef(),
                    verification.item().contentHash(),
                    typed.candidateRef()
                ));
            }
        };
    }

    private static List<ExpectedReference> contentReferences(
        ContentTaskInput input,
        PushSemanticTaskOutput output
    ) {
        Map<String, String> actual = switch (output) {
            case ClaimExtractOutput claims -> mapReferences(
                claims.results().stream()
                    .map(result -> Map.entry(
                        result.itemRef(),
                        result.contentHash()
                    ))
                    .toList()
            );
            case LanguageRelationOutput language -> mapReferences(
                language.results().stream()
                    .map(result -> Map.entry(
                        result.itemRef(),
                        result.contentHash()
                    ))
                    .toList()
            );
            case ToneSafetyOutput tone -> mapReferences(
                tone.results().stream()
                    .map(result -> Map.entry(
                        result.itemRef(),
                        result.contentHash()
                    ))
                    .toList()
            );
            case ConfigurableEvaluatorOutput ignored -> throw PushSemanticOutputValidator.rejected("CONTENT_OUTPUT_TYPE_MISMATCH");
            case ConfigurableEvaluatorScoreOutput ignored -> throw PushSemanticOutputValidator.rejected("CONTENT_OUTPUT_TYPE_MISMATCH");
            case com.svedentsov.qa.pushquality.domain
                     .PushSemanticOutputContracts.FindingVerifyOutput ignored ->
                throw PushSemanticOutputValidator.rejected("CONTENT_OUTPUT_TYPE_MISMATCH");
        };
        if (actual.size() != input.items().size()) {
            throw PushSemanticOutputValidator.rejected("CONTENT_RESULT_COUNT_MISMATCH");
        }
        return input.items().stream()
            .map(item -> {
                if (!item.contentHash().equals(
                    actual.get(item.itemRef())
                )) {
                    throw PushSemanticOutputValidator.rejected(
                        actual.containsKey(item.itemRef())
                            ? "CONTENT_HASH_MISMATCH"
                            : "CONTENT_ITEM_REFERENCE_MISMATCH"
                    );
                }
                return new ExpectedReference(
                    item.itemRef(),
                    item.contentHash(),
                    null
                );
            })
            .toList();
    }

    private static Map<String, String> mapReferences(
        List<Map.Entry<String, String>> entries
    ) {
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : entries) {
            if (result.put(entry.getKey(), entry.getValue()) != null) {
                throw PushSemanticOutputValidator.rejected("DUPLICATE_CONTENT_ITEM_REFERENCE");
            }
        }
        return result;
    }

    static <T extends PushSemanticTaskOutput> T requireType(
        PushSemanticTaskOutput output,
        Class<T> type
    ) {
        if (!type.equals(output.getClass())) {
            throw PushSemanticOutputValidator.rejected("OUTPUT_TYPE_MISMATCH");
        }
        return type.cast(output);
    }


}
