package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.ReferenceDependency;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.ReferenceState;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import java.util.List;
import java.util.UUID;
import static com.svedentsov.qa.pushquality.application.PushSemanticLlmSettingsPort.Match.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PushEvaluatorBatchReferenceAttestationTest {
    private final PushSemanticBatchReadPort port = mock(PushSemanticBatchReadPort.class);
    private final PushSemanticBatchAccess access = mock(PushSemanticBatchAccess.class);
    private final PrivateSemanticBatch batch = mock(PrivateSemanticBatch.class);
    private final ConfigurableEvaluatorTaskInput input = mock(ConfigurableEvaluatorTaskInput.class);
    private final ConfigurableEvaluatorItem item = mock(ConfigurableEvaluatorItem.class);
    private final EvaluatorReferenceMaterial material = mock(EvaluatorReferenceMaterial.class);
    private final PushEvaluatorBatchReferenceAttestation reader = new PushEvaluatorBatchReferenceAttestation(port);
    private final UUID version = UUID.randomUUID(), entry = UUID.randomUUID();
    private final ReferenceType type = ReferenceType.values()[0];
    private final EvaluatorRuleCode code = EvaluatorRuleCode.valueOf("TOV_PART_COHERENCE");

    private ReferenceDependency expected(List<UUID> selection) {
        return new ReferenceDependency(type, version, selection, ReferenceState.AVAILABLE, "a".repeat(64), 1, 1, null);
    }

    @BeforeEach void setup() {
        when(port.read(access)).thenReturn(Mono.just(batch));
        when(batch.access()).thenReturn(access);
        when(batch.taskInput()).thenReturn(input);
        when(input.items()).thenReturn(List.of(item));
        when(item.itemRef()).thenReturn("exact-item");
        when(item.ruleCode()).thenReturn(code);
        when(item.referenceMaterials()).thenReturn(List.of(material));
        when(material.type()).thenReturn(type);
        when(material.source()).thenReturn(EvaluatorReferenceSource.PROJECT);
        when(material.versionRef()).thenReturn(version.toString());
        when(material.referenceDigest()).thenReturn("a".repeat(64));
        when(material.contentState()).thenReturn(EvaluatorReferenceContentState.AVAILABLE);
        when(material.sourceEntryCount()).thenReturn(1);
        when(material.matchedEntryCount()).thenReturn(1);
        when(material.entries()).thenReturn(List.of(new DictionaryEntry(entry, "private term", null, null)));
    }

    @Test void exactCompleteOrExplicitSelectionMatches() {
        for (var selection : List.of(List.<UUID>of(), List.of(entry))) {
            assertThat(reader.compare(access, "exact-item", code.name(), List.of(expected(selection))).block()).isEqualTo(MATCH);
        }
    }

    @Test void foreignSelectionDoesNotMatch() {
        assertThat(reader.compare(access, "exact-item", code.name(), List.of(expected(List.of(UUID.randomUUID())))).block()).isEqualTo(MISMATCH);
    }

    @Test void missingOrAmbiguousSubjectIsUnknown() {
        assertThat(reader.compare(access, "other-item", code.name(), List.of(expected(List.of()))).block()).isEqualTo(UNKNOWN);
        when(input.items()).thenReturn(List.of(item, item));
        assertThat(reader.compare(access, "exact-item", code.name(), List.of(expected(List.of()))).block()).isEqualTo(UNKNOWN);
    }

    @Test void missingPrivateArtifactIsUnknownAndStorageFailurePropagates() {
        when(port.read(access)).thenReturn(Mono.empty());
        assertThat(reader.compare(access, "exact-item", code.name(), List.of()).block()).isEqualTo(UNKNOWN);
        var failure = new IllegalStateException("unavailable");
        when(port.read(access)).thenReturn(Mono.error(failure));
        assertThatThrownBy(() -> reader.compare(access, "exact-item", code.name(), List.of()).block()).isSameAs(failure);
    }

    @Test void anotherCapabilityCannotSubstituteEvenWithSameFingerprint() {
        when(batch.access()).thenReturn(mock(PushSemanticBatchAccess.class));
        assertThatThrownBy(() -> reader.compare(access, "exact-item", code.name(), List.of()).block())
            .hasMessage("CONTROL_BATCH_IDENTITY_CHANGED");
    }

    @Test void changedVersionOrDigestDoesNotMatch() {
        when(material.versionRef()).thenReturn(UUID.randomUUID().toString());
        assertThat(reader.compare(access, "exact-item", code.name(), List.of(expected(List.of()))).block()).isEqualTo(MISMATCH);
        when(material.versionRef()).thenReturn(version.toString());
        when(material.referenceDigest()).thenReturn("b".repeat(64));
        assertThat(reader.compare(access, "exact-item", code.name(), List.of(expected(List.of()))).block()).isEqualTo(MISMATCH);
    }

    @Test void historicalTruncationIsUnknown() {
        when(material.truncated()).thenReturn(true);
        assertThat(reader.compare(access, "exact-item", code.name(), List.of(expected(List.of()))).block()).isEqualTo(UNKNOWN);
    }

    @Test void missingReferenceOrIncompleteFullSelectionDoesNotMatch() {
        when(item.referenceMaterials()).thenReturn(List.of());
        assertThat(reader.compare(access, "exact-item", code.name(), List.of(expected(List.of()))).block()).isEqualTo(MISMATCH);
        when(item.referenceMaterials()).thenReturn(List.of(material));
        when(material.sourceEntryCount()).thenReturn(2);
        var dependency = new ReferenceDependency(type, version, List.of(), ReferenceState.AVAILABLE, "a".repeat(64), 2, 1, null);
        assertThat(reader.compare(access, "exact-item", code.name(), List.of(dependency)).block()).isEqualTo(MISMATCH);
    }

    @Test void noReferencesOnEitherSideMatches() {
        when(item.referenceMaterials()).thenReturn(List.of());
        assertThat(reader.compare(access, "exact-item", code.name(), List.of()).block()).isEqualTo(MATCH);
    }
}
