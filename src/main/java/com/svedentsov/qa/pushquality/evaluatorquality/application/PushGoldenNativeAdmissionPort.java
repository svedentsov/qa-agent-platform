package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.util.List;
import java.util.UUID;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;

public interface PushGoldenNativeAdmissionPort {
    record Policy(int contextTokens,int maximumOutputTokens,int timeoutSeconds,int packetSize,int maximumAttempts) {
        public Policy {
            if (contextTokens<2048 || contextTokens>131072 || maximumOutputTokens<512
                || maximumOutputTokens>=contextTokens-128 || timeoutSeconds<1 || timeoutSeconds>3600
                || packetSize<1 || packetSize>100 || maximumAttempts<1 || maximumAttempts>5)
                throw new IllegalArgumentException("Invalid native Golden policy");
        }
    }
    /** A sealed ready wave is reusable evidence; a failed prior attempt remains a failure, not new model work. */
    record Checkpoint(UUID readyWaveId,UUID previousRunId,Long previousRevision,String failureCode) { }
    record Target(UUID datasetId,String evaluatorCode,long revision,String sourceHash,String authorityHash,int sourceCount,Checkpoint checkpoint) { }
    record Role(UUID grantId,String role,String provider,String model,String instructionHash) { }
    record RoleSettings(Role role,Settings settings,String settingsSource,long projectRevision,long evaluatorRevision) { }
    record FrozenTarget(Policy policy,List<RoleSettings> settings) { }
    record ResolvedTarget(Target target,List<RoleSettings> settings) {
        public ResolvedTarget { settings=List.copyOf(settings); }
    }
    record Admission(UUID runId,UUID projectId,UUID programId,UUID initiatedBy,Policy policy,String configurationHash) { }
    record Pending(Admission admission,Target target,UUID waveId) { }

    Mono<Void> lockProgram(UUID projectId,UUID programId);
    Mono<Admission> find(UUID projectId,UUID runId);
    Flux<Target> targets(UUID projectId,UUID programId);
    Flux<Role> roles(UUID projectId,UUID datasetId);
    Mono<FrozenTarget> frozenControlSettings(UUID projectId,UUID datasetId);
    Mono<Void> register(Admission admission,List<ResolvedTarget> targets);
    Mono<Pending> pending(Lease lease,UUID datasetId);
    Mono<Void> attachWave(Lease lease,UUID datasetId,UUID waveId);
    Mono<Void> recordReadinessExhaustion(Lease lease,UUID datasetId,UUID waveId,String failureCode);
}
