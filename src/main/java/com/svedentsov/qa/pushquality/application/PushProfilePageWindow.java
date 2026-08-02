package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;

/** Bounded offset window shared by profile catalog and version history reads. */
public record PushProfilePageWindow(int limit, int offset) {

    public static final int MAX_LIMIT = 200;
    public static final String FAMILY_DEFAULT_LIMIT = "200";
    public static final String VERSION_DEFAULT_LIMIT = "25";

    public PushProfilePageWindow {
        if (limit < 1 || limit > MAX_LIMIT || offset < 0) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "PROFILE_PAGE_INVALID"
            );
        }
    }
}
