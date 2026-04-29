package com.svedentsov.qa.schedule.model;

import com.svedentsov.qa.schedule.entity.ScheduledJob;

public interface JobHandler {

    void execute(ScheduledJob job) throws Exception;
}
