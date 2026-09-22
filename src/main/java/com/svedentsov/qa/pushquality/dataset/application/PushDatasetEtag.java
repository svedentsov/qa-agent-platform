package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_FAILED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_REQUIRED;

/** Strong aggregate ETag codec shared by every temporal dataset command. */
public final class PushDatasetEtag {

    private static final Pattern DATASET_ETAG = Pattern.compile(
        "\"push-dataset-([1-9][0-9]*)\""
    );

    private PushDatasetEtag() {
    }

    public static String forRevision(long revision) {
        if (revision < 1) {
            throw new IllegalArgumentException("revision must be positive");
        }
        return "\"push-dataset-%d\"".formatted(revision);
    }

    public static long requireRevision(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PushQualityFailure(
                PRECONDITION_REQUIRED,
                "PUSH_DATASET_IF_MATCH_REQUIRED"
            );
        }
        Matcher matcher = DATASET_ETAG.matcher(ifMatch.trim());
        if (!matcher.matches()) {
            throw new PushQualityFailure(
                PRECONDITION_FAILED,
                "PUSH_DATASET_IF_MATCH_INVALID"
            );
        }
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException error) {
            throw new PushQualityFailure(
                PRECONDITION_FAILED,
                "PUSH_DATASET_IF_MATCH_INVALID",
                error
            );
        }
    }
}
