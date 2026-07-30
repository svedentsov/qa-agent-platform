package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationConstraint;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .AbstainReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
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
        .RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationSelection;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ClaimVerificationCandidate;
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
        .ValidatedFindingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticPrivatePayloadCodecTest {

    private static final String HASH = "a".repeat(64);
    private final PushSemanticPrivatePayloadCodec codec =
            new PushSemanticPrivatePayloadCodec(
                    new ObjectMapper().findAndRegisterModules()
            );

    @Test
    void roundTripsEveryServerSelectedInputShape() {
        for (SemanticTaskInput input : inputs()) {
            byte[] bytes = codec.encodeInput(input);

            assertThat(codec.decodeInput(input.taskType(), bytes))
                    .isEqualTo(input);
            assertThat(new String(bytes, StandardCharsets.UTF_8))
                    .doesNotContain("@class");
        }
    }

    @Test
    void roundTripsEveryTypedOutputWithoutPolymorphicClassNames() {
        for (PushSemanticTaskOutput output : outputs()) {
            byte[] bytes = codec.encodeOutput(output);

            assertThat(codec.decodeOutput(output.taskType(), bytes))
                    .isEqualTo(output);
            assertThat(new String(bytes, StandardCharsets.UTF_8))
                    .doesNotContain("@class");
        }
    }

    @Test
    void rejectsTaskConfusionUnknownFieldsAndOversizedPayload() {
        byte[] claim = codec.encodeInput(inputs().getFirst());
        String unknown = new String(claim, StandardCharsets.UTF_8)
                .replace(
                        "\"payload\"",
                        "\"authority\":\"finding-write\",\"payload\""
                );

        assertThatThrownBy(() -> codec.decodeInput(
                SemanticTaskType.TONE_SAFETY_CLASSIFY,
                claim
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.decodeInput(
                SemanticTaskType.CLAIM_EXTRACT,
                unknown.getBytes(StandardCharsets.UTF_8)
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> codec.decodeInput(
                SemanticTaskType.CLAIM_EXTRACT,
                new byte[PushSemanticPrivateArtifactPort
                        .MAX_PAYLOAD_BYTES + 1]
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private static List<SemanticTaskInput> inputs() {
        SemanticContentItem item = item();
        EvidenceSpan evidence = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                3,
                "20%"
        );
        ClaimVerificationCandidate candidate =
                new ClaimVerificationCandidate(
                        "candidate-1",
                        item.itemRef(),
                        item.contentHash(),
                        new ClaimCandidate(
                                ClaimType.DISCOUNT,
                                evidence,
                                "20%",
                                RationaleCode.EXPLICIT_LITERAL
                        )
                );
        return List.of(
                new ContentTaskInput(
                        SemanticTaskType.CLAIM_EXTRACT,
                        List.of(item)
                ),
                new ContentTaskInput(
                        SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                        List.of(item)
                ),
                new ContentTaskInput(
                        SemanticTaskType.TONE_SAFETY_CLASSIFY,
                        List.of(item)
                ),
                new FindingVerifyTaskInput(item, candidate),
                new RemediationTaskInput(
                        item,
                        new ValidatedFindingInput(
                                "finding-1",
                                candidate.candidateRef(),
                                item.itemRef(),
                                item.contentHash(),
                                "DISCOUNT_CLAIM",
                                evidence,
                                false
                        )
                )
        );
    }

    private static List<PushSemanticTaskOutput> outputs() {
        return List.of(
                new ClaimExtractOutput(
                        "claim-extract-v1",
                        List.of(new ClaimItemResult(
                                "item-1",
                                HASH,
                                ItemResultStatus.NO_FINDINGS,
                                List.of(),
                                null
                        ))
                ),
                new LanguageRelationOutput(
                        "language-relation-v1",
                        List.of(new LanguageItemResult(
                                "item-1",
                                HASH,
                                ItemResultStatus.NO_FINDINGS,
                                List.of(),
                                null
                        ))
                ),
                new ToneSafetyOutput(
                        "tone-safety-v1",
                        List.of(new ToneItemResult(
                                "item-1",
                                HASH,
                                ItemResultStatus.NO_FINDINGS,
                                List.of(),
                                null
                        ))
                ),
                new FindingVerifyOutput(
                        "finding-verify-v1",
                        "candidate-1",
                        ItemResultStatus.ABSTAIN,
                        VerificationDecision.ABSTAIN,
                        VerificationReason.INSUFFICIENT_CONTEXT
                ),
                new RemediationPlanOutput(
                        "remediation-plan-v1",
                        List.of(new RemediationItemResult(
                                "candidate-1",
                                ItemResultStatus.COMPLETED,
                                new RemediationSelection(
                                        RemediationStatus.AVAILABLE,
                                        null,
                                        RemediationAction
                                                .VERIFY_OR_REMOVE_CLAIM,
                                        List.of(
                                                SemanticContentField.TITLE
                                        ),
                                        List.of(
                                                RemediationConstraint
                                                        .DO_NOT_AUTO_APPLY
                                        )
                                ),
                                null
                        ))
                )
        );
    }

    private static SemanticContentItem item() {
        return new SemanticContentItem(
                "item-1",
                HASH,
                "ru-RU",
                "promo",
                "android-v1",
                "20% скидка",
                "Только сегодня",
                List.of("HAS_DISCOUNT_CLAIM")
        );
    }
}
