package com.svedentsov.qa.pushquality.application.run;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;

import java.util.LinkedHashMap;
import java.util.Map;

/** Pure canonical projections shared by run-start and run-rescore snapshots. */
public final class PushEvaluationSnapshotSupport {

    private PushEvaluationSnapshotSupport() {
    }

    public static Map<String, Object> stableProfileRuntime(
        ProfileRuntimeSnapshot runtime
    ) {
        Map<String, Object> stable = new LinkedHashMap<>();
        stable.put("schemaVersion", runtime.schemaVersion());
        stable.put("profileId", runtime.profileId().toString());
        stable.put(
            "profileFamilyId",
            runtime.profileFamilyId().toString()
        );
        stable.put("profileVersion", runtime.profileVersion());
        stable.put(
            "profileSchemaVersion",
            runtime.profileSchemaVersion()
        );
        stable.put(
            "profileConfigFingerprint",
            runtime.profileConfigFingerprint()
        );
        stable.put("requestedAiMode", runtime.requestedAiMode());
        stable.put("effectiveAiMode", runtime.effectiveAiMode());
        if (runtime.scorePolicy() != null) {
            stable.put("scorePolicy", runtime.scorePolicy());
        }
        stable.put(
            "evaluatorPublication",
            runtime.evaluatorPublication()
        );
        if (!runtime.evaluatorInferenceManifests().isEmpty()) {
            stable.put(
                "evaluatorInferenceManifests",
                runtime.evaluatorInferenceManifests()
            );
        }
        return Map.copyOf(stable);
    }
}
