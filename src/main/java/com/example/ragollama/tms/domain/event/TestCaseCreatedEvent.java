package com.example.ragollama.tms.domain.event;

import java.util.UUID;

/**
 * Событие создания тест-кейса.
 */
public class TestCaseCreatedEvent extends DomainEvent {

    private final UUID testCaseId;
    private final String title;
    private final String createdBy;

    public TestCaseCreatedEvent(UUID projectId, UUID testCaseId, String title, String createdBy) {
        super(projectId, "TestCaseCreated");
        this.testCaseId = testCaseId;
        this.title = title;
        this.createdBy = createdBy;
    }

    public UUID getTestCaseId() {
        return testCaseId;
    }

    public String getTitle() {
        return title;
    }

    public String getCreatedBy() {
        return createdBy;
    }
}