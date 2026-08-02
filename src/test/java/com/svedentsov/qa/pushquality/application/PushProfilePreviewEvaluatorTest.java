package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ContentAllowances;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .PresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ValidationState;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .DifferenceDirection;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewMode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushProfilePreviewEvaluatorTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID DRAFT_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID PREVIEW_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW =
            Instant.parse("2026-08-02T15:00:00Z");

    private final PushProfileBuilderCompiler compiler =
            new PushProfileBuilderCompiler(new ObjectMapper());
    private final PushProfilePreviewCatalog catalog =
            new PushProfilePreviewCatalog();
    private final PushProfilePreviewEvaluator evaluator =
            new PushProfilePreviewEvaluator(
                    new PushDeterministicRuleEngine(List.of())
            );

    @Test
    void explainsCurrentSettingsAndDifferenceFromThePresetBase() {
        ProfileForm base = compiler.preset(PresetCode.RECOMMENDED);
        ProfileForm current = withAllowances(
                base,
                new ContentAllowances(false, false, true, false)
        );
        var example = catalog.find("promo-deadline").orElseThrow();

        var result = evaluator.evaluate(
                PREVIEW_ID,
                draft(current),
                base,
                PreviewMode.SYNTHETIC,
                example,
                example.source().title(),
                example.source().description(),
                NOW,
                null,
                null
        );

        assertThat(result.source()).isEqualTo(example.source());
        assertThat(result.expectedFindings()).hasSize(2);
        assertThat(result.findings())
                .extracting(finding -> finding.code())
                .contains("DISCOUNT_PRESENT", "LIMITED_URGENCY_PRESENT");
        assertThat(result.settingEffects())
                .extracting(effect -> effect.settingPath())
                .contains(
                        "allowances.discountsAllowed",
                        "allowances.limitedUrgencyAllowed"
                );
        assertThat(result.differenceFromBase().direction())
                .isEqualTo(DifferenceDirection.MORE_ATTENTION);
        assertThat(result.score()).isLessThan(100);
        assertThat(result.aiPromptExecution()).isFalse();
    }

    @Test
    void privateResultNeverEchoesTheSubmittedSource() {
        ProfileForm form = compiler.preset(PresetCode.RECOMMENDED);
        Instant deletedAt = NOW.plusSeconds(1);

        var result = evaluator.evaluate(
                PREVIEW_ID,
                draft(form),
                form,
                PreviewMode.PRIVATE,
                null,
                "Секретный заголовок",
                "Секретное описание",
                deletedAt,
                NOW.plusSeconds(3_600),
                deletedAt
        );

        assertThat(result.source()).isNull();
        assertThat(result.syntheticExampleId()).isNull();
        assertThat(result.expectedFindings()).isEmpty();
        assertThat(result.privateInput()).isNotNull();
        assertThat(result.privateInput().encrypted()).isTrue();
        assertThat(result.privateInput().deletedAt()).isEqualTo(deletedAt);
        assertThat(result.toString())
                .doesNotContain("Секретный заголовок")
                .doesNotContain("Секретное описание");
    }

    private static ProfileForm withAllowances(
            ProfileForm source,
            ContentAllowances allowances
    ) {
        return new ProfileForm(
                source.schemaVersion(),
                source.name(),
                source.description(),
                source.presetCode(),
                source.scope(),
                allowances,
                source.checkStrictness(),
                source.decision()
        );
    }

    private static ProfileDraft draft(ProfileForm form) {
        return new ProfileDraft(
                DRAFT_ID,
                PROJECT_ID,
                UUID.fromString(
                        "40000000-0000-0000-0000-000000000001"
                ),
                null,
                DraftStatus.DRAFT,
                7,
                form,
                ValidationState.DIRTY,
                List.of(),
                null,
                "owner-id",
                NOW,
                "owner-id",
                NOW
        );
    }
}
