package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Mono;
import java.util.UUID;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;

/** Durable server stage policy and metadata; input, oracle and prompts are not progress fields. */
public interface PushGoldenReviewWavePort {
    record Configuration(UUID waveId,UUID goldenDatasetId,UUID initiatedBy,int packetSize,int maximumAttempts) { }
    record Progress(Configuration configuration,String state,String failureCode,UUID failureOperationId,
                    int required,int reviewerA,int reviewerB,int adjudicated,int disagreements,UUID pendingPacketId) { }
    Mono<Progress> begin(Lease lease,Configuration configuration);
    Mono<Progress> inspect(Lease lease,UUID waveId);
    Mono<Progress> finish(Lease lease,UUID waveId,UUID failureOperationId,String failureCode);
}
