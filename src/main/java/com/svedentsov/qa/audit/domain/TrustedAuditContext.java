package com.svedentsov.qa.audit.domain;

import java.util.UUID;

/**
 * Server-owned identity, scope and correlation context. Controllers must never
 * construct this object from actor/scope fields supplied in a request body.
 */
public record TrustedAuditContext(
        AuditPrincipal actor,
        AuditPrincipal initiator,
        AuditPrincipal parentActor,
        UUID impersonatorUserId,
        String authType,
        String tokenFingerprint,
        String remoteAddress,
        String userAgent,
        AuditResourceScope scope,
        AuditCorrelation correlation
) {
}
