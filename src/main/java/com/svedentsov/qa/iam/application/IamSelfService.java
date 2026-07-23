package com.svedentsov.qa.iam.application;

import com.svedentsov.qa.iam.api.IamApiException;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.infrastructure.IamAuditEvent;
import com.svedentsov.qa.iam.infrastructure.IamAuditRepository;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.iam.security.LocalAuthorizationRevocationBus;
import com.svedentsov.qa.shared.security.auth.InvalidCredentialsException;
import com.svedentsov.qa.shared.security.auth.LoginAttemptLimiter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Instant;
import java.util.Map;

@Service
public class IamSelfService {

    private final IamIdentityRepository identities;
    private final IamAuditRepository audit;
    private final IamIdentityNormalizer identityNormalizer;
    private final IamPasswordPolicy passwordPolicy;
    private final PasswordEncoder passwordEncoder;
    private final TransactionalOperator transactions;
    private final LocalAuthorizationRevocationBus revocations;
    private final IamCanonicalAuditProducer canonicalAudit;
    private LoginAttemptLimiter loginAttemptLimiter;

    @Autowired
    public IamSelfService(
            IamIdentityRepository identities,
            IamAuditRepository audit,
            IamIdentityNormalizer identityNormalizer,
            IamPasswordPolicy passwordPolicy,
            PasswordEncoder passwordEncoder,
            ReactiveTransactionManager transactionManager,
            LocalAuthorizationRevocationBus revocations,
            IamCanonicalAuditProducer canonicalAudit
    ) {
        this.identities = identities;
        this.audit = audit;
        this.identityNormalizer = identityNormalizer;
        this.passwordPolicy = passwordPolicy;
        this.passwordEncoder = passwordEncoder;
        this.transactions = TransactionalOperator.create(transactionManager);
        this.revocations = revocations;
        this.canonicalAudit = canonicalAudit;
    }

    public IamSelfService(
            IamIdentityRepository identities,
            IamAuditRepository audit,
            IamIdentityNormalizer identityNormalizer,
            IamPasswordPolicy passwordPolicy,
            PasswordEncoder passwordEncoder,
            ReactiveTransactionManager transactionManager
    ) {
        this(
                identities, audit, identityNormalizer, passwordPolicy, passwordEncoder,
                transactionManager, new LocalAuthorizationRevocationBus(),
                IamCanonicalAuditProducer.failClosedUnconfigured()
        );
    }

    @Autowired(required = false)
    void setLoginAttemptLimiter(LoginAttemptLimiter loginAttemptLimiter) {
        this.loginAttemptLimiter = loginAttemptLimiter;
    }

    public IamSelfService(
            IamIdentityRepository identities,
            IamAuditRepository audit,
            IamIdentityNormalizer identityNormalizer,
            IamPasswordPolicy passwordPolicy,
            PasswordEncoder passwordEncoder,
            ReactiveTransactionManager transactionManager,
            LocalAuthorizationRevocationBus revocations
    ) {
        this(
                identities, audit, identityNormalizer, passwordPolicy, passwordEncoder,
                transactionManager, revocations, IamCanonicalAuditProducer.failClosedUnconfigured()
        );
    }

