package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetIndependentControlIsolationPort.RevisionScope;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts
    .DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts
    .ContaminationStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts
    .DatasetRevision;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityCanonicalizer;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushDatasetIndependentControlIsolationServiceTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void requiresContainsSourceContentToBeExplicitFalse() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        String bindingHash = "a".repeat(64);
        Instant cutoff = Instant.parse("2026-09-24T10:00:00Z");

        ObjectNode valid = evidence(projectId, datasetId, revisionId,
            publicationId, bindingHash, cutoff);
        assertThatCode(() -> PushDatasetIndependentControlIsolationService
            .requireEvidence(valid, projectId, datasetId, revisionId,
                publicationId, bindingHash, 120, cutoff))
            .doesNotThrowAnyException();

        ObjectNode trueContentFlag = valid.deepCopy();
        trueContentFlag.put("containsSourceContent", true);
        assertThatThrownBy(() -> PushDatasetIndependentControlIsolationService
            .requireEvidence(trueContentFlag, projectId, datasetId, revisionId,
                publicationId, bindingHash, 120, cutoff))
            .isInstanceOf(PushQualityFailure.class);

        ObjectNode missingContentFlag = valid.deepCopy();
        missingContentFlag.remove("containsSourceContent");
        assertThatThrownBy(() -> PushDatasetIndependentControlIsolationService
            .requireEvidence(missingContentFlag, projectId, datasetId,
                revisionId, publicationId, bindingHash, 120, cutoff))
            .isInstanceOf(PushQualityFailure.class);
    }

    @Test
    void requiresRevisionDtoToMatchExactManifestAndPrecedeCutoff() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID manifestId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        String contentHash = "b".repeat(64);
        String manifestHash = "c".repeat(64);
        Instant cutoff = Instant.parse("2026-09-24T10:00:00Z");
        DatasetRevision revision = new DatasetRevision(
            revisionId, projectId, datasetId, 1, 3, DatasetPurpose.HELD_OUT,
            120, contentHash, manifestId, manifestHash,
            ContaminationStatus.CLEAN, null, "reviewer", cutoff.minusSeconds(1)
        );
        RevisionScope scope = new RevisionScope(
            projectId, datasetId, revisionId, 1, 3, "HELD_OUT", "HELD_OUT", 120,
            contentHash, manifestId, manifestHash, "HELD_OUT", 3,
            manifestHash, 120, "TOV_POSITIONING_CLAIM", versionId,
            cutoff.minusSeconds(2)
        );

        assertThatCode(() -> PushDatasetIndependentControlIsolationService
            .requireRevisionScope(projectId, datasetId, revisionId,
                revision, scope, cutoff))
            .doesNotThrowAnyException();

        DatasetRevision wrongManifest = new DatasetRevision(
            revisionId, projectId, datasetId, 1, 3, DatasetPurpose.HELD_OUT,
            120, contentHash, UUID.randomUUID(), manifestHash,
            ContaminationStatus.CLEAN, null, "reviewer", cutoff.minusSeconds(1)
        );
        assertThatThrownBy(() -> PushDatasetIndependentControlIsolationService
            .requireRevisionScope(projectId, datasetId, revisionId,
                wrongManifest, scope, cutoff))
            .isInstanceOf(PushQualityFailure.class);

        DatasetRevision afterCutoff = new DatasetRevision(
            revisionId, projectId, datasetId, 1, 3, DatasetPurpose.HELD_OUT,
            120, contentHash, manifestId, manifestHash,
            ContaminationStatus.CLEAN, null, "reviewer", cutoff.plusSeconds(1)
        );
        assertThatThrownBy(() -> PushDatasetIndependentControlIsolationService
            .requireRevisionScope(projectId, datasetId, revisionId,
                afterCutoff, scope, cutoff))
            .isInstanceOf(PushQualityFailure.class);
    }

    private ObjectNode evidence(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        UUID publicationId,
        String bindingHash,
        Instant cutoff
    ) {
        ObjectNode evidence = mapper.createObjectNode();
        evidence.put("schemaVersion",
            "push-dataset-independent-control-isolation-v1");
        evidence.put("projectId", projectId.toString());
        evidence.put("profilePublicationId", publicationId.toString());
        evidence.put("controlDatasetId", datasetId.toString());
        evidence.put("controlRevisionId", revisionId.toString());
        evidence.put("sourceCutoffAt", cutoff.toString());
        evidence.put("sourceCount", 120);
        evidence.put("referenceCount", 2);
        evidence.put("comparableReferenceCount", 2);
        evidence.put("inputHash", "d".repeat(64));
        evidence.put("bindingHash", bindingHash);
        evidence.put("referenceScopeHash", "e".repeat(64));
        evidence.put("analysisVersion",
            "project-wide-evaluator-consumed-input-isolation-v1");
        evidence.put("normalizationVersion", "push-golden-overlap-normalization-v1");
        evidence.put("semanticVersion", "push-golden-semantic-bag-v1");
        evidence.put("templateVersion", "push-golden-template-family-v1");
        evidence.put("nearMatchThreshold", 0.85);
        evidence.putArray("checks").add("EXACT").add("NORMALIZED")
            .add("SEMANTIC").add("TEMPLATE").add("NEAR");
        evidence.put("status", "PASSED");
        evidence.put("containsSourceContent", false);
        evidence.put("datasetId", datasetId.toString());
        evidence.put("datasetContentSha256", "f".repeat(64));
        evidence.put("sourceReadyManifestId", UUID.randomUUID().toString());
        evidence.put("sourceReadyManifestSha256", "1".repeat(64));
        evidence.put("evaluatorCode", "TOV_POSITIONING_CLAIM");
        evidence.put("evaluatorVersionId", UUID.randomUUID().toString());
        evidence.put("evaluatorVersionNumber", 3);
        evidence.put("reviewedItemCount", 120);
        evidence.put("actorSeparationSha256", "2".repeat(64));
        evidence.put("bindingCanonicalizerVersion",
            PushEvaluatorQualityCanonicalizer.VERSION);
        evidence.put("sourceSnapshotSemantics",
            "PG_REPEATABLE_READ_STATEMENT_SNAPSHOT");
        return evidence;
    }
}
