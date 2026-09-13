package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import java.util.UUID;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenReviewPacketPort.*;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenReviewWavePort.*;

/** Server annotation state machine. All restart decisions derive from committed PostgreSQL facts. */
@Service
public final class PushGoldenReviewWaveCoordinator {
    public enum Disposition { PROGRESSED, WAITING, ANNOTATED, FAILED }
    public record Result(Disposition disposition,Progress progress) { }
    private final PushGoldenReviewWavePort waves;
    private final PushGoldenReviewPacketPlanner planner;
    private final PushGoldenReviewPacketPort packets;
    private final PushGoldenReviewPacketExecutor executor;
    private final PushGoldenInferencePort inference;
    private final PushGoldenInferenceProtocol protocol;

    public PushGoldenReviewWaveCoordinator(PushGoldenReviewWavePort waves,PushGoldenReviewPacketPlanner planner,
        PushGoldenReviewPacketPort packets,PushGoldenReviewPacketExecutor executor,
        PushGoldenInferencePort inference,PushGoldenInferenceProtocol protocol) {
        this.waves=waves; this.planner=planner; this.packets=packets;
        this.executor=executor; this.inference=inference; this.protocol=protocol;
    }

    /** Bounded to one committed packet. The owning pipeline scheduler supplies/renews the parent lease. */
    public Mono<Result> advance(Lease lease,UUID waveId) {
        return waves.inspect(lease,waveId).flatMap(progress -> {
            if (!progress.state().equals("ACTIVE")) return Mono.just(terminal(progress));
            if (progress.pendingPacketId()!=null) return resume(lease,progress);
            if (progress.required()>0 && progress.reviewerA()==progress.required() && progress.reviewerB()==progress.required()
                && progress.adjudicated()==progress.required())
                return waves.finish(lease,waveId,null,null).map(PushGoldenReviewWaveCoordinator::terminal);
            String role=progress.reviewerA()<progress.required() ? "REVIEWER_A"
                :progress.reviewerB()<progress.required() ? "REVIEWER_B"
                :progress.disagreements()>0 ? "ADJUDICATOR":null;
            if (role==null) return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,"GOLDEN_WAVE_NO_ADMISSIBLE_WORK"));
            var configuration=progress.configuration();
            return planner.next(lease,configuration.goldenDatasetId(),waveId,role)
                .flatMap(review -> executor.execute(lease,review).flatMap(packet -> afterPacket(lease,waveId,packet)))
                // A concurrent worker may have reserved the selection after inspect. It must be resumed, not regenerated.
                .switchIfEmpty(waves.inspect(lease,waveId).map(current -> new Result(Disposition.WAITING,current)));
        }).cache();
    }

    /** Drain admissible work without busy-waiting on someone else's in-flight request. Not a replacement for the outer durable scheduler. */
    public Mono<Result> drain(Lease lease,UUID waveId) {
        return advance(lease,waveId).expand(result -> result.disposition()==Disposition.PROGRESSED
            ? advance(lease,waveId):Mono.empty(),1).last();
    }

    private Mono<Result> resume(Lease lease,Progress progress) {
        return packets.find(lease.projectId(),progress.pendingPacketId())
            .switchIfEmpty(Mono.error(missing("GOLDEN_REVIEW_PACKET_NOT_FOUND"))).flatMap(packet ->
            inference.find(lease.projectId(),packet.operationId())
                .switchIfEmpty(Mono.error(missing("GOLDEN_INFERENCE_OPERATION_NOT_FOUND"))).flatMap(operation -> {
                if (operation.state()==State.UNKNOWN)
                    return fail(lease,progress,operation.id(),"GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT");
                if (operation.state()==State.REJECTED) {
                    if (packet.attempt()>=progress.configuration().maximumAttempts())
                        return fail(lease,progress,operation.id(),"GOLDEN_REVIEW_ATTEMPTS_EXHAUSTED");
                    return inference.request(lease.projectId(),operation.id())
                        .switchIfEmpty(Mono.error(missing("GOLDEN_INFERENCE_REQUEST_NOT_FOUND"))).map(previous -> retry(packet,previous))
                        .flatMap(review -> executor.execute(lease,review))
                        .flatMap(retried -> afterPacket(lease,progress.configuration().waveId(),retried));
                }
                return executor.resume(lease,packet.id()).flatMap(resumed -> afterPacket(lease,progress.configuration().waveId(),resumed));
            }));
    }

    private PreparedReview retry(Packet packet,Request previous) {
        var binding=previous.binding();
        if (!packet.operationId().equals(previous.operationId()) || packet.attempt()!=binding.attempt())
            throw new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,"GOLDEN_REVIEW_RETRY_IDENTITY_INVALID");
        var next=new Binding(binding.projectId(),binding.programId(),binding.goldenDatasetId(),binding.evaluatorCode(),
            binding.evaluatorVersionId(),binding.stage(),binding.role(),binding.packetKey(),binding.attempt()+1,
            binding.principalGrantId(),binding.authorityManifestHash(),binding.referencesHash());
        var body=PushGoldenInferenceProtocol.parse(previous.body());
        var request=protocol.prepare(next,previous.settings(),body.path("messages").path(1).path("content").asText(),body.path("format"));
        if (!java.util.Arrays.equals(request.body(),previous.body()))
            throw new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,"GOLDEN_REVIEW_RETRY_REQUEST_DRIFT");
        return new PreparedReview(packet.waveId(),packet.initiatedByUserId(),request,packet.members());
    }

    private Mono<Result> afterPacket(Lease lease,UUID waveId,Packet packet) {
        return waves.inspect(lease,waveId).flatMap(progress -> {
            if (!progress.state().equals("ACTIVE")) return Mono.just(terminal(progress));
            if (packet.applied()) return Mono.just(new Result(Disposition.PROGRESSED,progress));
            return inference.find(lease.projectId(),packet.operationId())
                .switchIfEmpty(Mono.error(missing("GOLDEN_INFERENCE_OPERATION_NOT_FOUND"))).flatMap(operation -> {
                if (operation.state()==State.UNKNOWN) return fail(lease,progress,operation.id(),"GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT");
                if (operation.state()==State.REJECTED) {
                    if (packet.attempt()>=progress.configuration().maximumAttempts())
                        return fail(lease,progress,operation.id(),"GOLDEN_REVIEW_ATTEMPTS_EXHAUSTED");
                    return Mono.just(new Result(Disposition.PROGRESSED,progress));
                }
                return Mono.just(new Result(Disposition.WAITING,progress));
            });
        });
    }
    private Mono<Result> fail(Lease lease,Progress progress,UUID operation,String code) {
        return waves.finish(lease,progress.configuration().waveId(),operation,code).map(PushGoldenReviewWaveCoordinator::terminal);
    }
    private static Result terminal(Progress progress) {
        return new Result(progress.state().equals("ANNOTATED") ? Disposition.ANNOTATED:Disposition.FAILED,progress);
    }
    private static PushQualityFailure missing(String code) {
        return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,code);
    }
}
