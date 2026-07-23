package com.svedentsov.qa.iam.application;

import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.domain.IamRoleCodes;
import com.svedentsov.qa.iam.infrastructure.IamAuditEvent;
import com.svedentsov.qa.iam.infrastructure.IamAuditRepository;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class IamAdminProvisioningService {

    private final IamIdentityRepository identityRepository;
    private final IamAuditRepository auditRepository;
    private final IamIdentityNormalizer normalizer;
    private final IamPasswordPolicy passwordPolicy;
    private final PasswordEncoder passwordEncoder;
    private final IamSecurityProperties properties;
    private final TransactionalOperator transactions;
    private final IamCanonicalAuditProducer canonicalAudit;

    public IamAdminProvisioningService(
            IamIdentityRepository identityRepository,
            IamAuditRepository auditRepository,
            IamIdentityNormalizer normalizer,
            IamPasswordPolicy passwordPolicy,
            PasswordEncoder passwordEncoder,
            IamSecurityProperties properties,
            ReactiveTransactionManager transactionManager,
            IamCanonicalAuditProducer canonicalAudit
    ) {
        this.identityRepository = identityRepository;
        this.auditRepository = auditRepository;
        this.normalizer = normalizer;
        this.passwordPolicy = passwordPolicy;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.transactions = TransactionalOperator.create(transactionManager);
        this.canonicalAudit = canonicalAudit;
    }

    public Mono<ProvisioningResult> bootstrap(BootstrapCommand command) {
        NormalizedIdentity identity = normalize(
                command.username(), command.displayName(), command.email()
        );
        passwordPolicy.validateBootstrap(
                command.password(),
                identity.normalizedUsername(),
                identity.normalizedEmail(),
                properties.getBootstrap().isAllowInsecureLocalDefault()
        );
        return encode(command.password()).flatMap(passwordHash ->
                identityRepository.acquireBootstrapLock()
                        .then(identityRepository.countUsers())
                        .flatMap(count -> count > 0
                                ? Mono.just(new ProvisioningResult(false, null, "IAM_ALREADY_INITIALIZED"))
                                : identityRepository.insertLocalHuman(
                                                identity.username(), identity.normalizedUsername(),
                                                identity.email(), identity.normalizedEmail(),
                                                identity.displayName(), passwordHash,
                                                false, null, null
                                        )
                                        .flatMap(userId -> identityRepository.assignRole(
                                                        userId, IamRoleCodes.ADMIN, null, "Initial IAM bootstrap"
                                                )
                                                .then(Mono.defer(() -> {
                                                    IamAuditEvent legacyEvent = new IamAuditEvent(
                                                            Instant.now(), "INITIAL_ADMIN_BOOTSTRAPPED", "SUCCESS",
                                                            null, "bootstrap", "SYSTEM", "USER", userId,
                                                            identity.username(), "Initial IAM bootstrap",
                                                            command.correlationId(), null, Map.of()
                                                    );
                                                    return auditRepository.appendReturningId(legacyEvent)
                                                            .flatMap(legacyAuditId -> canonicalAudit.bootstrapCompleted(
                                                                    legacyAuditId, userId, legacyEvent.occurredAt()
                                                            ));
                                                }))
                                                .thenReturn(new ProvisioningResult(
                                                        true, userId, "IAM_BOOTSTRAP_COMPLETED"
                                                )))
                        )
                        .as(transactions::transactional)
        );
    }

    public Mono<ProvisioningResult> recover(RecoveryCommand command) {
        requireText(command.operator(), "recovery operator");
        requireText(command.reason(), "recovery reason");
        requireText(command.changeTicket(), "recovery change ticket");
        NormalizedIdentity identity = normalize(
                command.username(), command.displayName(), command.email()
        );
        passwordPolicy.validate(
                command.temporaryPassword(), identity.normalizedUsername(), identity.normalizedEmail()
        );
        Instant expiresAt = Instant.now().plus(properties.getTemporaryCredentialTtl());
        return encode(command.temporaryPassword()).flatMap(passwordHash ->
                identityRepository.acquireBootstrapLock()
                        .then(identityRepository.findByNormalizedUsername(identity.normalizedUsername())
                                .flatMap(existing -> identityRepository.recoverLocalHuman(
                                                existing.id(), identity.displayName(), identity.email(),
                                                identity.normalizedEmail(), passwordHash, expiresAt
                                        ).thenReturn(existing.id()))
                                .switchIfEmpty(identityRepository.insertLocalHuman(
                                        identity.username(), identity.normalizedUsername(),
                                        identity.email(), identity.normalizedEmail(), identity.displayName(),
                                        passwordHash, true, expiresAt, null
                                )))
                        .flatMap(userId -> identityRepository.assignRole(
                                        userId, IamRoleCodes.ADMIN, null, command.reason()
                                )
                                .then(Mono.defer(() -> {
                                    IamAuditEvent legacyEvent = new IamAuditEvent(
                                            Instant.now(), "EMERGENCY_ADMIN_RECOVERED", "SUCCESS",
                                            null, command.operator(), "RECOVERY", "USER", userId,
                                            identity.username(), command.reason(), command.correlationId(), null,
                                            Map.of("changeTicket", command.changeTicket())
                                    );
                                    return auditRepository.appendReturningId(legacyEvent)
                                            .flatMap(legacyAuditId -> canonicalAudit.recoveryCompleted(
                                                    legacyAuditId, userId, legacyEvent.occurredAt(),
                                                    command.operator()
                                            ));
                                }))
                                .thenReturn(new ProvisioningResult(
                                        true, userId, "IAM_RECOVERY_COMPLETED"
                                )))
                        .as(transactions::transactional)
        );
    }

    private Mono<String> encode(String rawPassword) {
        return Mono.fromCallable(() -> passwordEncoder.encode(rawPassword))
                .subscribeOn(Schedulers.boundedElastic());
    }

    private NormalizedIdentity normalize(String username, String displayName, String email) {
        String normalizedUsername = normalizer.normalizeUsername(username);
        String normalizedEmail = email == null || email.isBlank() ? null : normalizer.normalizeEmail(email);
        return new NormalizedIdentity(
                java.text.Normalizer.normalize(username, java.text.Normalizer.Form.NFC).strip(),
                normalizedUsername,
                normalizedEmail == null ? null : java.text.Normalizer.normalize(email,
                        java.text.Normalizer.Form.NFC).strip(),
                normalizedEmail,
                normalizer.normalizeDisplayName(displayName)
        );
    }

    private void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IamValidationException("IAM_RECOVERY_METADATA_REQUIRED", name + " is required");
        }
    }

    public record BootstrapCommand(
            String username,
            String displayName,
            String email,
            String password,
            String correlationId
    ) {
    }

    public record RecoveryCommand(
            String username,
            String displayName,
            String email,
            String temporaryPassword,
            String operator,
            String reason,
            String changeTicket,
            String correlationId
    ) {
    }

    public record ProvisioningResult(boolean changed, UUID userId, String code) {
    }

    private record NormalizedIdentity(
            String username,
            String normalizedUsername,
            String email,
            String normalizedEmail,
            String displayName
    ) {
    }
}
