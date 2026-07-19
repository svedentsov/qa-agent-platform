package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;

/** One deterministic canonical Audit event derived from a terminal assistant failure. */
public record AssistantTurnAuditProjection(
        AuditEventDraft draft,
        TrustedAuditContext trustedContext
) {
}
