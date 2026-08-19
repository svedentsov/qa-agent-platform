package com.svedentsov.qa.iam.application;

import com.svedentsov.qa.iam.api.CreateUserRequest;
import com.svedentsov.qa.iam.api.DeleteUserRequest;
import com.svedentsov.qa.iam.api.GrantProjectMembershipRequest;
import com.svedentsov.qa.iam.api.IamAdminDtos;
import com.svedentsov.qa.iam.api.IamApiException;
import com.svedentsov.qa.iam.api.RevokeProjectMembershipRequest;
import com.svedentsov.qa.iam.api.UpdateRolePermissionsRequest;
import com.svedentsov.qa.iam.api.UpdateUserAccessRequest;
import com.svedentsov.qa.iam.api.UpdateUserRequest;
import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.domain.EffectiveAccess;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.domain.IamRoleCodes;
import com.svedentsov.qa.iam.domain.IamUserRecord;
import com.svedentsov.qa.iam.domain.PermissionAudience;
import com.svedentsov.qa.iam.domain.PermissionDefinition;
import com.svedentsov.qa.iam.domain.PermissionGrantPolicy;
import com.svedentsov.qa.iam.infrastructure.IamAdminRepository;
import com.svedentsov.qa.iam.infrastructure.IamAuditEvent;
import com.svedentsov.qa.iam.infrastructure.IamAuditRepository;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.iam.security.LocalAuthorizationRevocationBus;
import com.svedentsov.qa.shared.security.auth.LoginAttemptLimiter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.text.Normalizer;
import java.time.Instant;
import java.util.Comparator;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class IamAdminService {

    private final IamAdminRepository adminRepository;
    private final IamIdentityRepository identities;
    private final IamAuditRepository audit;
    private final IamIdentityNormalizer normalizer;
    private final IamPasswordPolicy passwordPolicy;
    private final TemporaryCredentialGenerator credentialGenerator;
    private final PasswordEncoder passwordEncoder;
    private final IamSecurityProperties properties;
    private final TransactionalOperator transactions;
    private final LocalAuthorizationRevocationBus revocations;
    private final IamCanonicalAuditProducer canonicalAudit;
    private LoginAttemptLimiter loginAttemptLimiter;

    @Autowired
    public IamAdminService(
            IamAdminRepository adminRepository,
            IamIdentityRepository identities,
            IamAuditRepository audit,
            IamIdentityNormalizer normalizer,
            IamPasswordPolicy passwordPolicy,
            TemporaryCredentialGenerator credentialGenerator,
            PasswordEncoder passwordEncoder,
            IamSecurityProperties properties,
            ReactiveTransactionManager transactionManager,
            LocalAuthorizationRevocationBus revocations,
            IamCanonicalAuditProducer canonicalAudit
    ) {
        this.adminRepository = adminRepository;
        this.identities = identities;
        this.audit = audit;
        this.normalizer = normalizer;
        this.passwordPolicy = passwordPolicy;
        this.credentialGenerator = credentialGenerator;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.transactions = TransactionalOperator.create(transactionManager);
        this.revocations = revocations;
        this.canonicalAudit = canonicalAudit;
    }

    public IamAdminService(
            IamAdminRepository adminRepository,
            IamIdentityRepository identities,
            IamAuditRepository audit,
            IamIdentityNormalizer normalizer,
            IamPasswordPolicy passwordPolicy,
            TemporaryCredentialGenerator credentialGenerator,
            PasswordEncoder passwordEncoder,
            IamSecurityProperties properties,
            ReactiveTransactionManager transactionManager
    ) {
        this(
                adminRepository, identities, audit, normalizer, passwordPolicy,
                credentialGenerator, passwordEncoder, properties, transactionManager,
                new LocalAuthorizationRevocationBus(),
                IamCanonicalAuditProducer.failClosedUnconfigured()
        );
    }

    @Autowired(required = false)
    void setLoginAttemptLimiter(LoginAttemptLimiter loginAttemptLimiter) {
        this.loginAttemptLimiter = loginAttemptLimiter;
    }

    public IamAdminService(
            IamAdminRepository adminRepository,
            IamIdentityRepository identities,
            IamAuditRepository audit,
            IamIdentityNormalizer normalizer,
            IamPasswordPolicy passwordPolicy,
            TemporaryCredentialGenerator credentialGenerator,
            PasswordEncoder passwordEncoder,
            IamSecurityProperties properties,
            ReactiveTransactionManager transactionManager,
            LocalAuthorizationRevocationBus revocations
    ) {
        this(
                adminRepository, identities, audit, normalizer, passwordPolicy,
                credentialGenerator, passwordEncoder, properties, transactionManager,
                revocations, IamCanonicalAuditProducer.failClosedUnconfigured()
        );
    }

    public Mono<IamAdminDtos.UserPage> listUsers(IamAdminRepository.UserQuery query) {
        return adminRepository.findUsers(query);
    }

    public Mono<IamAdminDtos.UserDetail> getUser(UUID userId) {
        return humanUser(userId).flatMap(user -> Mono.zip(
                identities.loadEffectiveAccess(user),
                adminRepository.findDirectPermissionCodes(userId).collectList()
        ).map(tuple -> toDetail(user, tuple.getT1(), Set.copyOf(tuple.getT2()))));
    }

    public Mono<IamAdminDtos.CreatedUser> createUser(CreateUserRequest request, Actor actor) {
        NormalizedIdentity identity = normalize(request.username(), request.displayName(), request.email());
        String temporaryPassword = generateValidCredential(identity);
        Instant expiresAt = Instant.now().plus(properties.getTemporaryCredentialTtl());
        return encode(temporaryPassword).flatMap(passwordHash ->
                        identities.insertLocalHuman(
                                        identity.username(), identity.normalizedUsername(),
                                        identity.email(), identity.normalizedEmail(), identity.displayName(),
                                        passwordHash, true, expiresAt, actor.userId()
                                )
                                .flatMap(userId -> identities.assignRole(
                                                userId, IamRoleCodes.USER, actor.userId(), reasonOrDefault(
                                                        request.reason(), "User creation"
                                                )
                                        )
                                        .then(Mono.defer(() -> {
                                            IamAuditEvent legacyEvent = event(
                                                    "USER_CREATED", actor, userId, identity.username(),
                                                    request.reason(), Map.of("after", auditFields(
                                                            "status", "ACTIVE",
                                                            "accountType", "HUMAN",
                                                            "identitySource", "LOCAL",
                                                            "defaultRole", IamRoleCodes.USER,
                                                            "temporaryCredentialExpiresAt", expiresAt.toString()
                                                    ))
                                            );
                                            return audit.appendReturningId(legacyEvent)
                                                    .flatMap(legacyAuditId -> canonicalAudit.userCreated(
                                                            legacyAuditId, userId, legacyEvent.occurredAt()
                                                    ));
                                        }))
                                        .thenReturn(userId))
                                .as(transactions::transactional)
                )
                .flatMap(this::getUser)
                .map(user -> new IamAdminDtos.CreatedUser(user, temporaryPassword, expiresAt))
                .onErrorMap(DataIntegrityViolationException.class, exception -> conflict(
                        "IAM_IDENTITY_ALREADY_EXISTS", "Username or email is already in use."
                ));
    }

    public Mono<IamAdminDtos.UserDetail> updateUser(
            UUID userId,
            UpdateUserRequest request,
            Actor actor
    ) {
        return adminRepository.lockUserAndGetVersion(userId)
                .switchIfEmpty(notFound("IAM_USER_NOT_FOUND", "User was not found."))
                .flatMap(version -> checkVersion(version, request.version())
                        .then(humanUser(userId))
                        .flatMap(user -> {
                            if (actor.userId().equals(userId)
                                    && request.status() != UpdateUserRequest.UserStatus.ACTIVE) {
                                return Mono.error(conflict(
                                        "IAM_SELF_DEACTIVATION_FORBIDDEN",
                                        "An administrator cannot disable or lock their own account."
                                ));
                            }
                            String displayName = normalizer.normalizeDisplayName(request.displayName());
                            String normalizedEmail = optionalEmail(request.email());
                            String email = normalizedEmail == null ? null : normalizedText(request.email());
                            Set<String> changedFields = new LinkedHashSet<>();
                            if (!java.util.Objects.equals(user.displayName(), displayName)) {
                                changedFields.add("displayName");
                            }
                            if (!java.util.Objects.equals(user.email(), email)) {
                                changedFields.add("email");
                            }
                            if (!user.status().name().equals(request.status().name())) {
                                changedFields.add("status");
                            }
                            return adminRepository.updateUserProfile(
                                            userId, request.version(), displayName, email, normalizedEmail,
                                            request.status().name(), actor.userId()
                                    )
                                    .then(Mono.defer(() -> {
                                        IamAuditEvent legacyEvent = event(
                                                "USER_PROFILE_UPDATED", actor, userId, user.username(),
                                                request.reason(), Map.of(
                                                        "before", auditFields(
                                                                "displayName", user.displayName(),
                                                                "email", user.email(),
                                                                "status", user.status().name()
                                                        ),
                                                        "after", auditFields(
                                                                "displayName", displayName,
                                                                "email", email,
                                                                "status", request.status().name()
                                                        )
                                                )
                                        );
                                        return audit.appendReturningId(legacyEvent)
                                                .flatMap(legacyAuditId -> canonicalAudit.userProfileUpdated(
                                                        legacyAuditId, userId, legacyEvent.occurredAt(),
                                                        changedFields, user.status().name(), request.status().name()
                                                ));
                                    }));
                        }))
                .as(transactions::transactional)
                .then(getUser(userId))
                .onErrorMap(IamAdminRepository.IamRepositoryConflictException.class,
                        exception -> conflict(exception.code(), "The user was changed by another request."))
                .onErrorMap(DataIntegrityViolationException.class, exception -> mapConstraint(exception))
                .doOnSuccess(ignored -> revocations.revokeUser(userId));
    }

    public Mono<Void> deleteUser(
            UUID userId,
            DeleteUserRequest request,
            Actor actor,
            IamUserPrincipal principal
    ) {
        requireReason(request.reason(), "User deletion requires a reason.");
        if (actor.userId().equals(userId)) {
            return Mono.error(conflict(
                    "IAM_SELF_DELETION_FORBIDDEN",
                    "An administrator cannot delete their own account."
            ));
        }
        requireFresh(principal);
        return adminRepository.lockUserAndGetVersion(userId)
                .switchIfEmpty(notFound("IAM_USER_NOT_FOUND", "User was not found."))
                .flatMap(version -> checkVersion(version, request.version()))
                .then(humanUser(userId))
                .flatMap(user -> Mono.zip(
                        identities.findRoles(userId).collectList(),
                        adminRepository.findDirectPermissionCodes(userId).collectList()
                ).flatMap(access -> {
                    Set<String> roleCodes = access.getT1().stream()
                            .map(role -> role.code())
                            .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
                    Set<String> permissionCodes = Set.copyOf(access.getT2());
                    return adminRepository.tombstoneUser(userId, request.version(), actor.userId())
                            .then(adminRepository.replaceUserRoles(
                                    userId, Set.of(), actor.userId(), request.reason()
                            ))
                            .then(adminRepository.replaceDirectPermissions(
                                    userId, Set.of(), actor.userId(), request.reason()
                            ))
                            .then(Mono.defer(() -> {
                                IamAuditEvent legacyEvent = event(
                                        "USER_PROFILE_UPDATED", actor, userId, user.username(),
                                        request.reason(), Map.of(
                                                "operation", "DELETE",
                                                "before", auditFields(
                                                        "username", user.username(),
                                                        "displayName", user.displayName(),
                                                        "email", user.email(),
                                                        "status", user.status().name(),
                                                        "roles", roleCodes.stream().sorted().toList(),
                                                        "directPermissions", permissionCodes.stream().sorted().toList()
                                                ),
                                                "after", auditFields(
                                                        "displayName", "Удалённый пользователь",
                                                        "email", null,
                                                        "status", "DISABLED",
                                                        "roles", List.of(),
                                                        "directPermissions", List.of(),
                                                        "interactiveLoginAllowed", false
                                                )
                                        )
                                );
                                return audit.appendReturningId(legacyEvent)
                                        .flatMap(legacyAuditId -> canonicalAudit.userProfileUpdated(
                                                legacyAuditId, userId, legacyEvent.occurredAt(),
                                                Set.of("displayName", "email", "status"),
                                                user.status().name(), "DISABLED"
                                        ));
                            }));
                }))
                .as(transactions::transactional)
                .onErrorMap(IamAdminRepository.IamRepositoryConflictException.class,
                        exception -> conflict(exception.code(), "The user was changed by another request."))
                .onErrorMap(DataIntegrityViolationException.class, this::mapConstraint)
                .doOnSuccess(ignored -> revocations.revokeUser(userId))
                .then();
    }

    public Mono<IamAdminDtos.UserDetail> replaceAccess(
            UUID userId,
            UpdateUserAccessRequest request,
            Actor actor,
            IamUserPrincipal principal
    ) {
        Set<String> directPermissions = validateDirectPermissions(request.directPermissions());
        requireReason(request.reason(), "Access changes require a reason.");
        return adminRepository.lockUserAndGetVersion(userId)
                .switchIfEmpty(notFound("IAM_USER_NOT_FOUND", "User was not found."))
                .flatMap(version -> checkVersion(version, request.version()))
                .then(humanUser(userId))
                        .flatMap(user -> Mono.zip(
                                identities.findRoles(userId).collectList(),
                                adminRepository.findRoleCodes(request.roleIds()),
                                adminRepository.findDirectPermissionCodes(userId).collectList()
                        )
                        .flatMap(tuple -> {
                            Set<String> currentRoles = tuple.getT1().stream()
                                    .map(role -> role.code()).collect(java.util.stream.Collectors.toSet());
                            Set<String> requestedRoles = tuple.getT2();
                            if (requestedRoles.size() != request.roleIds().size()) {
                                return Mono.error(validation(
                                        "IAM_ROLE_INVALID", "One or more roles do not exist or are archived."
                                ));
                            }
                            boolean adminChanged = currentRoles.contains(IamRoleCodes.ADMIN)
                                    != requestedRoles.contains(IamRoleCodes.ADMIN);
                            if (actor.userId().equals(userId)
                                    && currentRoles.contains(IamRoleCodes.ADMIN)
                                    && !requestedRoles.contains(IamRoleCodes.ADMIN)) {
                                return Mono.error(conflict(
                                        "IAM_SELF_ADMIN_REMOVAL_FORBIDDEN",
                                        "An administrator cannot remove their own administrator role."
                                ));
                            }
                            if (adminChanged && !request.confirmed()) {
                                return Mono.error(validation(
                                        "IAM_ADMIN_CHANGE_CONFIRMATION_REQUIRED",
                                        "Administrator role changes require explicit confirmation."
                                ));
                            }
                            return requireFreshIf(adminChanged, principal)
                                    .then(adminRepository.replaceUserRoles(
                                            userId, request.roleIds(), actor.userId(), request.reason()
                                    ))
                                    .then(adminRepository.replaceDirectPermissions(
                                            userId, directPermissions, actor.userId(), request.reason()
                                    ))
                                    .then(Mono.defer(() -> {
                                        Set<String> currentPermissions = Set.copyOf(tuple.getT3());
                                        IamAuditEvent legacyEvent = event(
                                                "USER_ACCESS_REPLACED", actor, userId, user.username(),
                                                request.reason(), Map.of(
                                                        "before", Map.of(
                                                                "roles", currentRoles.stream().sorted().toList(),
                                                                "directPermissions", currentPermissions.stream().sorted().toList()
                                                        ),
                                                        "after", Map.of(
                                                                "roles", requestedRoles.stream().sorted().toList(),
                                                                "directPermissions", directPermissions.stream().sorted().toList()
                                                        ),
                                                        "administratorRoleChanged", adminChanged
                                                )
                                        );
                                        return audit.appendReturningId(legacyEvent)
                                                .flatMap(legacyAuditId -> canonicalAudit.userAccessReplaced(
                                                        legacyAuditId, userId, legacyEvent.occurredAt(),
                                                        currentRoles, requestedRoles,
                                                        currentPermissions, directPermissions
                                                ));
                                    }));
                        }))
                .as(transactions::transactional)
                .then(getUser(userId))
                .onErrorMap(DataIntegrityViolationException.class, this::mapConstraint)
                .doOnSuccess(ignored -> revocations.revokeUser(userId));
    }

    public Mono<IamAdminDtos.TemporaryPassword> resetTemporaryPassword(
            UUID userId,
            String reason,
            Actor actor,
            IamUserPrincipal principal
    ) {
        requireReason(reason, "Temporary password reset requires a reason.");
        if (actor.userId().equals(userId)) {
            return Mono.error(conflict(
                    "IAM_SELF_PASSWORD_RESET_FORBIDDEN",
                    "Use self-service password change for your own account."
            ));
        }
        requireFresh(principal);
        String credential = credentialGenerator.generate();
        Instant expiresAt = Instant.now().plus(properties.getTemporaryCredentialTtl());
        return humanUser(userId)
                .flatMap(user -> encode(credential).flatMap(hash ->
                        adminRepository.resetTemporaryPassword(userId, hash, expiresAt, actor.userId())
                                .filter(Boolean::booleanValue)
                                .switchIfEmpty(Mono.error(validation(
                                        "IAM_PASSWORD_RESET_UNSUPPORTED",
                                        "Only local human accounts support password reset."
                                )))
                                .then(Mono.defer(() -> {
                                    IamAuditEvent legacyEvent = event(
                                            "USER_TEMPORARY_PASSWORD_RESET", actor, userId, user.username(),
                                            reason, Map.of(
                                                    "before", auditFields(
                                                            "mustChangePassword", user.mustChangePassword(),
                                                            "temporaryCredentialExpiresAt", instantText(
                                                                    user.temporaryCredentialExpiresAt()
                                                            )
                                                    ),
                                                    "after", auditFields(
                                                            "mustChangePassword", true,
                                                            "temporaryCredentialExpiresAt", expiresAt.toString(),
                                                            "allSessionsRevoked", true
                                                    )
                                            )
                                    );
                                    return audit.appendReturningId(legacyEvent)
                                            .flatMap(legacyAuditId -> canonicalAudit.temporaryPasswordReset(
                                                    legacyAuditId, userId, legacyEvent.occurredAt()
                                            ));
                                }))
                                .then(resetLoginThrottle(user.username(), "password_reset"))
                                .as(transactions::transactional)
                ))
                .thenReturn(new IamAdminDtos.TemporaryPassword(credential, expiresAt))
                .doOnSuccess(ignored -> revocations.revokeUser(userId));
    }

    private Mono<Void> resetLoginThrottle(String username, String trigger) {
        return loginAttemptLimiter == null
                ? Mono.empty()
                : loginAttemptLimiter.resetFailures(username, trigger).then();
    }

    public Mono<Void> revokeSessions(UUID userId, String reason, Actor actor) {
        requireReason(reason, "Session revocation requires a reason.");
        return humanUser(userId)
                .flatMap(user -> identities.revokeSessions(userId)
                        .then(Mono.defer(() -> {
                            IamAuditEvent legacyEvent = event(
                                    "USER_SESSIONS_REVOKED", actor, userId, user.username(), reason,
                                    Map.of(
                                            "before", Map.of("securityVersion", user.securityVersion()),
                                            "after", Map.of("securityVersion", user.securityVersion() + 1)
                                    )
                            );
                            return audit.appendReturningId(legacyEvent)
                                    .flatMap(legacyAuditId -> canonicalAudit.userSessionsRevoked(
                                            legacyAuditId, userId, legacyEvent.occurredAt()
                                    ));
                        })))
                .as(transactions::transactional)
                .doOnSuccess(ignored -> revocations.revokeUser(userId));
    }

    public Mono<List<IamAdminDtos.ProjectMembership>> listProjectMemberships(
            UUID projectId,
            boolean includeRevoked
    ) {
        return requireProject(projectId)
                .then(adminRepository.findProjectMemberships(
                        projectId, includeRevoked).collectList());
    }

    public Mono<IamAdminDtos.ProjectMembershipMutation> grantProjectMembership(
            UUID projectId,
            UUID userId,
            GrantProjectMembershipRequest request,
            Actor actor,
            IamUserPrincipal principal
    ) {
        requireReason(request.reason(),
                "Project membership grants require a reason.");
        requireFresh(principal);
        Instant now = Instant.now();
        return requireProject(projectId)
                .then(membershipTarget(userId))
                .then(adminRepository.grantProjectMembership(
                        projectId,
                        userId,
                        actor.userId(),
                        request.reason().trim(),
                        now
                ))
                .switchIfEmpty(Mono.error(conflict(
                        "IAM_PROJECT_MEMBERSHIP_NOT_GRANTABLE",
                        "The project membership cannot be granted."
                )))
                .flatMap(mutation -> mutation.changed()
                        ? appendProjectMembershipAudit(
                                "PROJECT_MEMBERSHIP_GRANTED",
                                mutation.membership(),
                                actor,
                                request.reason(),
                                true
                        ).thenReturn(mutation)
                        : Mono.just(mutation))
                .as(transactions::transactional)
                .onErrorMap(DataIntegrityViolationException.class, this::mapConstraint)
                .doOnSuccess(mutation -> {
                    if (mutation != null && mutation.changed()) {
                        revocations.revokeUser(mutation.membership().userId());
                    }
                });
    }

    public Mono<IamAdminDtos.ProjectMembershipMutation> revokeProjectMembership(
            UUID projectId,
            UUID membershipId,
            RevokeProjectMembershipRequest request,
            Actor actor,
            IamUserPrincipal principal
    ) {
        requireReason(request.reason(),
                "Project membership revocation requires a reason.");
        requireFresh(principal);
        Instant now = Instant.now();
        return requireProject(projectId)
                .then(adminRepository.revokeProjectMembership(
                        projectId,
                        membershipId,
                        request.revision(),
                        actor.userId(),
                        request.reason().trim(),
                        now
                ))
                .switchIfEmpty(Mono.error(conflict(
                        "IAM_PROJECT_MEMBERSHIP_VERSION_CONFLICT",
                        "The project membership was changed or does not exist."
                )))
                .flatMap(mutation -> mutation.changed()
                        ? appendProjectMembershipAudit(
                                "PROJECT_MEMBERSHIP_REVOKED",
                                mutation.membership(),
                                actor,
                                request.reason(),
                                false
                        ).thenReturn(mutation)
                        : Mono.just(mutation))
                .as(transactions::transactional)
                .onErrorMap(DataIntegrityViolationException.class, this::mapConstraint)
                .doOnSuccess(mutation -> {
                    if (mutation != null && mutation.changed()) {
                        revocations.revokeUser(mutation.membership().userId());
                    }
                });
    }

    private Mono<Void> appendProjectMembershipAudit(
            String eventType,
            IamAdminDtos.ProjectMembership membership,
            Actor actor,
            String reason,
            boolean granted
    ) {
        String before = granted ? "ABSENT" : "ACTIVE";
        String after = granted ? "ACTIVE" : "REVOKED";
        IamAuditEvent legacyEvent = event(
                eventType,
                actor,
                membership.id(),
                membership.projectId() + ":" + membership.userId(),
                reason,
                Map.of(
                        "projectId", membership.projectId().toString(),
                        "userId", membership.userId().toString(),
                        "before", Map.of("membership", before),
                        "after", Map.of("membership", after)
                )
        );
        return audit.appendReturningId(legacyEvent)
                .flatMap(legacyAuditId -> granted
                        ? canonicalAudit.projectMembershipGranted(
                                legacyAuditId,
                                membership.id(),
                                membership.projectId(),
                                membership.userId(),
                                legacyEvent.occurredAt()
                        )
                        : canonicalAudit.projectMembershipRevoked(
                                legacyAuditId,
                                membership.id(),
                                membership.projectId(),
                                membership.userId(),
                                legacyEvent.occurredAt()
                        ));
    }

    private Mono<Void> requireProject(UUID projectId) {
        if (projectId == null) {
            return notFound("IAM_PROJECT_NOT_FOUND", "Project was not found.");
        }
        return adminRepository.projectExists(projectId)
                .filter(Boolean.TRUE::equals)
                .switchIfEmpty(notFound(
                        "IAM_PROJECT_NOT_FOUND", "Project was not found."))
                .then();
    }

    private Mono<IamUserRecord> membershipTarget(UUID userId) {
        return identities.findById(userId)
                .filter(user -> user.accountType() == IamAccountType.HUMAN)
                .filter(user -> user.identitySource() == IamIdentitySource.LOCAL)
                .filter(user -> user.status() == com.svedentsov.qa.iam.domain.IamUserStatus.ACTIVE)
                .filter(IamUserRecord::interactiveLoginAllowed)
                .switchIfEmpty(notFound(
                        "IAM_PROJECT_MEMBERSHIP_TARGET_NOT_FOUND",
                        "An active local human user was not found."
                ));
    }

    public Mono<List<IamAdminDtos.RoleSummary>> listRoles() {
        return adminRepository.findRoles().collectList();
    }

    public Mono<IamAdminDtos.RoleSummary> getRole(UUID roleId) {
        return adminRepository.findRole(roleId)
                .switchIfEmpty(notFound("IAM_ROLE_NOT_FOUND", "Role was not found."));
    }

    public Mono<List<IamAdminDtos.PermissionItem>> listPermissions() {
        return adminRepository.findPermissions().collectList();
    }

    public Mono<IamAdminDtos.RoleImpact> replaceRolePermissions(
            UUID roleId,
            UpdateRolePermissionsRequest request,
            Actor actor
    ) {
        requireReason(request.reason(), "Role permission changes require a reason.");
        return adminRepository.lockRole(roleId)
                .switchIfEmpty(notFound("IAM_ROLE_NOT_FOUND", "Role was not found."))
                .flatMap(role -> {
                    if (role.version() != request.version()) {
                        return Mono.error(conflict(
                                "IAM_VERSION_CONFLICT", "The role was changed by another request."
                        ));
                    }
                    if (!role.editable() || IamRoleCodes.ADMIN.equals(role.code())) {
                        return Mono.error(conflict(
                                "IAM_SYSTEM_ROLE_NOT_EDITABLE", "This system role cannot be edited."
                        ));
                    }
                    Set<String> permissions = validateRolePermissions(role, request.permissions());
                    return adminRepository.replaceRolePermissions(
                                    roleId, permissions, actor.userId(), request.reason()
                            )
                            .then(Mono.defer(() -> {
                                Set<String> currentPermissions = Set.copyOf(role.permissions());
                                IamAuditEvent legacyEvent = event(
                                        "ROLE_PERMISSIONS_REPLACED", actor, roleId, role.code(),
                                        request.reason(), Map.of(
                                                "before", Map.of(
                                                        "permissions", currentPermissions.stream().sorted().toList()
                                                ),
                                                "after", Map.of(
                                                        "permissions", permissions.stream().sorted().toList()
                                                ),
                                                "affectedUsers", role.userCount()
                                        )
                                );
                                return audit.appendReturningId(legacyEvent)
                                        .flatMap(legacyAuditId -> canonicalAudit.rolePermissionsReplaced(
                                                legacyAuditId, roleId, legacyEvent.occurredAt(),
                                                currentPermissions, permissions
                                        ));
                            }))
                            .thenReturn(role.userCount());
                })
                .as(transactions::transactional)
                .flatMap(affected -> getRole(roleId).map(role -> new IamAdminDtos.RoleImpact(
                        role, affected, true
                )))
                .onErrorMap(DataIntegrityViolationException.class, this::mapConstraint)
                .doOnSuccess(ignored -> revocations.revokeAll());
    }

    public void requireFresh(IamUserPrincipal principal) {
        Instant authenticatedAt = principal.authenticatedAt();
        if (authenticatedAt == null
                || authenticatedAt.isBefore(Instant.now().minus(properties.getRecentAuthenticationWindow()))) {
            throw new IamApiException(
                    HttpStatus.FORBIDDEN,
                    "RECENT_AUTH_REQUIRED",
                    "Recent authentication is required for this operation."
            );
        }
    }

    private Mono<Void> requireFreshIf(boolean required, IamUserPrincipal principal) {
        if (required) {
            requireFresh(principal);
        }
        return Mono.empty();
    }

    private Set<String> validateDirectPermissions(Set<String> values) {
        return normalizePermissionCodes(values, true, false);
    }

    private Set<String> validateRolePermissions(
            IamAdminDtos.RoleSummary role,
            Set<String> values
    ) {
        Set<String> normalized = normalizePermissionCodes(values, false, true);
        if (IamRoleCodes.USER.equals(role.code())) {
            LinkedHashSet<String> withBaseline = new LinkedHashSet<>(normalized);
            withBaseline.add(IamPermissionCatalog.PLATFORM_USE);
            return Set.copyOf(withBaseline);
        }
        return normalized;
    }

    private Set<String> normalizePermissionCodes(
            Set<String> values,
            boolean direct,
            boolean role
    ) {
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String value : values == null ? Set.<String>of() : values) {
            String code = value == null ? "" : value.trim().toUpperCase(java.util.Locale.ROOT);
            PermissionDefinition definition;
            try {
                definition = IamPermissionCatalog.requireDefinition(code);
            } catch (IamPermissionCatalog.UnknownPermissionException exception) {
                throw validation("IAM_PERMISSION_INVALID", "Unknown permission: " + code);
            }
            boolean allowed = definition.enabled() && definition.audience() == PermissionAudience.HUMAN;
            if (direct) {
                allowed = allowed && definition.directGrantAllowed()
                        && definition.grantPolicy() == PermissionGrantPolicy.ASSIGNABLE;
            }
            if (role) {
                allowed = allowed && (definition.grantPolicy() == PermissionGrantPolicy.ASSIGNABLE
                        || definition.grantPolicy() == PermissionGrantPolicy.BASELINE);
            }
            if (!allowed) {
                throw validation(
                        "IAM_PERMISSION_NOT_ASSIGNABLE",
                        "Permission cannot be assigned in this context: " + code
                );
            }
            normalized.add(code);
        }
        return Set.copyOf(normalized);
    }

    private IamAdminDtos.UserDetail toDetail(
            IamUserRecord user,
            EffectiveAccess access,
            Set<String> directPermissions
    ) {
        List<IamAdminDtos.RoleRef> roles = access.roles().stream()
                .map(role -> new IamAdminDtos.RoleRef(
                        role.id(), role.code(), role.name(), role.system() ? "SYSTEM" : "CUSTOM"
                ))
                .toList();
        List<IamAdminDtos.EffectivePermission> permissions = access.permissions().stream()
                .sorted(Comparator.comparingInt(code -> IamPermissionCatalog.requireDefinition(code).displayOrder()))
                .map(code -> new IamAdminDtos.EffectivePermission(
                        code,
                        access.provenance().getOrDefault(code, List.of()).stream()
                                .map(source -> new IamAdminDtos.PermissionSource(
                                        source.source(), source.sourceId(), source.sourceCode()
                                )).toList()
                ))
                .toList();
        return new IamAdminDtos.UserDetail(
                user.id(), user.username(), user.displayName(), user.email(), user.status().name(),
                user.mustChangePassword(), roles, directPermissions, permissions,
                user.lastLoginAt(), user.lastActivityAt(), user.version()
        );
    }

    private Mono<IamUserRecord> humanUser(UUID userId) {
        return identities.findById(userId)
                .filter(user -> user.accountType() == IamAccountType.HUMAN)
                .filter(user -> !isDeleted(user))
                .switchIfEmpty(notFound("IAM_USER_NOT_FOUND", "User was not found."));
    }

    private boolean isDeleted(IamUserRecord user) {
        return user.status().name().equals("DISABLED")
                && !user.interactiveLoginAllowed()
                && user.username().equals("deleted-" + user.id());
    }

    private NormalizedIdentity normalize(String username, String displayName, String email) {
        String normalizedUsername = normalizer.normalizeUsername(username);
        String normalizedEmail = optionalEmail(email);
        return new NormalizedIdentity(
                normalizedText(username), normalizedUsername,
                normalizedEmail == null ? null : normalizedText(email), normalizedEmail,
                normalizer.normalizeDisplayName(displayName)
        );
    }

    private String optionalEmail(String email) {
        return email == null || email.isBlank() ? null : normalizer.normalizeEmail(email);
    }

    private String generateValidCredential(NormalizedIdentity identity) {
        for (int attempt = 0; attempt < 16; attempt++) {
            String value = credentialGenerator.generate();
            try {
                passwordPolicy.validate(value, identity.normalizedUsername(), identity.normalizedEmail());
                return value;
            } catch (IamValidationException ignored) {
                // Generate another cryptographically random value if a policy edge case matches.
            }
        }
        throw new IllegalStateException("Unable to generate a policy-compliant temporary credential");
    }

    private Mono<String> encode(String raw) {
        return Mono.fromCallable(() -> passwordEncoder.encode(raw))
                .subscribeOn(Schedulers.boundedElastic());
    }

    private Mono<Void> checkVersion(long actual, long expected) {
        return actual == expected ? Mono.empty() : Mono.error(conflict(
                "IAM_VERSION_CONFLICT", "The resource was changed by another request."
        ));
    }

    private IamAuditEvent event(
            String type,
            Actor actor,
            UUID targetId,
            String targetIdentifier,
            String reason,
            Map<String, Object> metadata
    ) {
        return new IamAuditEvent(
                Instant.now(), type, "SUCCESS", actor.userId(), actor.username(), "HUMAN",
                type.startsWith("ROLE_")
                        ? "ROLE"
                        : type.startsWith("PROJECT_MEMBERSHIP_")
                                ? "PROJECT_MEMBERSHIP"
                                : "USER",
                targetId, targetIdentifier,
                reasonOrDefault(reason, type), actor.correlationId(), actor.remoteAddress(), metadata
        );
    }

    private RuntimeException mapConstraint(DataIntegrityViolationException exception) {
        String message = exception.getMostSpecificCause().getMessage();
        if (message != null && message.contains("at least one active administrator")) {
            return conflict("IAM_LAST_ADMIN_REQUIRED", "At least one active administrator is required.");
        }
        return conflict("IAM_CONSTRAINT_VIOLATION", "The requested IAM change violates a safety constraint.");
    }

    private IamApiException conflict(String code, String message) {
        return new IamApiException(HttpStatus.CONFLICT, code, message);
    }

    private IamApiException validation(String code, String message) {
        return new IamApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    private <T> Mono<T> notFound(String code, String message) {
        return Mono.error(new IamApiException(HttpStatus.NOT_FOUND, code, message));
    }

    private void requireReason(String reason, String message) {
        if (reason == null || reason.isBlank()) {
            throw validation("IAM_REASON_REQUIRED", message);
        }
    }

    private String reasonOrDefault(String reason, String fallback) {
        return reason == null || reason.isBlank() ? fallback : reason.trim();
    }

    private String normalizedText(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC).strip();
    }

    private Map<String, Object> auditFields(Object... keyValues) {
        if (keyValues.length % 2 != 0) {
            throw new IllegalArgumentException("Audit fields require key/value pairs");
        }
        LinkedHashMap<String, Object> fields = new LinkedHashMap<>();
        for (int index = 0; index < keyValues.length; index += 2) {
            fields.put(String.valueOf(keyValues[index]), keyValues[index + 1]);
        }
        return Collections.unmodifiableMap(fields);
    }

    private String instantText(Instant value) {
        return value == null ? null : value.toString();
    }

    public record Actor(UUID userId, String username, String correlationId, String remoteAddress) {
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
