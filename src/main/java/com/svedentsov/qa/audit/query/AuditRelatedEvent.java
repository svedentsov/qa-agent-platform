package com.svedentsov.qa.audit.query;

public record AuditRelatedEvent(AuditQueryEvent event, Relation relation) {
    public enum Relation {
        CAUSED_BY,
        APPROVAL_CHAIN,
        PARENT_CHILD_RUN,
        SAME_RUN,
        SAME_EXECUTION,
        SAME_TOOL_CALL,
        SAME_TASK,
        SAME_TARGET
    }
}
