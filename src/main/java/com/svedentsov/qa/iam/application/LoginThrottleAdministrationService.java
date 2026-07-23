package com.svedentsov.qa.iam.application;

import com.svedentsov.qa.iam.infrastructure.IamAuditEvent;
import com.svedentsov.qa.iam.infrastructure.IamAuditRepository;
import com.svedentsov.qa.shared.security.auth.LoginAttemptLimiter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnProperty(
        name = "app.security.identity.jwt.enabled",
        havingValue = "false",
        matchIfMissing = true
)
public final class LoginThrottleAdministrationService {

    private final LoginAttemptLimiter limiter;
    private final IamAuditRepository audit;
    private final TransactionalOperator transactions;

    public LoginThrottleAdministrationService(
            LoginAttemptLimiter limiter,
            IamAuditRepository audit,
            ReactiveTransactionManager transactionManager
    ) {
        this.limiter = limiter;
        this.audit = audit;
        this.transactions = TransactionalOperator.create(transactionManager);
    }

    public Mono<Void> reset(
            String username,
            String reason,
            Actor actor
    ) {
        return limiter.resetFailures(username, "administrative")
                .flatMap(result -> {
                    Instant occurredAt = Instant.now();
                    IamAuditEvent event = new IamAuditEvent(
                            occurredAt,
                            "LOGIN_THROTTLE_RESET",
                            "SUCCESS",
                            actor.userId(),
                            null,
                            "HUMAN",
                            "LOGIN_PRINCIPAL",
                            null,
                            result.principalFingerprint(),
                            reason.trim(),
                            actor.correlationId(),
                            null,
                            Map.of(
                                    "removedStates", result.removedStates(),
                                    "scope", "ACCOUNT_FAILURES",
                                    "rawPrincipalStored", false
                            )
                    );
                    return audit.append(event);
                })
                .as(transactions::transactional)
                .then();
    }

    public record Actor(UUID userId, String correlationId) {
    }
}
