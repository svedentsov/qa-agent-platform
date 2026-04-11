package com.svedentsov.qa.schedule.infrastructure;

import com.svedentsov.qa.schedule.entity.ScheduledJob;

public interface JobFailureNotifier {
    void onJobFailed(ScheduledJob job, Throwable error);
}
