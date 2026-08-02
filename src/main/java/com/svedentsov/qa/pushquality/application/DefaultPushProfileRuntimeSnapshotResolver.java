package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfilePromptRunLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PublishedPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationJobView;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CheckKind;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticVersionSnapshot;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Production exact-report resolver for an immutable run profile snapshot. */
@Component
public final class DefaultPushProfileRuntimeSnapshotResolver
        implements PushProfileRuntimeSnapshotResolver {

    private static final String SNAPSHOT_VERSION =
            "push-profile-run-lineage-v1";

    private final PushProfileCalibrationPort calibrations;
    private final PushProfileCalibrationFingerprintFactory fingerprints;

    public DefaultPushProfileRuntimeSnapshotResolver(
            PushProfileCalibrationPort calibrations,
            PushProfileCalibrationFingerprintFactory fingerprints
    ) {
        this.calibrations = Objects.requireNonNull(
                calibrations,
                "calibrations"
        );
        this.fingerprints = Objects.requireNonNull(
                fingerprints,
                "fingerprints"
        );
    }

    @Override
    public Mono<ProfileRuntimeSnapshot> resolve(
            UUID projectId,
            PublishedProfile profile,
            String locale,
            SemanticVersionSnapshot runtime,
            Instant capturedAt
    ) {
        Objects.requireNonNull(projectId, "projectId");
        PublishedProfile required = Objects.requireNonNull(
                profile,
                "profile"
        );
        Objects.requireNonNull(runtime, "runtime");
        Objects.requireNonNull(capturedAt, "capturedAt");
        if (!projectId.equals(required.projectId())) {
            return Mono.error(new IllegalArgumentException(
                    "Profile runtime project binding is invalid"
            ));
        }
        if (!"push-evaluation-profile-v2".equals(
                required.profileSchemaVersion()
        )) {
            return Mono.just(snapshot(
                    required,
                    "LEGACY",
                    List.of(),
                    capturedAt
            ));
        }
        String normalizedLocale = locale == null ? "" : locale.trim();
        if (normalizedLocale.isEmpty()) {
            return Mono.error(new IllegalArgumentException(
                    "Profile runtime locale is required"
            ));
        }
        return Flux.fromIterable(required.prompts())
                .concatMap(prompt -> lineage(
                        projectId,
                        prompt,
                        normalizedLocale,
                        runtime.modelFingerprint(),
                        capturedAt
                ))
                .collectList()
                .map(prompts -> {
                    boolean exactFive = prompts.size() == 5
                            && prompts.stream().allMatch(lineage ->
                            lineage.qualityStateAtStart()
                                    == PromptQualityState.CALIBRATED);
                    String effective = "DECISION".equals(
                            required.requestedAiMode()
                    ) && exactFive ? "DECISION" : "ADVISORY";
                    return snapshot(
                            required,
                            effective,
                            prompts,
                            capturedAt
                    );
                });
    }

    private Mono<ProfilePromptRunLineage> lineage(
            UUID projectId,
            PublishedPromptLineage published,
            String locale,
            String modelFingerprint,
            Instant capturedAt
    ) {
        if (modelFingerprint == null) {
            return Mono.just(uncalibrated(published));
        }
        String taskFingerprint = fingerprints.taskFingerprint(
                published.prompt(),
                modelFingerprint,
                locale
        );
        return calibrations.findCurrentPassed(
                        projectId,
                        published.prompt().taskType(),
                        taskFingerprint,
                        capturedAt
                )
                .filter(job -> validAcceptance(
                        job,
                        published,
                        modelFingerprint,
                        locale,
                        capturedAt
                ))
                .map(job -> calibrated(published, job))
                .defaultIfEmpty(uncalibrated(published));
    }

    private static boolean validAcceptance(
            CalibrationJobView job,
            PublishedPromptLineage published,
            String modelFingerprint,
            String locale,
            Instant capturedAt
    ) {
        return job.kind() == CheckKind.ACCEPTANCE
                && job.qualityState() == PromptQualityState.CALIBRATED
                && job.prompt().equals(published.prompt())
                && modelFingerprint.equals(job.modelRuntimeFingerprint())
                && locale.equals(job.locale())
                && job.aggregate() != null
                && job.aggregate().reportDigest() != null
                && job.aggregate().calibratedReliability() != null
                && job.completedAt() != null
                && job.reportExpiresAt() != null
                && capturedAt.isBefore(job.reportExpiresAt());
    }

    private static ProfilePromptRunLineage calibrated(
            PublishedPromptLineage published,
            CalibrationJobView job
    ) {
        return new ProfilePromptRunLineage(
                published.prompt(),
                published.qualityStateAtPublication(),
                PromptQualityState.CALIBRATED,
                job.id(),
                job.aggregate().reportDigest(),
                job.calibrationFingerprint(),
                job.corpusVersion(),
                job.corpusManifestDigest(),
                job.oracleVersion(),
                job.modelRuntimeFingerprint(),
                job.aggregate().calibratedReliability(),
                job.completedAt(),
                job.reportExpiresAt()
        );
    }

    private static ProfilePromptRunLineage uncalibrated(
            PublishedPromptLineage published
    ) {
        return new ProfilePromptRunLineage(
                published.prompt(),
                published.qualityStateAtPublication(),
                PromptQualityState.NEEDS_CHECK,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    private static ProfileRuntimeSnapshot snapshot(
            PublishedProfile profile,
            String effectiveAiMode,
            List<ProfilePromptRunLineage> prompts,
            Instant capturedAt
    ) {
        return new ProfileRuntimeSnapshot(
                SNAPSHOT_VERSION,
                profile.id(),
                profile.profileFamilyId(),
                profile.version(),
                profile.profileSchemaVersion(),
                profile.configFingerprint(),
                profile.requestedAiMode(),
                effectiveAiMode,
                prompts,
                capturedAt,
                profile.scorePolicy()
        );
    }
}
