package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.ForbiddenCapability;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.RubricDefinition;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.RubricRegistrySnapshot;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Prompt-free semantic contract registry.
 *
 * <p>Natural-language evaluator instructions are immutable stored prompt
 * versions managed through the Push Quality UI. This registry retains only
 * machine-readable output boundaries and the frozen lineage identities needed
 * to read already persisted runs and prompt versions.</p>
 */
@Component
public final class PushSemanticRubricRegistry {

    private static final List<ForbiddenCapability> COMMON_FORBIDDEN = List.of(
            ForbiddenCapability.SCORE,
            ForbiddenCapability.SEVERITY,
            ForbiddenCapability.HARD_GATE,
            ForbiddenCapability.ROW_VERDICT,
            ForbiddenCapability.BATCH_VERDICT,
            ForbiddenCapability.FREE_TEXT_REMEDIATION,
            ForbiddenCapability.REWRITTEN_CONTENT,
            ForbiddenCapability.TOOL_CALL,
            ForbiddenCapability.CHAIN_OF_THOUGHT,
            ForbiddenCapability.SELF_REPORTED_CONFIDENCE,
            ForbiddenCapability.POLICY_LOOKUP,
            ForbiddenCapability.INVENTED_FACT
    );

    private final Map<SemanticTaskType, RubricDefinition> definitions;
    private final RubricRegistrySnapshot snapshot;

    public PushSemanticRubricRegistry() {
        EnumMap<SemanticTaskType, RubricDefinition> values =
                new EnumMap<>(SemanticTaskType.class);
        register(values, definition(
                SemanticTaskType.CLAIM_EXTRACT,
                "claim-extract-prompt-v17",
                "claim-extract-rubric-v17",
                "claim-extract-v1",
                List.of(
                        "ITEM_RESULT",
                        "RESULT_STATUS",
                        "CLAIM_TYPE",
                        "CONTENT_FIELD",
                        "EVIDENCE_SPAN",
                        "EXACT_EXCERPT",
                        "EXPLICIT_LITERAL",
                        "RATIONALE_CODE"
                ),
                "f238d94b84deea9995be5cabc61137187f8098ae8370fea06cd2756d7e28a5d2"
        ));
        register(values, definition(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                "language-relation-prompt-v18",
                "language-relation-rubric-v18",
                "language-relation-v1",
                List.of(
                        "ITEM_RESULT",
                        "RESULT_STATUS",
                        "ORDINAL_DIMENSION",
                        "ORDINAL_VALUE",
                        "RULE_CODE",
                        "CONTENT_FIELD",
                        "EVIDENCE_SPAN",
                        "EXACT_EXCERPT",
                        "RATIONALE_CODE"
                ),
                "97a730b66326fecf0824be3bfc3be8734edeeb3b6dd5cb30968c2a12b5a5d1d8"
        ));
        register(values, definition(
                SemanticTaskType.TONE_SAFETY_CLASSIFY,
                "tone-safety-prompt-v19",
                "tone-safety-rubric-v19",
                "tone-safety-v1",
                List.of(
                        "ITEM_RESULT",
                        "RESULT_STATUS",
                        "TONE_CATEGORY",
                        "CONTENT_FIELD",
                        "EVIDENCE_SPAN",
                        "EXACT_EXCERPT",
                        "RATIONALE_CODE"
                ),
                "ef0e0044f721f71c2b531667a77027cae87179145113159a7ef4dc98ef44ddac"
        ));
        register(values, definition(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                "configurable-evaluator-prompt-v2",
                "configurable-evaluator-rubric-v2",
                "configurable-evaluator-v1",
                List.of(
                        "EVALUATOR_RULE_FAMILY",
                        "EVALUATOR_RULE_CODE",
                        "EVALUATOR_OUTCOME",
                        "EVALUATOR_REASON_CODE",
                        "CONTENT_FIELD",
                        "EVIDENCE_SPAN",
                        "EXACT_EXCERPT",
                        "RATIONALE_CODE",
                        "ABSTAIN_REASON"
                ),
                "eea86635d575e19f1bc4dc6b2b153c2ccba5aab4cba719b84b2df14dbf8c9f96"
        ));
        register(values, definition(
                SemanticTaskType.FINDING_VERIFY,
                "finding-verify-prompt-v11",
                "finding-verify-rubric-v11",
                "finding-verify-v1",
                List.of(
                        "CANDIDATE_RESULT",
                        "VERIFICATION_STATUS",
                        "REASON_CODE",
                        "EVIDENCE_SUPPORT_STATUS"
                ),
                "b25e17bd9ad5782dc18bf400af6e8792287f792cd9ca94b4e91ed9bba029d2e9"
        ));
        register(values, definition(
                SemanticTaskType.REMEDIATION_PLAN,
                "remediation-plan-prompt-v4",
                "remediation-plan-rubric-v4",
                "remediation-plan-v1",
                List.of(
                        "CANDIDATE_RESULT",
                        "REMEDIATION_STATUS",
                        "REASON_CODE",
                        "ACTION_CODE",
                        "TARGET_FIELD",
                        "CONSTRAINT_CODE"
                ),
                "9e0e42de48b8d8030161a24cdf89002d2d16c67a8a989377914165cc31bf3b56"
        ));
        definitions = Map.copyOf(values);
        snapshot = RubricRegistrySnapshot.create(List.copyOf(values.values()));
    }

    public RubricDefinition require(SemanticTaskType taskType) {
        RubricDefinition definition = definitions.get(
                Objects.requireNonNull(taskType, "taskType")
        );
        if (definition == null) {
            throw new IllegalArgumentException(
                    "semantic rubric is not registered"
            );
        }
        return definition;
    }

    public RubricRegistrySnapshot snapshot() {
        return snapshot;
    }

    private static RubricDefinition definition(
            SemanticTaskType taskType,
            String promptVersion,
            String rubricVersion,
            String outputContractVersion,
            List<String> allowedOutputConcepts,
            String persistedRubricDigest
    ) {
        return RubricDefinition.create(
                taskType,
                promptVersion,
                rubricVersion,
                outputContractVersion,
                allowedOutputConcepts,
                COMMON_FORBIDDEN,
                persistedRubricDigest
        );
    }

    private static void register(
            Map<SemanticTaskType, RubricDefinition> values,
            RubricDefinition definition
    ) {
        RubricDefinition previous = values.putIfAbsent(
                definition.taskType(),
                definition
        );
        if (previous != null) {
            throw new IllegalStateException(
                    "duplicate semantic rubric definition"
            );
        }
    }
}
