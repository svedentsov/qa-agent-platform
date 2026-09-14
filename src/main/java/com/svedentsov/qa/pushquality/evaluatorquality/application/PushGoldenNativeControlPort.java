package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWorkerPort.Work;

/** Durable control scheduling. Content belongs to ordinary PostgreSQL datasets, never an operator artifact. */
public interface PushGoldenNativeControlPort {
    record Scope(UUID projectId,UUID programId,UUID goldenDatasetId,UUID publicationId,UUID evaluatorVersionId,
        String evaluatorCode,UUID actor,UUID grantId,String instructionHash,String authorityHash,
        JsonNode definition,JsonNode policy,JsonNode profileBinding,JsonNode decisionPolicy,int packetSize,int maximumAttempts) { }
    record Control(UUID id,UUID datasetId,UUID candidateId,UUID revisionId,UUID testRunId,String state,
        int required,int accepted,int packetCount,String failureCode) { }
    record Member(int ordinal,String label,int attempts,UUID itemId,String inputHash,int responseAttempts) {
        public String caseId() { return "control_"+ordinal; }
    }
    record Recovery(UUID previousControlId,UUID datasetId,UUID operationId,String responseHash,boolean proven,
        UUID executionRecoveryId) { }
    record ExecutionRecovery(UUID previousTestRunId,UUID revisionId,String proofHash) { }
    record Packet(UUID id,int number,UUID operationId,int attempt,List<Integer> ordinals,boolean applied) { }
    record Accepted(int ordinal,UUID itemId,String inputHash,String rationale) { }
    record Rejected(int ordinal,String failureCode) { }
    record IndependentSuccessorCommand(UUID projectId,UUID parentRunId,UUID parentControlId,UUID actorUserId,
        UUID evaluatorVersionId,UUID profilePublicationId,String publishedFingerprint,UUID successorId,UUID successorRunId,
        UUID controlId,UUID controlDatasetId,String requestFingerprint,String idempotencyKeyHash) { }
    record IndependentSuccessor(UUID id,UUID projectId,UUID programId,UUID goldenDatasetId,String evaluatorCode,
        UUID parentRunId,UUID parentControlId,UUID successorRunId,UUID controlId,UUID controlDatasetId,
        UUID evaluatorVersionId,UUID profilePublicationId,String publishedFingerprint,String state,boolean idempotentReplay) {
        public IndependentSuccessor replayed() {
            return new IndependentSuccessor(id,projectId,programId,goldenDatasetId,evaluatorCode,parentRunId,parentControlId,
                successorRunId,controlId,controlDatasetId,evaluatorVersionId,profilePublicationId,publishedFingerprint,state,true);
        }
    }

    <T> Mono<T> inTransaction(Work work,Supplier<Mono<T>> action);
    Mono<Scope> scope(Work work);
    Mono<Control> find(Work work);
    Mono<Control> initialize(Work work,UUID id,UUID datasetId,UUID candidateId);
    Mono<Recovery> recovery(Work work,UUID candidateId);
    Mono<Control> recover(Work work,UUID id,UUID candidateId,Recovery previous);
    Mono<ExecutionRecovery> executionRecovery(UUID controlId);
    Flux<Member> members(UUID controlId);
    Mono<Packet> pending(UUID controlId);
    Mono<Packet> reserve(UUID controlId,UUID packetId,UUID operationId,List<Integer> ordinals);
    Mono<Packet> retry(Packet packet,UUID operationId);
    Mono<Void> apply(UUID controlId,Packet packet,List<Accepted> accepted,List<Rejected> rejected);
    Mono<Void> attachRevision(UUID controlId,UUID revisionId);
    Mono<Void> attachRun(UUID controlId,UUID testRunId);
    Mono<Void> terminal(UUID controlId,String failureCode);
    Mono<Void> project(Work work);
    Mono<IndependentSuccessor> createIndependentSuccessor(IndependentSuccessorCommand command);
}
