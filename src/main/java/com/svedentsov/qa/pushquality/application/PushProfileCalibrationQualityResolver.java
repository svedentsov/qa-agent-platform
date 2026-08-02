package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfilePromptSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationJobView;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Derives prompt quality from exact, unexpired durable reports. */
@Component
public final class PushProfileCalibrationQualityResolver {

    private static final String LOCALE = "ru-RU";

    private final PushRowSemanticVersionPinProvider versions;
    private final PushProfileCalibrationPort calibrations;
    private final PushProfileCalibrationFingerprintFactory fingerprints;
    private final Clock clock;

    public PushProfileCalibrationQualityResolver(
            PushRowSemanticVersionPinProvider versions,
            PushProfileCalibrationPort calibrations,
            PushProfileCalibrationFingerprintFactory fingerprints,
            Clock clock
    ) {
        this.versions = Objects.requireNonNull(versions, "versions");
        this.calibrations = Objects.requireNonNull(
                calibrations,
                "calibrations"
        );
        this.fingerprints = Objects.requireNonNull(
                fingerprints,
                "fingerprints"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<List<ProfilePromptSnapshot>> overlay(
            UUID projectId,
            List<ProfilePromptSnapshot> snapshots
    ) {
        List<ProfilePromptSnapshot> required = List.copyOf(snapshots);
        return versions.capture()
                .flatMap(runtime -> {
                    String modelFingerprint = runtime.modelFingerprint();
                    if (modelFingerprint == null) {
                        return Mono.just(required);
                    }
                    return Flux.fromIterable(required)
                            .concatMap(snapshot -> {
                                var binding = fingerprints.binding(snapshot);
                                return resolve(
                                                projectId,
                                                binding,
                                                modelFingerprint
                                        )
                                        .map(result -> withQuality(
                                                snapshot,
                                                result
                                        ));
                            })
                            .collectList();
                })
                .onErrorReturn(required);
    }

    public Mono<PromptQualityState> resolve(
            UUID projectId,
            PromptBinding binding
    ) {
        return versions.capture()
                .flatMap(runtime -> runtime.modelFingerprint() == null
                        ? Mono.just(PromptQualityState.NEEDS_CHECK)
                        : resolve(
                                projectId,
                                binding,
                                runtime.modelFingerprint()
                        ))
                .onErrorReturn(PromptQualityState.NEEDS_CHECK);
    }

    private Mono<PromptQualityState> resolve(
            UUID projectId,
            PromptBinding binding,
            String modelFingerprint
    ) {
        String taskFingerprint = fingerprints.taskFingerprint(
                binding,
                modelFingerprint,
                LOCALE
        );
        return calibrations.findCurrentPassed(
                        projectId,
                        binding.taskType(),
                        taskFingerprint,
                        clock.instant()
                )
                .map(CalibrationJobView::qualityState)
                .defaultIfEmpty(PromptQualityState.NEEDS_CHECK);
    }

    private static ProfilePromptSnapshot withQuality(
            ProfilePromptSnapshot snapshot,
            PromptQualityState quality
    ) {
        return new ProfilePromptSnapshot(
                snapshot.checkType(),
                snapshot.source(),
                snapshot.promptVersionId(),
                snapshot.promptVersion(),
                snapshot.builtInVersion(),
                snapshot.promptDigest(),
                quality,
                snapshot.protection()
        );
    }
}
