package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.AiMode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CheckType;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.DecisionPolicy;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfilePromptSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileScope;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.Reaction;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushProfileBuilderCompilerTest {

    private final PushProfileBuilderCompiler compiler =
            new PushProfileBuilderCompiler(new ObjectMapper());

    @Test
    void exposesHumanReadableCatalogWithFiveBoundedChecks() {
        var catalog = compiler.catalog();

        assertThat(catalog.presets()).hasSize(4);
        assertThat(catalog.checks())
                .extracting(check -> check.code())
                .containsExactly(CheckType.values());
        assertThat(catalog.checks())
                .filteredOn(check -> check.protectedSetting())
                .singleElement()
                .satisfies(check -> assertThat(check.code())
                        .isEqualTo(CheckType.VERIFICATION));
        assertThat(catalog.promptVariables())
                .containsExactly(
                        "{{title}}",
                        "{{description}}",
                        "{{locale}}",
                        "{{campaign_type}}"
                );
    }

    @Test
    void reportsStableFieldCodesForInvalidDecision() {
        ProfileForm valid = compiler.preset(PresetCode.RECOMMENDED);
        Map<CheckType, Integer> invalidWeights = new LinkedHashMap<>(
                valid.decision().weights()
        );
        invalidWeights.put(CheckType.CLAIMS, 10);
        ProfileForm invalid = copy(
                valid,
                valid.scope(),
                new DecisionPolicy(
                        invalidWeights,
                        90,
                        70,
                        Reaction.REVIEW,
                        AiMode.DECISION
                )
        );

        assertThat(compiler.validate(invalid))
                .extracting(issue -> issue.code())
                .contains(
                        "WEIGHTS_MUST_TOTAL_100",
                        "THRESHOLDS_NOT_MONOTONIC",
                        "SEMANTIC_BUNDLE_NOT_CALIBRATED"
                );
    }

    @Test
    void fingerprintIgnoresOrderOfSetLikeScopeValuesAndMaps() {
        ProfileForm original = compiler.preset(PresetCode.RECOMMENDED);
        ProfileScope reorderedScope = new ProfileScope(
                List.of("SERVICE", "PROMO"),
                List.of("kk-KZ", "ru-RU"),
                List.of("IOS", "ANDROID"),
                List.of("APNS", "FCM")
        );
        ProfileScope forwardScope = new ProfileScope(
                List.of("PROMO", "SERVICE"),
                List.of("ru-RU", "kk-KZ"),
                List.of("ANDROID", "IOS"),
                List.of("FCM", "APNS")
        );
        Map<CheckType, Integer> reversedWeights = new LinkedHashMap<>();
        List.of(CheckType.values()).reversed().forEach(type ->
                reversedWeights.put(type, original.decision().weights().get(type))
        );
        DecisionPolicy reorderedDecision = new DecisionPolicy(
                reversedWeights,
                original.decision().rowThreshold(),
                original.decision().batchThreshold(),
                original.decision().reaction(),
                original.decision().aiMode()
        );

        assertThat(compiler.fingerprint(copy(
                original,
                reorderedScope,
                reorderedDecision
        ))).isEqualTo(compiler.fingerprint(copy(
                original,
                forwardScope,
                original.decision()
        )));
    }

    @Test
    void compiledFingerprintIncludesExactFivePromptDigestsButNotListOrder() {
        ProfileForm form = compiler.preset(PresetCode.RECOMMENDED);
        List<ProfilePromptSnapshot> builtIns = builtInPrompts();
        List<ProfilePromptSnapshot> reversed = builtIns.reversed();

        assertThat(compiler.fingerprint(form, reversed))
                .isEqualTo(compiler.fingerprint(form, builtIns));

        ProfilePromptSnapshot claims = builtIns.getFirst();
        ProfilePromptSnapshot editedClaims = new ProfilePromptSnapshot(
                claims.checkType(),
                PromptSource.DRAFT_VERSION,
                UUID.fromString("50000000-0000-0000-0000-000000000001"),
                1,
                null,
                "a".repeat(64),
                PromptQualityState.NEEDS_CHECK,
                claims.protection()
        );
        java.util.ArrayList<ProfilePromptSnapshot> edited =
                new java.util.ArrayList<>(builtIns);
        edited.set(0, editedClaims);

        assertThat(compiler.fingerprint(form, edited))
                .isNotEqualTo(compiler.fingerprint(form, builtIns));
        assertThat(compiler.compile(form, edited).modelCapabilityProfile())
                .doesNotContainValue("a".repeat(64));
        assertThat(compiler.compile(form, edited).configFingerprint())
                .matches("[0-9a-f]{64}");
    }

    private static List<ProfilePromptSnapshot> builtInPrompts() {
        PushProfilePromptCompiler promptCompiler =
                PushProfilePromptCompilerTest.compiler();
        return List.of(CheckType.values()).stream()
                .map(check -> {
                    SemanticTaskType task = SemanticTaskType.valueOf(
                            check.taskType()
                    );
                    String prompt = promptCompiler.builtInPrompt(task);
                    return new ProfilePromptSnapshot(
                            check,
                            PromptSource.BUILT_IN,
                            null,
                            null,
                            promptCompiler.builtInPromptVersion(task),
                            promptCompiler.digest(prompt),
                            PromptQualityState.NEEDS_CHECK,
                            promptCompiler.protection(task)
                    );
                })
                .toList();
    }

    private static ProfileForm copy(
            ProfileForm source,
            ProfileScope scope,
            DecisionPolicy decision
    ) {
        return new ProfileForm(
                source.schemaVersion(),
                source.name(),
                source.description(),
                source.presetCode(),
                scope,
                source.allowances(),
                source.checkStrictness(),
                decision
        );
    }
}
