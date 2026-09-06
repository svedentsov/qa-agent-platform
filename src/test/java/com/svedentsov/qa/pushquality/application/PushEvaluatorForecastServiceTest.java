package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorForecastPort.Population;
import com.svedentsov.qa.pushquality.application.PushEvaluatorForecastPort.Price;
import com.svedentsov.qa.pushquality.application.PushEvaluatorForecastPort.Source;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ValidationState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticFixture.*;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/**
 * Actual material compiler, input resolver, selector and prompt tokenizer; no execution ports.
 */
class PushEvaluatorForecastServiceTest {
    private final PushEvaluatorDiagnosticFixture fixture = new PushEvaluatorDiagnosticFixture();
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PushPermissionPort permissions = mock(PushPermissionPort.class);
    private final PushProfileDraftPort drafts = mock(PushProfileDraftPort.class);
    private final PushEvaluatorForecastPort population = mock(PushEvaluatorForecastPort.class);
    private final PushArtifactStorePort artifacts = mock(PushArtifactStorePort.class);
    private final PushProjectDictionaryPort dictionaries = mock(PushProjectDictionaryPort.class);
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final PushEvaluatorForecastService service = new PushEvaluatorForecastService(projects, permissions, drafts,
        fixture.catalog, fixture.factory, population, artifacts, new PushEvaluatorProjectReferenceResolver(dictionaries),
        new PushConfigurableEvaluatorSelector(), new PushSemanticPromptEnvelopeFactory(fixture.contracts), mapper);
    private final Instant from = Instant.now().minusSeconds(3600), to = Instant.now();
    private final NormalizedContent content = new NormalizedContent("Синтетический заголовок", "Синтетический текст", null, null);
    private ProfileDraft draft;

