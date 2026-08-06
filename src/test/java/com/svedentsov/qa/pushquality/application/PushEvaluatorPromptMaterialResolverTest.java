package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptArtifactPort
        .EvaluatorPromptArtifactCoordinate;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptArtifactPort
        .StoredEvaluatorPromptArtifact;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorPromptMaterialResolverTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final String EVALUATOR_CODE = "TOV_FRIENDLY_TONE";

    private PushEvaluatorPromptVersionPort versions;
    private PushEvaluatorPromptArtifactPort artifacts;
    private PushEvaluatorPromptCompiler compiler;
    private PushProfilePromptCompiler semanticCompiler;
    private PushEvaluatorPromptMaterialResolver resolver;

    @BeforeEach
    void setUp() {
        versions = mock(PushEvaluatorPromptVersionPort.class);
        artifacts = mock(PushEvaluatorPromptArtifactPort.class);
        var contracts = new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
        );
        semanticCompiler = new PushProfilePromptCompiler(contracts);
        compiler = new PushEvaluatorPromptCompiler(
                semanticCompiler,
                contracts
        );
        resolver = new PushEvaluatorPromptMaterialResolver(
                versions,
                artifacts,
                compiler
        );
    }

    @Test
    void readsOnlyExactProjectVersionAndWipesPlaintextAfterDigestCheck() {
        UUID versionId = UUID.fromString(
                "20000000-0000-0000-0000-000000000001"
        );
        UUID artifactId = UUID.fromString(
                "30000000-0000-0000-0000-000000000001"
        );
        String prompt = "Evaluate this push with the visible instruction.";
        byte[] plaintext = compiler.encode(prompt);
        String digest = compiler.digest(plaintext);
        EvaluatorPromptArtifactCoordinate coordinate =
                new EvaluatorPromptArtifactCoordinate(
                        PROJECT_ID,
                        EVALUATOR_CODE,
                        artifactId
                );
        StoredEvaluatorPromptArtifact stored =
                new StoredEvaluatorPromptArtifact(
                        coordinate.locator(),
                        digest,
                        plaintext.length
                );
        StoredEvaluatorPromptVersion version = version(
                versionId,
                artifactId,
                stored
        );
        when(versions.findVersion(
                PROJECT_ID,
                EVALUATOR_CODE,
                versionId
        )).thenReturn(Mono.just(version));
        when(versions.findDefinition(PROJECT_ID, EVALUATOR_CODE))
                .thenReturn(Mono.just(definition(versionId)));
        when(artifacts.read(coordinate, stored))
                .thenReturn(Mono.just(plaintext));

        var result = resolver.resolve(
                PROJECT_ID,
                EVALUATOR_CODE,
                versionId
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.promptDigest()).isEqualTo(digest);
        assertThat(result.instruction().promptDigest()).isEqualTo(digest);
        assertThat(result.instruction().rawInstruction()).isEqualTo(prompt);
        assertThat(result.instruction().rawUserInstruction()).isNull();
        assertThat(plaintext).containsOnly((byte) 0);
        verify(versions).findVersion(
                PROJECT_ID,
                EVALUATOR_CODE,
                versionId
        );
        verify(artifacts).read(coordinate, stored);
    }

    @Test
    void rejectsStoredPlaintextWhenItsDigestDoesNotMatchMetadata() {
        UUID versionId = UUID.fromString(
                "20000000-0000-0000-0000-000000000001"
        );
        UUID artifactId = UUID.fromString(
                "30000000-0000-0000-0000-000000000001"
        );
        byte[] plaintext = compiler.encode(
                "Evaluate this push with the visible instruction."
        );
        EvaluatorPromptArtifactCoordinate coordinate =
                new EvaluatorPromptArtifactCoordinate(
                        PROJECT_ID,
                        EVALUATOR_CODE,
                        artifactId
                );
        StoredEvaluatorPromptArtifact stored =
                new StoredEvaluatorPromptArtifact(
                        coordinate.locator(),
                        "f".repeat(64),
                        plaintext.length
                );
        StoredEvaluatorPromptVersion version = version(
                versionId,
                artifactId,
                stored
        );
        when(versions.findVersion(
                PROJECT_ID,
                EVALUATOR_CODE,
                versionId
        )).thenReturn(Mono.just(version));
        when(versions.findDefinition(PROJECT_ID, EVALUATOR_CODE))
                .thenReturn(Mono.just(definition(versionId)));
        when(artifacts.read(coordinate, stored))
                .thenReturn(Mono.just(plaintext));

        assertThatThrownBy(() -> resolver.resolve(
                PROJECT_ID,
                EVALUATOR_CODE,
                versionId
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Evaluator prompt digest mismatch");
        assertThat(plaintext).containsOnly((byte) 0);
    }

    private StoredEvaluatorPromptVersion version(
            UUID versionId,
            UUID artifactId,
            StoredEvaluatorPromptArtifact stored
    ) {
        return new StoredEvaluatorPromptVersion(
                PROJECT_ID,
                EVALUATOR_CODE,
                2,
                versionId,
                2,
                UUID.fromString(
                        "20000000-0000-0000-0000-000000000000"
                ),
                artifactId,
                stored,
                compiler.protection(),
                PromptQualityState.NEEDS_CHECK,
                List.of(),
                new ModelBinding(
                        ModelBindingMode.PROJECT_DEFAULT,
                        null,
                        compiler.protection().modelBindingVersion()
                ),
                "a".repeat(64),
                true,
                "owner-id",
                Instant.parse("2026-08-05T12:00:00Z")
        );
    }

    private StoredEvaluatorPromptDefinition definition(UUID versionId) {
        return new StoredEvaluatorPromptDefinition(
                PROJECT_ID,
                EVALUATOR_CODE,
                "STYLE",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                2,
                versionId,
                versionId,
                "owner-id",
                Instant.parse("2026-08-05T12:00:00Z"),
                "owner-id",
                Instant.parse("2026-08-05T12:00:00Z")
        );
    }
}
