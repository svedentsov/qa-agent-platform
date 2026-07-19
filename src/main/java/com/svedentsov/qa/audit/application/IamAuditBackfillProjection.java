package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;

public record IamAuditBackfillProjection(
        AuditEventDraft draft,
        TrustedAuditContext trustedContext
) {
}