    @BeforeEach
    void setup() {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor("reader-id", java.util.Optional.ofNullable("reader"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED)));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        var preset = PushProfileCatalogContracts.recommendedPreset();
        var form = new ConfigurableProfileForm(preset.schemaVersion(), "Forecast test", "Synthetic input only",
            preset.preset(), List.of(new EvaluatorSelection(
            CODE, VERSION, Map.of(), Map.of(), true
        )));
        draft = new ProfileDraft(id(10), PROJECT, id(11), null, null, DraftStatus.DRAFT, 3, form, ValidationState.DIRTY,
            List.of(), null, "reader", from, "reader", from);
        when(drafts.findDraft(PROJECT, id(10))).thenReturn(Mono.just(draft));
        sample(1, List.of(source(20, true)));
        when(artifacts.readNormalizedRow(eq(PROJECT), any(), any())).thenReturn(Mono.just(content));
        when(population.price(anyString(), anyString(), eq("USD"), any())).thenReturn(Mono.empty());
    }

    private Source source(int row, boolean available) {
        return new Source(id(19), id(row), id(row + 100), PushContentFingerprints.normalizedContentHash(content), null, available);
    }

    private void sample(long total, List<Source> sources) {
        when(population.population(eq(PROJECT), eq(from), eq(to), any(), eq(100))).thenAnswer(call ->
            Mono.just(new Population(PROJECT, call.getArgument(3), total, sources)));
    }

    private com.svedentsov.qa.pushquality.domain.PushEvaluatorForecastContracts.Forecast read() {
        return service.forecast(PROJECT, CODE, VERSION, id(10), 3, from, to, 100).block();
    }

    @Test
    void prospectiveInputAndTokenProjectionUsesOriginArtifactWithoutDispatchOrWrites() throws Exception {
        var result = read();
        assertThat(result.coverage().state()).isEqualTo("READY");
        assertThat(result.coverage().applicableRows()).isEqualTo(1);
        assertThat(result.calls().physicalCallsUpperBound()).isEqualTo(1);
        assertThat(result.tokens().estimatedInputTokens()).isPositive();
        assertThat(result.tokens().maximumOutputTokens()).isEqualTo(12288);
        assertThat(result.cost().state()).isEqualTo("PRICE_UNAVAILABLE");
        assertThat(result.cost().estimatedMinimum()).isNull();
        assertThat(result.selection().draftRevision()).isEqualTo(3);
        assertThat(result.modelInvoked() || result.budgetReserved() || result.releaseEvidenceCreated()).isFalse();
        verify(artifacts).readNormalizedRow(PROJECT, id(19), id(120));
        verifyNoMoreInteractions(artifacts);
        verify(drafts, times(2)).findDraft(PROJECT, id(10));
        verifyNoMoreInteractions(drafts);
        assertThat(mapper.writeValueAsString(result)).doesNotContain(content.title(), content.description(), PROMPT);
    }

    @Test
    void noDataAndUnavailableOrUnscannedRowsNeverBecomeZeroCoverage() {
        sample(0, List.of());
        assertThat(read().coverage().state()).isEqualTo("NO_DATA");
        assertThat(read().coverage().minimumPercent()).isNull();
        sample(10, List.of(source(20, true), source(21, false)));
        var coverage = read().coverage();
        assertThat(coverage.state()).isEqualTo("PARTIAL");
        assertThat(coverage.unknownRows()).isEqualTo(1);
        assertThat(coverage.unscannedRows()).isEqualTo(8);
        assertThat(coverage.minimumPercent()).isEqualByComparingTo("10");
        assertThat(coverage.maximumPercent()).isEqualByComparingTo("100");
    }

    @Test
    void changingTargetApplicabilityRecomputesTheSameInputRatherThanCountingOldExecutions() {
        var first = read();
        var runtime = RuntimeConfiguration.DEFAULT_LLM;
        when(fixture.version.runtimeConfiguration()).thenReturn(new RuntimeConfiguration(runtime.configurationVersion(), runtime.mechanism(),
            runtime.inputs(), runtime.output(), runtime.failureAction(), new ApplicabilityPolicy(ApplicabilityPolicy.VERSION,
            List.of(new ApplicabilityCondition("title", ApplicabilityOperator.EQUALS, List.of("Другой заголовок"))))));
        var second = read();
        assertThat(second.populationFingerprint()).isEqualTo(first.populationFingerprint());
        assertThat(second.selection().configurationFingerprint()).isNotEqualTo(first.selection().configurationFingerprint());
        assertThat(second.coverage().state()).isEqualTo("ZERO_COVERAGE");
        assertThat(second.calls().physicalCallsUpperBound()).isZero();
    }

    @Test
    void corruptedArtifactIsUnknownAndDeterministicChecksDoNotNeedAPrice() {
        when(fixture.version.runtimeConfiguration()).thenReturn(RuntimeConfiguration.DEFAULT_DETERMINISTIC);
        assertThat(read().cost().state()).isEqualTo("NO_MODEL_CALL");
        assertThat(read().calls().physicalCallsUpperBound()).isZero();
        verify(population, never()).price(any(), any(), any(), any());
        when(artifacts.readNormalizedRow(eq(PROJECT), any(), any())).thenReturn(Mono.just(new NormalizedContent("other", "input", null, null)));
        assertThat(read().coverage().unknownRows()).isEqualTo(1);
    }

    @Test
    void pinnedRateDeterminesApproximateCostAndEarlierExpiry() {
        Instant expires = Instant.now().plusSeconds(30);
        when(population.price(anyString(), anyString(), eq("USD"), any())).thenReturn(Mono.just(
            new Price(id(40), "OLLAMA", "gpt-oss:20b", "USD", BigDecimal.ONE, BigDecimal.TEN, from, expires)));
        var value = read();
        assertThat(value.cost().state()).isEqualTo("ESTIMATED");
        assertThat(value.cost().estimatedMinimum()).isEqualByComparingTo(BigDecimal.valueOf(value.tokens().estimatedInputTokens()).movePointLeft(6));
        assertThat(value.cost().estimatedMaximum()).isGreaterThan(value.cost().estimatedMinimum());
        assertThat(value.expiresAt()).isEqualTo(expires);
    }

    @Test
    void deniedOrChangedSelectionDoesNotLeakAnOldProjection() {
        var pending = service.forecast(PROJECT, CODE, VERSION, id(10), 3, from, to, 100);
        verifyNoInteractions(projects, permissions, drafts, population, artifacts);
        when(permissions.require(anyString())).thenReturn(Mono.error(new IllegalStateException("denied")));
        assertThatThrownBy(pending::block).hasMessage("denied");
        verifyNoInteractions(drafts, population, artifacts);
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        var changed = new ProfileDraft(draft.id(), PROJECT, draft.profileFamilyId(), draft.baseProfileId(), draft.baseProfileVersion(), draft.status(), 4, draft.form(),
            draft.validationState(), draft.validationIssues(), null, "reader", from, "reader", to);
        when(drafts.findDraft(PROJECT, id(10))).thenReturn(Mono.just(draft), Mono.just(changed));
        assertThatThrownBy(this::read).hasMessage("FORECAST_DRAFT_CHANGED");
    }

    @Test
    void populationChangeDuringCalculationRejectsTheSnapshot() {
        when(population.population(eq(PROJECT), eq(from), eq(to), any(), eq(100))).thenAnswer(call ->
                Mono.just(new Population(PROJECT, call.getArgument(3), 1, List.of(source(20, true)))))
            .thenAnswer(call -> Mono.just(new Population(PROJECT, call.getArgument(3), 0, List.of())));
        assertThatThrownBy(this::read).hasMessage("FORECAST_SOURCE_CHANGED");
    }

    @Test
    void aSingleLetterEvaluatorCodeUsesTheCatalogMachineCodeContract() {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.error(new IllegalStateException("authorization reached")));
        assertThatThrownBy(() -> service.forecast(PROJECT, "A", VERSION, id(10), 3, from, to, 100).block())
            .hasMessage("authorization reached");
        verifyNoInteractions(drafts, population, artifacts);
    }
}
