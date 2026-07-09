package com.svedentsov.qa.schedule.handler;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobHandler;
import com.svedentsov.qa.schedule.model.JobHandlerMetadata;
import org.springframework.stereotype.Component;

@Component
public class ScheduledNoResultJobHandler implements JobHandler, JobHandlerMetadata {

    @Override
    public void execute(ScheduledJob job) {
        // Intentionally no-op: this handler is registered but not result-producing.
    }

    @Override
    public String displayName() {
        return "No-result scheduled handler";
    }

    @Override
    public String description() {
        return "Registered non-result handler used to validate gated scheduled execution constraints.";
    }

    @Override
    public String category() {
        return "validation-fixture";
    }

    @Override
    public boolean enabled() {
        return false;
    }
}