    public Mono<String> updateProfile(
            IamUserPrincipal principal,
            String displayName,
            String correlationId,
            String remoteAddress
    ) {
        String normalizedDisplayName = identityNormalizer.normalizeDisplayName(displayName);
        return identities.findByIdForUpdate(principal.userId())
                .filter(user -> user.accountType() == IamAccountType.HUMAN)
                .filter(user -> user.status() == IamUserStatus.ACTIVE)
                .filter(user -> user.interactiveLoginAllowed())
                .switchIfEmpty(Mono.error(() -> staleSession()))
                .flatMap(user -> identities.loadEffectiveAccess(user)
                        .filter(access -> access.authorizationStamp().equals(principal.authorizationStamp()))
                        .switchIfEmpty(Mono.error(() -> staleSession()))
                        .then(identities.updateOwnDisplayName(user.id(), normalizedDisplayName))
                        .filter(Boolean::booleanValue)
                        .switchIfEmpty(Mono.error(() -> staleSession()))
                        .then(Mono.defer(() -> {
                            IamAuditEvent legacyEvent = new IamAuditEvent(
                                    Instant.now(), "USER_PROFILE_UPDATED", "SUCCESS",
                                    principal.userId(), principal.getUsername(), "HUMAN",
                                    "USER", principal.userId(), principal.getUsername(),
                                    "Self-service profile update", correlationId,
                                    remoteAddress, Map.of(
                                            "before", Map.of("displayName", user.displayName()),
                                            "after", Map.of("displayName", normalizedDisplayName)
                                    )
                            );
                            return audit.appendReturningId(legacyEvent)
                                    .flatMap(legacyAuditId -> canonicalAudit.userProfileUpdated(
                                            legacyAuditId, principal.userId(), legacyEvent.occurredAt(),
                                            java.util.Set.of("displayName"),
                                            user.status().name(), user.status().name()
                                    ));
                        }))
                        .thenReturn(normalizedDisplayName))
                .as(transactions::transactional);
    }

    public Mono<Void> changePassword(
            IamUserPrincipal principal,
            String currentPassword,
            String newPassword,
            String correlationId,
            String remoteAddress
    ) {
        return identities.findById(principal.userId())
                .switchIfEmpty(Mono.error(InvalidCredentialsException::new))
                .flatMap(user -> matches(currentPassword, user.passwordHash())
                        .filter(Boolean::booleanValue)
                        .switchIfEmpty(Mono.error(InvalidCredentialsException::new))
                        .then(Mono.fromRunnable(() -> passwordPolicy.validate(
                                newPassword, user.normalizedUsername(), user.normalizedEmail()
                        )))
                        .then(matches(newPassword, user.passwordHash()))
                        .flatMap(samePassword -> {
                            if (samePassword) {
                                return Mono.error(new IamValidationException(
                                        "IAM_PASSWORD_REUSE_NOT_ALLOWED",
                                        "Новый пароль должен отличаться от текущего"
                                ));
                            }
                            return encode(newPassword).flatMap(newHash ->
                                    identities.replacePassword(
                                                    user.id(), user.passwordHash(), newHash, true
                                            )
                                            .filter(Boolean::booleanValue)
                                            .switchIfEmpty(Mono.error(InvalidCredentialsException::new))
                                            .then(Mono.defer(() -> {
                                                IamAuditEvent legacyEvent = new IamAuditEvent(
                                                        Instant.now(), "USER_PASSWORD_CHANGED", "SUCCESS",
                                                        principal.userId(), principal.getUsername(), "HUMAN",
                                                        "USER", principal.userId(), principal.getUsername(),
                                                        "Self-service password change", correlationId,
                                                        remoteAddress, Map.of("allSessionsRevoked", true)
                                                );
                                                return audit.appendReturningId(legacyEvent)
                                                        .flatMap(legacyAuditId -> canonicalAudit.userPasswordChanged(
                                                                legacyAuditId, principal.userId(),
                                                                legacyEvent.occurredAt()
                                                        ));
                                            }))
                                            .then(resetLoginThrottle(
                                                    user.username(), "password_change"
                                            ))
                                            .as(transactions::transactional)
                            );
                        }))
                .then()
                .doOnSuccess(ignored -> revocations.revokeUser(principal.userId()));
    }

    private Mono<Void> resetLoginThrottle(String username, String trigger) {
        return loginAttemptLimiter == null
                ? Mono.empty()
                : loginAttemptLimiter.resetFailures(username, trigger).then();
    }

    private Mono<Boolean> matches(String raw, String encoded) {
        return Mono.fromCallable(() -> encoded != null && passwordEncoder.matches(raw, encoded))
                .subscribeOn(Schedulers.boundedElastic());
    }

    private Mono<String> encode(String raw) {
        return Mono.fromCallable(() -> passwordEncoder.encode(raw))
                .subscribeOn(Schedulers.boundedElastic());
    }

    private IamApiException staleSession() {
        return new IamApiException(
                HttpStatus.UNAUTHORIZED,
                "SESSION_STALE",
                "The account or access grants changed. Sign in again."
        );
    }
}
