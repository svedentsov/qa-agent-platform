package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushStableIds;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/** Durable operational context for one diagnostic job, not a profile or quality approval. */
public record PushEvaluatorTestRuntimeSnapshot(
    String snapshotVersion, UUID projectId, UUID runId, String requestFingerprint,
    PushEvaluatorExecutionMaterial material, PushEvaluatorTestDependencies dependencies,
    UUID approvalId,
    @com.fasterxml.jackson.annotation.JsonFormat(shape=com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) Instant startedAt,
    @com.fasterxml.jackson.annotation.JsonFormat(shape=com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) Instant retentionDeadline,
    PushSemanticBatchVersions taskVersions
) {
    public static final String VERSION = "push-evaluator-test-runtime-v1";
    private static final String NO_MODEL = PushSemanticPromptEnvelopeFactory.rawSha256("push-evaluator-test-no-model-v1");

    public PushEvaluatorTestRuntimeSnapshot {
        if (!VERSION.equals(snapshotVersion)) throw new IllegalArgumentException("Unsupported diagnostic runtime snapshot");
        Objects.requireNonNull(projectId); Objects.requireNonNull(runId); Objects.requireNonNull(material);
        Objects.requireNonNull(dependencies).requireMaterial(material);
        if (!projectId.equals(material.projectId()) || !approvalId(runId).equals(approvalId)
            || requestFingerprint == null || !requestFingerprint.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Diagnostic runtime identity is invalid");
        }
        Objects.requireNonNull(startedAt); Objects.requireNonNull(retentionDeadline);
        startedAt=startedAt.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        retentionDeadline=retentionDeadline.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        if (!retentionDeadline.isAfter(startedAt)) throw new IllegalArgumentException("Diagnostic retention must be bounded after start");
        Objects.requireNonNull(taskVersions);
        var binding = material.bindings().getFirst();
        if (!taskVersions.evaluationProfileVersion().equals(versionCoordinate(material))
            || !taskVersions.promptVersion().equals(material.promptLineage().promptVersion())
            || !taskVersions.promptDigest().equals(material.promptLineage().promptDigest())
            || !taskVersions.referenceSnapshotVersion().equals("test-references:" + dependencies.fingerprint())) {
            throw new IllegalArgumentException("Diagnostic task pins do not match the saved material");
        }
        if (binding.executionConfiguration().mechanism() == ExecutionMechanism.LLM) {
            var contracts = dependencies.runtimeContracts();
            if (!taskVersions.modelCapabilityProfileVersion().equals(dependencies.capability().profileVersion())
                || !taskVersions.modelFingerprint().equals(dependencies.capability().runtimeFingerprint())
                || !Objects.equals(
                    taskVersions.resolvedInferenceManifest(),
                    dependencies.inference()
                )
                || !taskVersions.rubricVersion().equals(contracts.get("rubricVersion"))
                || !taskVersions.rubricDigest().equals(contracts.get("rubricDigest"))
                || !taskVersions.outputSchemaDigest().equals(contracts.get("baseOutputSchemaDigest"))
                || !taskVersions.outputSchemaVersion().equals(contracts.get("outputContractVersion"))
                || !taskVersions.sanitizerVersion().equals(contracts.get("batchSanitizerVersion"))) {
                throw new IllegalArgumentException("Diagnostic task pins do not match frozen dependencies");
            }
        } else if (!"NOT_USED".equals(taskVersions.modelCapabilityProfileVersion()) || !NO_MODEL.equals(taskVersions.modelFingerprint())) {
            throw new IllegalArgumentException("Deterministic diagnostics cannot claim an observed model");
        }
    }

    public static PushEvaluatorTestRuntimeSnapshot freeze(PushEvaluatorTestRunPort.Job job,
        PushSemanticTaskContractRegistry registry, Instant startedAt, Instant retentionDeadline) {
        var material = job.material();
        var dependencies = job.dependencies();
        var contract = registry.require(CONFIGURABLE_EVALUATOR_EXECUTE, material.bindings().getFirst().executionConfiguration().output().schemaVersion());
        boolean llm = dependencies.mechanism() == ExecutionMechanism.LLM;
        var versions = new PushSemanticBatchVersions(versionCoordinate(material), material.promptLineage().promptVersion(),
            material.promptLineage().promptDigest(), contract.rubric().rubricVersion(), contract.rubric().rubricDigest(),
            contract.outputSchema().outputContractVersion(), contract.outputSchema().schemaDigest(),
            llm ? dependencies.capability().profileVersion() : "NOT_USED", llm ? dependencies.capability().runtimeFingerprint() : NO_MODEL,
            PushSemanticBatchSanitizer.VERSION,
            "test-references:" + dependencies.fingerprint(),
            llm ? dependencies.inference() : null);
        return new PushEvaluatorTestRuntimeSnapshot(VERSION, job.projectId(), job.id(), job.requestFingerprint(), material,
            dependencies, approvalId(job.id()), startedAt, retentionDeadline, versions);
    }

    public void requireJob(PushEvaluatorTestRunPort.Job job) {
        if (!projectId.equals(job.projectId()) || !runId.equals(job.id()) || !requestFingerprint.equals(job.requestFingerprint())
            || !material.equals(job.material()) || !dependencies.equals(job.dependencies())) {
            throw new IllegalArgumentException("Diagnostic runtime does not match its durable job");
        }
    }

    public static UUID approvalId(UUID runId) { return PushStableIds.forFact(runId, "EVALUATOR_TEST_APPROVAL", "v1"); }
    public static UUID evaluationId(UUID executionItemId) { return PushStableIds.forFact(executionItemId, "EVALUATOR_TEST_ROW_EVALUATION", "v1"); }
    public static UUID contentRevisionId(UUID executionItemId) { return PushStableIds.forFact(executionItemId, "EVALUATOR_TEST_CONTENT_REVISION", "v1"); }
    private static String versionCoordinate(PushEvaluatorExecutionMaterial material) {
        var binding = material.bindings().getFirst();
        // Historical batch field name, explicit evaluator-version coordinate; no invented profile version.
        return "evaluator-version:" + binding.evaluatorVersionId() + ":" + binding.evaluatorVersion();
    }

    @Override public String toString() { return "PushEvaluatorTestRuntimeSnapshot[runId=" + runId + ", executionScope=EVALUATOR_VERSION]"; }
}
