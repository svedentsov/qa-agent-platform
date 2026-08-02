package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticVersionSnapshot;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Freezes current profile/prompt/calibration authority at explicit start. */
public interface PushProfileRuntimeSnapshotResolver {

    Mono<ProfileRuntimeSnapshot> resolve(
            UUID projectId,
            PublishedProfile profile,
            String locale,
            SemanticVersionSnapshot runtime,
            Instant capturedAt
    );

    /** Compatibility path for tests and pre-builder profiles. */
    static PushProfileRuntimeSnapshotResolver legacyOnly() {
        return (projectId, profile, locale, runtime, capturedAt) ->
                Mono.just(new ProfileRuntimeSnapshot(
                        "push-profile-run-lineage-v1",
                        profile.id(),
                        profile.profileFamilyId(),
                        profile.version(),
                        profile.profileSchemaVersion(),
                        profile.configFingerprint(),
                        "LEGACY",
                        "LEGACY",
                        List.of(),
                        capturedAt,
                        null
                ));
    }
}
