package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;

/** One deterministic canonical event derived from an immutable native runtime fact. */
public record AgentRuntimeAuditProjection(
        AuditEventDraft draft,
        TrustedAuditContext trustedContext
) {
}
