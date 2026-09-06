package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ValidationState;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushEvaluatorVersionBindingResolverTest {

    private static final UUID PROJECT_ID = id("project");
    private static final UUID VERSION_ID = id("global-version");
    private static final String CODE = "TOV_TITLE_LENGTH";

    @Test
    void pinsTheExactActiveGlobalVersion() {
        Fixture fixture = fixture(LifecycleState.ACTIVE, Set.of());

        var result = fixture.resolver.resolve(
            PROJECT_ID,
            draft(List.of(new EvaluatorSelection(
                CODE, VERSION_ID, Map.of(), Map.of(), true
            ))),
            "publisher"
        ).block();

        assertThat(result).containsOnlyKeys(CODE);
        assertThat(result.get(CODE).evaluatorVersionId())
            .isEqualTo(VERSION_ID);
        assertThat(result.get(CODE).familyCode())
            .isEqualTo("TONE_OF_VOICE");
        assertThat(result.get(CODE).definitionRevision()).isEqualTo(7);
    }

    @Test
    void doesNotFallBackWhenExactGlobalVersionIsMissing() {
        PushGlobalEvaluatorPort port = mock(PushGlobalEvaluatorPort.class);
        when(port.findVersion(CODE, VERSION_ID)).thenReturn(Mono.empty());

        assertThatThrownBy(() -> new PushEvaluatorVersionBindingResolver(port)
            .resolve(
                PROJECT_ID,
                draft(List.of(new EvaluatorSelection(
                    CODE, VERSION_ID, Map.of(), Map.of(), true
                ))),
                "publisher"
            ).block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_EVALUATOR_VERSION_BINDING_UNAVAILABLE");
    }

    @Test
    void rejectsInactiveGlobalDefinition() {
        Fixture fixture = fixture(LifecycleState.DRAFT, Set.of());

        assertThatThrownBy(() -> fixture.resolver.resolve(
            PROJECT_ID,
            draft(List.of(new EvaluatorSelection(
                CODE, VERSION_ID, Map.of(), Map.of(), true
            ))),
            "publisher"
        ).block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_EVALUATOR_DEFINITION_NOT_ACTIVE");
    }

    @Test
    void requiresExactProjectReferencesDeclaredByGlobalVersion() {
        Fixture fixture = fixture(
            LifecycleState.ACTIVE,
            Set.of(ReferenceType.PRODUCT_CATALOG)
        );

        assertThatThrownBy(() -> fixture.resolver.resolve(
            PROJECT_ID,
            draft(List.of(new EvaluatorSelection(
                CODE, VERSION_ID, Map.of(), Map.of(), true
            ))),
            "publisher"
        ).block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PROFILE_EVALUATOR_REFERENCE_BINDINGS_INCOMPLETE");
    }

    @Test
    void requiresAtLeastOneExplicitEvaluatorBinding() {
        Fixture fixture = fixture(LifecycleState.ACTIVE, Set.of());

        assertThatThrownBy(() -> fixture.resolver.resolve(
            PROJECT_ID,
            draft(List.of()),
            "publisher"
        ).block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PROFILE_EVALUATORS_REQUIRED");
    }

    private static Fixture fixture(
        LifecycleState lifecycle,
        Set<ReferenceType> requiredReferences
    ) {
        PushGlobalEvaluatorPort port = mock(PushGlobalEvaluatorPort.class);
        StoredGlobalEvaluatorDefinition definition = mock(
            StoredGlobalEvaluatorDefinition.class
        );
        when(definition.evaluatorCode()).thenReturn(CODE);
        when(definition.familyCode()).thenReturn("TONE_OF_VOICE");
        when(definition.lifecycleState()).thenReturn(lifecycle);
        when(definition.definitionRevision()).thenReturn(7L);
        GlobalEvaluatorContent content = mock(GlobalEvaluatorContent.class);
        when(content.requiredReferenceTypes()).thenReturn(requiredReferences);
        StoredGlobalEvaluatorVersion version = mock(StoredGlobalEvaluatorVersion.class);
        when(version.definition()).thenReturn(definition);
        when(version.versionId()).thenReturn(VERSION_ID);
        when(version.version()).thenReturn(22);
        when(version.promptDigest()).thenReturn("a".repeat(64));
        when(version.content()).thenReturn(content);
        when(version.runtimeConfiguration()).thenReturn(
            com.svedentsov.qa.pushquality.domain
                .PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
        );
        when(port.findVersion(CODE, VERSION_ID)).thenReturn(Mono.just(version));
        return new Fixture(port, new PushEvaluatorVersionBindingResolver(port));
    }

    private static ProfileDraft draft(List<EvaluatorSelection> selections) {
        ConfigurableProfileForm source = PushProfileCatalogContracts
            .recommendedPreset();
        ConfigurableProfileForm form = new ConfigurableProfileForm(
            source.schemaVersion(),
            source.name(),
            source.description(),
            source.preset(),
            selections
        );
        return new ProfileDraft(
            id("draft"), PROJECT_ID, id("family"), null, null, DraftStatus.DRAFT, 1,
            form, ValidationState.VALID, List.of(), "3".repeat(64),
            "publisher", Instant.EPOCH, "publisher", Instant.EPOCH
        );
    }

    private static UUID id(String seed) {
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    private record Fixture(
        PushGlobalEvaluatorPort port,
        PushEvaluatorVersionBindingResolver resolver
    ) {
    }
}
