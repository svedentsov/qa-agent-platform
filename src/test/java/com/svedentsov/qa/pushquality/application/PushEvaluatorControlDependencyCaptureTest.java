package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

import static com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticFixture.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PushEvaluatorControlDependencyCaptureTest {
    private final PushEvaluatorDiagnosticFixture fixture = new PushEvaluatorDiagnosticFixture();
    private final PushEvaluatorTestDependencyResolver dependencies = mock(PushEvaluatorTestDependencyResolver.class);
    private final PushEvaluatorControlDependencyCapture capture = new PushEvaluatorControlDependencyCapture(
        fixture.catalog, fixture.factory, dependencies);

    private PushEvaluatorExecutionMaterial material() {
        when(fixture.version.runtimeConfiguration()).thenReturn(RuntimeConfiguration.DEFAULT_DETERMINISTIC);
        return fixture.material();
    }

    private PushEvaluatorTestDependencies snapshot(PushEvaluatorExecutionMaterial material) {
        return new PushEvaluatorTestDependencies(PushEvaluatorTestDependencies.VERSION, PROJECT, VERSION,
            PushEvaluatorTestDependencies.materialFingerprint(material), ExecutionMechanism.DETERMINISTIC,
            null, null, null, List.of(), Map.of("testContract", "v1"), null);
    }

    @Test void capturesCanonicalMaterialAndValidatesScope() {
        var material = material();
        var expected = snapshot(material);
        when(dependencies.capture(material, fixture.version)).thenReturn(Mono.just(expected));
        assertThat(capture.capture(PROJECT, material.bindings().getFirst()).block()).isEqualTo(expected);
        verify(dependencies).capture(material, fixture.version);
    }

    @Test void capturesAndRechecksTheExactBindingExecutedByTheControlPublication() {
        var canonical = material();
        var binding = canonical.bindings().getFirst();
        var publicationBinding = new com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding(
            binding.evaluatorCode(), binding.familyCode(), binding.taskType(), binding.evaluatorVersionId(),
            binding.evaluatorVersion(), "b".repeat(64), binding.promptVersion(), binding.promptDigest(), binding.executionConfiguration());
        var actual = fixture.factory.freezeExecutionBinding(PROJECT, fixture.version, publicationBinding).block();
        var admitted = snapshot(actual);
        when(dependencies.capture(actual, fixture.version)).thenReturn(Mono.just(admitted));
        when(dependencies.verifyFrozen(actual, fixture.version, admitted)).thenReturn(Mono.empty());
        assertThat(capture.capture(PROJECT, publicationBinding).block()).isEqualTo(admitted);
        capture.verifyFrozen(PROJECT, publicationBinding, admitted).block();
        admitted.requireMaterial(actual);
        assertThatThrownBy(() -> admitted.requireMaterial(canonical)).hasMessageContaining("another execution material");
        verify(dependencies).verifyFrozen(actual, fixture.version, admitted);
        verify(dependencies, never()).capture(canonical, fixture.version);
    }

    @Test void missingVersionCannotFallBackToDefault() {
        var material = material();
        when(fixture.catalog.findVersion(CODE, VERSION)).thenReturn(Mono.empty());
        assertThatThrownBy(() -> capture.capture(PROJECT, material.bindings().getFirst()).block())
            .hasMessage("CONTROL_EXACT_VERSION_UNAVAILABLE");
        verifyNoInteractions(dependencies);
    }

    @Test void emptyCaptureCannotAdmitControlWithoutDependencies() {
        var material = material();
        when(dependencies.capture(material, fixture.version)).thenReturn(Mono.empty());
        assertThatThrownBy(() -> capture.capture(PROJECT, material.bindings().getFirst()).block())
            .hasMessage("CONTROL_DEPENDENCIES_UNAVAILABLE");
    }

    @Test void foreignMaterialSnapshotIsRejected() {
        var material = material();
        var foreign = new PushEvaluatorTestDependencies(PushEvaluatorTestDependencies.VERSION, id(999), VERSION,
            PushEvaluatorTestDependencies.materialFingerprint(material), ExecutionMechanism.DETERMINISTIC,
            null, null, null, List.of(), Map.of("testContract", "v1"), null);
        when(dependencies.capture(material, fixture.version)).thenReturn(Mono.just(foreign));
        assertThatThrownBy(() -> capture.capture(PROJECT, material.bindings().getFirst()).block())
            .hasMessageContaining("another execution material");
    }

    @Test void unavailableModelFailureIsNotSwallowed() {
        var material = material();
        var unavailable = new IllegalStateException("TEST_MODEL_UNAVAILABLE");
        when(dependencies.capture(material, fixture.version)).thenReturn(Mono.error(unavailable));
        assertThatThrownBy(() -> capture.capture(PROJECT, material.bindings().getFirst()).block()).isSameAs(unavailable);
    }
}
