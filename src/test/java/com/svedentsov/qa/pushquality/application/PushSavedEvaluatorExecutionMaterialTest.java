package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionContext.EvaluationCommand;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSelector.FamilyExpectation;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSelector.Selection;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPromptMaterialResolver.ResolvedEvaluatorPrompt;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.EvaluationApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticAuthority;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushSavedEvaluatorExecutionMaterialTest {
    private static final UUID PROJECT = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID VERSION = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final String CODE = "CHECK_CLARITY";
    private static final String RAW_PROMPT = "Точный приватный промпт проверки";
    private static final String PROMPT_DIGEST = PushSemanticPromptEnvelopeFactory.rawSha256(RAW_PROMPT);
    private static final EvaluatorRuleGroup FAMILY = EvaluatorRuleGroup.valueOf("STYLE");
    private static final ModelConfiguration MODEL = new ModelConfiguration(new BigDecimal("0.2"), 12288);
    private static final Instant NOW = Instant.parse("2026-09-06T21:00:00Z");
    private static final EvaluatorBinding BINDING = binding(CODE, VERSION);
    private static final PushEvaluatorExecutionMaterial MATERIAL = material(PROJECT, List.of(BINDING));
    private static final SemanticContentItem CONTENT = new SemanticContentItem(
        "row-17", "1".repeat(64), "Заголовок", "Описание", List.of(), List.of());
    private final PushGlobalEvaluatorPromptMaterialResolver prompts = mock(PushGlobalEvaluatorPromptMaterialResolver.class);
    private final PushEvaluatorPromptLineageCompiler compiler = new PushEvaluatorPromptLineageCompiler(prompts);

    @Test
    void roundTripsExactMaterialWithoutProfileIdentityOrRawPrompt() throws Exception {
        var mapper = JsonMapper.builder().findAndAddModules().build();
        String json = mapper.writeValueAsString(MATERIAL);
        var restored = mapper.readValue(json, PushEvaluatorExecutionMaterial.class);
        assertThat(restored).isEqualTo(MATERIAL);
        assertThat(restored.bindings().getFirst().evaluatorVersionId()).isEqualTo(VERSION);
        assertThat(json).doesNotContain("profileId", "publicationId", "publishedAt", RAW_PROMPT);
        assertThat(restored.toString()).doesNotContain(PROMPT_DIGEST, RAW_PROMPT, VERSION.toString());
    }

    @Test
    void defensivelyCopiesBindings() {
        var bindings = new ArrayList<>(List.of(BINDING));
        var material = material(PROJECT, bindings);
        bindings.clear();
        assertThat(material.bindings()).containsExactly(BINDING);
        assertThatThrownBy(() -> material.bindings().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsUnknownContractVersion() {
        assertThatThrownBy(() -> new PushEvaluatorExecutionMaterial("v-next", PROJECT,
            List.of(BINDING), MATERIAL.promptLineage())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsEmptyOrDuplicateEvaluatorBindings() {
        assertThatThrownBy(() -> new PushEvaluatorExecutionMaterial(PushEvaluatorExecutionMaterial.VERSION,
            PROJECT, List.of(), MATERIAL.promptLineage())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> material(PROJECT, List.of(BINDING, BINDING)))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsLineageFromAnotherSavedVersion() {
        assertThatThrownBy(() -> new PushEvaluatorExecutionMaterial(PushEvaluatorExecutionMaterial.VERSION,
            PROJECT, List.of(binding(CODE, UUID.randomUUID())), MATERIAL.promptLineage()))
            .isInstanceOf(IllegalArgumentException.class).hasMessage("Evaluator material binding lineage changed");
    }

    @Test
    void adaptsExistingPublicationWithoutLosingItsExactBindings() {
        assertThat(PushEvaluatorExecutionMaterial.fromPublication(publication()))
            .isEqualTo(MATERIAL);
        assertThat(publication().profileVersion()).isEqualTo(17);
    }

    @Test
    void resolvesSavedVersionAndSinglePromptWithoutPublication() {
        stubResolved();
        var resolved = compiler.resolveMaterials(PROJECT, MATERIAL, List.of(input())).block();
        assertThat(resolved).singleElement().satisfies(value -> {
            assertThat(value.binding()).isEqualTo(BINDING);
            assertThat(value.instruction().modelConfiguration()).isEqualTo(MODEL);
            assertThat(value.instruction().rawInstruction()).isEqualTo(RAW_PROMPT);
        });
        assertThat(compiler.resolveInstruction(PROJECT, MATERIAL, CODE).block())
            .isEqualTo(resolved.getFirst().instruction());
        verify(prompts).resolve(CODE, VERSION);
        verifyNoMoreInteractions(prompts);
    }

    @Test
    void publicationAndEquivalentSavedMaterialShareOnlyTheExactProjectScopedCache() {
        stubResolved();
        compiler.resolveEvaluator(PROJECT, publication(), CODE).block();
        compiler.resolveInstruction(PROJECT, MATERIAL, CODE).block();
        UUID otherProject = UUID.randomUUID();
        compiler.resolveInstruction(otherProject, material(otherProject, List.of(BINDING)), CODE).block();
        verify(prompts, times(2)).resolve(CODE, VERSION);
    }

    @Test
    void rejectsCrossProjectEvenAfterCacheWasWarmed() {
        stubResolved();
        compiler.resolveInstruction(PROJECT, MATERIAL, CODE).block();
        StepVerifier.create(compiler.resolveInstruction(UUID.randomUUID(), MATERIAL, CODE))
            .expectErrorMessage("Evaluator execution material project changed").verify();
        StepVerifier.create(compiler.resolveMaterials(UUID.randomUUID(), MATERIAL, List.of(input())))
            .expectErrorMessage("Evaluator execution material project changed").verify();
        verify(prompts).resolve(CODE, VERSION);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void cachedMaterialCannotHideTamperedPromptCoordinates(boolean changeDigest) {
        stubResolved();
        compiler.resolveInstruction(PROJECT, MATERIAL, CODE).block();
        var tampered = new EvaluatorBinding(CODE, FAMILY.name(), CONFIGURABLE_EVALUATOR_EXECUTE,
            VERSION, 7, BINDING.definitionDigest(), changeDigest ? BINDING.promptVersion() : "tampered-version",
            changeDigest ? "b".repeat(64) : PROMPT_DIGEST, RuntimeConfiguration.DEFAULT_LLM);
        // The legacy binding digest does not include these two prompt fields.
        var changed = new PushEvaluatorExecutionMaterial(PushEvaluatorExecutionMaterial.VERSION,
            PROJECT, List.of(tampered), MATERIAL.promptLineage());
        StepVerifier.create(compiler.resolveInstruction(PROJECT, changed, CODE))
            .expectErrorMessage("Exact evaluator execution binding changed").verify();
        StepVerifier.create(compiler.resolveMaterials(PROJECT, changed, List.of(input())))
            .expectErrorMessage("Exact evaluator execution binding changed").verify();
        verify(prompts, times(2)).resolve(CODE, VERSION);
    }

    @Test
    void missingExactVersionIsAnErrorAndFailedCacheEntryCanRecover() {
        when(prompts.resolve(CODE, VERSION)).thenReturn(Mono.empty());
        StepVerifier.create(compiler.resolveInstruction(PROJECT, MATERIAL, CODE))
            .expectErrorMessage("Exact evaluator prompt is unavailable").verify();
        stubResolved();
        assertThat(compiler.resolveInstruction(PROJECT, MATERIAL, CODE).block()).isNotNull();
        verify(prompts, times(2)).resolve(CODE, VERSION);
    }

    @Test
    void rejectsWrongResolvedVersionWithoutLatestFallback() {
        var wrong = resolved();
        when(prompts.resolve(CODE, VERSION)).thenReturn(Mono.just(new ResolvedEvaluatorPrompt(
            CODE, UUID.randomUUID(), 7, PROMPT_DIGEST, wrong.modelBinding(), MODEL,
            RuntimeConfiguration.DEFAULT_LLM, wrong.instruction())));
        StepVerifier.create(compiler.resolveInstruction(PROJECT, MATERIAL, CODE))
            .expectErrorMessage("Evaluator prompt version changed").verify();
        verifyNoMoreInteractionsAfterResolve();
    }

    @Test
    void rejectsChangedCompositePromptDigest() {
        stubResolved();
        var changed = new PushEvaluatorExecutionMaterial(PushEvaluatorExecutionMaterial.VERSION,
            PROJECT, List.of(BINDING), EvaluatorPromptLineage.materialized(List.of(BINDING), "b".repeat(64)));
        StepVerifier.create(compiler.resolveMaterials(PROJECT, changed, List.of(input())))
            .expectErrorMessage("Evaluator prompt lineage changed").verify();
    }

    @Test
    void deterministicMarkerCannotMaterializeAModelPrompt() {
        var marker = new PushEvaluatorExecutionMaterial(PushEvaluatorExecutionMaterial.VERSION, PROJECT,
            List.of(BINDING), EvaluatorPromptLineage.noSemanticMaterial(List.of(BINDING)));
        StepVerifier.create(compiler.resolveInstruction(PROJECT, marker, CODE))
            .expectErrorMessage("Evaluator prompt lineage is unavailable").verify();
        verifyNoInteractions(prompts);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void standalonePlanningPreservesVersionOwnedModelLimitRegardlessOfSharedFlag(boolean enabled) {
        stubResolved();
        var result = new PushConfigurableEvaluatorSharedCallPlanner(compiler, enabled)
            .plan(command(), List.of(input())).block();
        assertThat(command().evaluatorPublication()).isNull();
        assertThat(result.calls()).hasSize(1);
        assertThat(result.resolvedInference()).hasSize(1);
        assertThat(result.resolvedInference().get(input().evaluatorVersion()).maxOutputTokens()).isEqualTo(12288);
        assertThat(result.resolvedInference().get(input().evaluatorVersion()).options().temperature()).isEqualTo(0.2d);
    }

    @Test
    void commandRejectsMixedPublicationAndStandaloneMaterial() {
        assertThatThrownBy(() -> command(PROJECT, MATERIAL.executionPlan(), publication(), MATERIAL))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void commandRejectsCrossProjectMaterial() {
        assertThatThrownBy(() -> command(UUID.randomUUID(), MATERIAL.executionPlan(), null, MATERIAL))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void commandRejectsDifferentExecutionPlan() {
        var other = material(PROJECT, List.of(binding("CHECK_POLITENESS", UUID.randomUUID())));
        assertThatThrownBy(() -> command(PROJECT, other.executionPlan(), null, MATERIAL))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void standaloneCommandRequiresExactlyOneVersion() {
        var multiple = material(PROJECT, List.of(BINDING, binding("CHECK_POLITENESS", UUID.randomUUID())));
        assertThatThrownBy(() -> command(PROJECT, multiple.executionPlan(), null, multiple))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void commandRejectsTaskPinsFromDifferentPromptLineage(boolean changeDigest) {
        var original = command();
        var pins = original.taskVersions().get(CONFIGURABLE_EVALUATOR_EXECUTE);
        var changed = new PushSemanticBatchVersions(pins.evaluationProfileVersion(),
            changeDigest ? pins.promptVersion() : "stale-prompt-v1",
            changeDigest ? "b".repeat(64) : pins.promptDigest(), pins.rubricVersion(), pins.rubricDigest(),
            pins.outputSchemaVersion(), pins.outputSchemaDigest(), pins.modelCapabilityProfileVersion(),
            pins.modelFingerprint(), pins.sanitizerVersion(), pins.referenceSnapshotVersion(), null);
        assertThatThrownBy(() -> new EvaluationCommand(original.projectId(), original.runId(),
            original.rowEvaluationId(), original.approvalId(), original.configFingerprint(), original.item(),
            Map.of(CONFIGURABLE_EVALUATOR_EXECUTE, changed), original.retentionDeadline(),
            original.semanticCachePolicy(), original.evaluationSubjectType(), original.evaluationSubjectId(),
            original.executionPlan(), null, MATERIAL, Map.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void resolutionFailureStopsExecutionBeforePlanningOrReserving() {
        when(prompts.resolve(CODE, VERSION)).thenReturn(Mono.error(new IllegalStateException("Version unavailable")));
        var planner = mock(PushSemanticStagePlanner.class);
        var attempts = mock(PushSemanticStageAttemptExecutor.class);
        var results = mock(PushSemanticStageResultReadPort.class);
        var progress = mock(PushEvaluatorProgressProjectionPort.class);
        var service = new PushConfigurableEvaluatorExecutionService(planner, attempts, results,
            mock(PushSemanticOutputValidator.class), mock(PushEvidenceGroundingValidator.class),
            new PushConfigurableEvaluatorDeterministicEngine(),
            new PushConfigurableEvaluatorSharedCallPlanner(compiler, false), progress);
        StepVerifier.create(service.evaluate(command(), selection(input()), PushSemanticPlanningBudget.startAt(NOW)))
            .expectErrorMessage("Version unavailable").verify();
        verifyNoInteractions(planner, attempts, results, progress);
    }

    @ParameterizedTest
    @EnumSource(SemanticAuthority.class)
    void executionCannotPromoteSavedVersionToDecisionAuthority(SemanticAuthority requested) {
        stubResolved();
        var planner = mock(PushSemanticStagePlanner.class);
        var attempts = mock(PushSemanticStageAttemptExecutor.class);
        var results = mock(PushSemanticStageResultReadPort.class);
        var progress = mock(PushEvaluatorProgressProjectionPort.class);
        var context = org.mockito.ArgumentCaptor.forClass(PushSemanticStagePlanner.PlanningContext.class);
        var budget = PushSemanticPlanningBudget.startAt(NOW);
        when(planner.planConfigurableEvaluatorStages(context.capture(), any(), any(), any(), any()))
            .thenReturn(new PushSemanticStagePlanner.StagePlan(PushSemanticStagePlanner.VERSION,
                List.of(), List.of(), budget.snapshot()));
        var service = new PushConfigurableEvaluatorExecutionService(planner, attempts, results,
            mock(PushSemanticOutputValidator.class), mock(PushEvidenceGroundingValidator.class),
            new PushConfigurableEvaluatorDeterministicEngine(),
            new PushConfigurableEvaluatorSharedCallPlanner(compiler, false), progress);

        var evaluated = service.evaluate(command(), selection(input()), budget, requested).block();

        assertThat(evaluated.semantic().authority()).isEqualTo(SemanticAuthority.ADVISORY);
        assertThat(context.getValue().resolvedInference().get(input().evaluatorVersion()).maxOutputTokens())
            .isEqualTo(12288);
        verify(planner, never()).materialize(any());
        verifyNoInteractions(attempts, results, progress);
    }

    @Test
    void rejectsWrongSelectedVersionBeforePlanningOrBudgetReservation() {
        var planner = mock(PushSemanticStagePlanner.class);
        var attempts = mock(PushSemanticStageAttemptExecutor.class);
        var shared = mock(PushConfigurableEvaluatorSharedCallPlanner.class);
        var service = new PushConfigurableEvaluatorExecutionService(planner, attempts,
            mock(PushSemanticStageResultReadPort.class), mock(PushSemanticOutputValidator.class),
            mock(PushEvidenceGroundingValidator.class), new PushConfigurableEvaluatorDeterministicEngine(),
            shared, mock(PushEvaluatorProgressProjectionPort.class));
        var exact = input();
        var changed = new ConfigurableEvaluatorTaskInput(FAMILY, "evaluator-version:" + VERSION + ":8",
            exact.items(), null, RuntimeConfiguration.DEFAULT_LLM);
        StepVerifier.create(service.evaluate(command(), selection(changed), PushSemanticPlanningBudget.startAt(NOW)))
            .expectErrorMessage("Saved-version selection changed").verify();
        verifyNoInteractions(planner, attempts, shared);
    }

    private void stubResolved() {
        when(prompts.resolve(CODE, VERSION)).thenReturn(Mono.just(resolved()));
    }

    private void verifyNoMoreInteractionsAfterResolve() {
        verify(prompts).resolve(CODE, VERSION);
        verifyNoMoreInteractions(prompts);
    }

    private static ResolvedEvaluatorPrompt resolved() {
        return new ResolvedEvaluatorPrompt(CODE, VERSION, 7, PROMPT_DIGEST,
            new ModelBinding(ModelBindingMode.PROJECT_DEFAULT, null, "model-binding-v1"),
            MODEL, RuntimeConfiguration.DEFAULT_LLM,
            new ProfileTaskInstruction(CONFIGURABLE_EVALUATOR_EXECUTE, BINDING.promptVersion(),
                RAW_PROMPT, null, PROMPT_DIGEST, MODEL));
    }

    private static EvaluatorBinding binding(String code, UUID version) {
        return new EvaluatorBinding(code, FAMILY.name(), CONFIGURABLE_EVALUATOR_EXECUTE, version,
            7, "a".repeat(64), "global-evaluator-version:" + version + ":7",
            PROMPT_DIGEST, RuntimeConfiguration.DEFAULT_LLM);
    }

    private static PushEvaluatorExecutionMaterial material(UUID project, List<EvaluatorBinding> bindings) {
        return new PushEvaluatorExecutionMaterial(PushEvaluatorExecutionMaterial.VERSION, project,
            bindings, EvaluatorPromptLineage.materialized(bindings, PROMPT_DIGEST));
    }

    private static Publication publication() {
        return new Publication(PushEvaluatorProfileContracts.PUBLICATION_VERSION, PROJECT,
            UUID.fromString("20000000-0000-4000-8000-000000000001"), 17, List.of(BINDING),
            MATERIAL.executionPlan().digest(), NOW,
            new PushEvaluatorProfileContracts.RuntimeConfiguration(PushEvaluatorProfileContracts.RUNTIME_CONFIGURATION_VERSION,
                UUID.fromString("30000000-0000-4000-8000-000000000001"), PushEvaluationProfileSchemaCatalog.CURRENT,
                "c".repeat(64), "ADVISORY", null, MATERIAL.promptLineage()));
    }

    private static ConfigurableEvaluatorTaskInput input() {
        return new ConfigurableEvaluatorTaskInput(FAMILY, "evaluator-version:" + VERSION + ":7",
            List.of(new ConfigurableEvaluatorItem("evaluator:check_clarity", CONTENT.contentHash(),
                EvaluatorRuleCode.of(CODE, FAMILY), CONTENT,
                List.of(new EvidenceSpan(SemanticContentField.TITLE, 0,
                    CONTENT.title().codePointCount(0, CONTENT.title().length()), CONTENT.title())))),
            null, RuntimeConfiguration.DEFAULT_LLM);
    }

    private static Selection selection(ConfigurableEvaluatorTaskInput input) {
        return new Selection(EvaluationApplicability.APPLICABLE, Set.of(CODE),
            List.of(new FamilyExpectation(FAMILY, List.of(EvaluatorRuleCode.of(CODE, FAMILY)), true)),
            List.of(input));
    }

    private static EvaluationCommand command() {
        return command(PROJECT, MATERIAL.executionPlan(), null, MATERIAL);
    }

    private static EvaluationCommand command(UUID project, PushEvaluatorExecutionPlan plan,
                                             Publication publication, PushEvaluatorExecutionMaterial material) {
        UUID run = UUID.fromString("40000000-0000-4000-8000-000000000001");
        return new EvaluationCommand(project, run, UUID.randomUUID(), UUID.randomUUID(), "d".repeat(64), CONTENT,
            Map.of(CONFIGURABLE_EVALUATOR_EXECUTE, new PushSemanticBatchVersions("evaluator-version:"+VERSION+":7",
                MATERIAL.promptLineage().promptVersion(), PROMPT_DIGEST, "rubric-v1", "e".repeat(64),
                "output-v1", "f".repeat(64), "capability-v1", "a".repeat(64), "sanitizer-v1", "reference-v1",
                PushSemanticResolvedInferenceManifest.resolve(CONFIGURABLE_EVALUATOR_EXECUTE, MODEL))),
            NOW.plusSeconds(3600), SemanticCachePolicy.ALLOW_REUSE,
            PushSemanticBatchAccess.EvaluationSubjectType.BATCH_RUN, run, plan, publication, material, Map.of());
    }
}
