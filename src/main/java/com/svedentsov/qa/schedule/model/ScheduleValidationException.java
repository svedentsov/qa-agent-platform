package com.svedentsov.qa.schedule.model;

import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;

public class ScheduleValidationException extends RuntimeException {

    private final SchedulePreviewResponse response;

    public ScheduleValidationException(SchedulePreviewResponse response) {
        super("Валидация запланированной задачи не пройдена");
        this.response = response;
    }

    public SchedulePreviewResponse getResponse() {
        return response;
    }
}
