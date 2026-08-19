package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class IamUserPrincipal implements UserDetails, CredentialsContainer, Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UUID userId;
    private final IamAccountType accountType;
    private final IamIdentitySource identitySource;
    private final String username;
    private final String displayName;
    private final String email;
    private final IamUserStatus status;
    private final boolean interactiveLoginAllowed;
    private final boolean mustChangePassword;
    private final Instant temporaryCredentialExpiresAt;
    private final Instant temporaryCredentialUsedAt;
    private final String authorizationStamp;
    private final Instant authenticatedAt;
    private final Instant sessionStartedAt;
    private final List<String> roles;
    private final Set<String> permissions;
    private final List<GrantedAuthority> authorities;
    private final List<String> projectIds;
    private String passwordHash;

    public IamUserPrincipal(
            UUID userId,
            IamAccountType accountType,
            IamIdentitySource identitySource,
            String username,
            String displayName,
            String email,
            String passwordHash,
            IamUserStatus status,
            boolean interactiveLoginAllowed,
            boolean mustChangePassword,
            Instant temporaryCredentialExpiresAt,
            Instant temporaryCredentialUsedAt,
            String authorizationStamp,
            Instant authenticatedAt,
            Instant sessionStartedAt,
            List<String> roles,
            Set<String> permissions,
            List<GrantedAuthority> authorities
    ) {
        this(
                userId, accountType, identitySource, username, displayName,
                email, passwordHash, status, interactiveLoginAllowed,
                mustChangePassword, temporaryCredentialExpiresAt,
                temporaryCredentialUsedAt, authorizationStamp,
                authenticatedAt, sessionStartedAt, roles, permissions,
                authorities, List.of()
        );
    }

    public IamUserPrincipal(
            UUID userId,
            IamAccountType accountType,
            IamIdentitySource identitySource,
            String username,
            String displayName,
            String email,
            String passwordHash,
            IamUserStatus status,
            boolean interactiveLoginAllowed,
            boolean mustChangePassword,
            Instant temporaryCredentialExpiresAt,
            Instant temporaryCredentialUsedAt,
            String authorizationStamp,
            Instant authenticatedAt,
            Instant sessionStartedAt,
            List<String> roles,
            Set<String> permissions,
            List<GrantedAuthority> authorities,
            List<String> projectIds
    ) {
        this.userId = userId;
        this.accountType = accountType;
        this.identitySource = identitySource;
        this.username = username;
        this.displayName = displayName;
        this.email = email;
        this.passwordHash = passwordHash;
        this.status = status;
        this.interactiveLoginAllowed = interactiveLoginAllowed;
        this.mustChangePassword = mustChangePassword;
        this.temporaryCredentialExpiresAt = temporaryCredentialExpiresAt;
        this.temporaryCredentialUsedAt = temporaryCredentialUsedAt;
        this.authorizationStamp = authorizationStamp;
        this.authenticatedAt = authenticatedAt;
        this.sessionStartedAt = sessionStartedAt;
        this.roles = List.copyOf(roles);
        this.permissions = Set.copyOf(permissions);
        this.authorities = List.copyOf(authorities);
        this.projectIds = List.copyOf(projectIds);
    }

    public UUID userId() { return userId; }
    public IamAccountType accountType() { return accountType; }
    public IamIdentitySource identitySource() { return identitySource; }
    public String displayName() { return displayName; }
    public String email() { return email; }
    public IamUserStatus status() { return status; }
    public boolean interactiveLoginAllowed() { return interactiveLoginAllowed; }
    public boolean mustChangePassword() { return mustChangePassword; }
    public Instant temporaryCredentialExpiresAt() { return temporaryCredentialExpiresAt; }
    public Instant temporaryCredentialUsedAt() { return temporaryCredentialUsedAt; }
    public String authorizationStamp() { return authorizationStamp; }
    public Instant authenticatedAt() { return authenticatedAt; }
    public Instant sessionStartedAt() { return sessionStartedAt; }
    public List<String> roles() { return roles; }
    public Set<String> permissions() { return permissions; }
    public List<String> projectIds() { return projectIds; }

    public IamUserPrincipal withDisplayName(String updatedDisplayName) {
        return new IamUserPrincipal(
                userId,
                accountType,
                identitySource,
                username,
                updatedDisplayName,
                email,
                passwordHash,
                status,
                interactiveLoginAllowed,
                mustChangePassword,
                temporaryCredentialExpiresAt,
                temporaryCredentialUsedAt,
                authorizationStamp,
                authenticatedAt,
                sessionStartedAt,
                roles,
                permissions,
                authorities,
                projectIds
        );
    }

    /**
     * Marks a successful step-up authentication without changing the identity,
     * authorization snapshot, or immutable absolute-session start.
     */
    public IamUserPrincipal withAuthenticatedAt(Instant refreshedAuthenticatedAt) {
        if (refreshedAuthenticatedAt == null) {
            throw new IllegalArgumentException("Authentication time is required");
        }
        return new IamUserPrincipal(
                userId,
                accountType,
                identitySource,
                username,
                displayName,
                email,
                passwordHash,
                status,
                interactiveLoginAllowed,
                mustChangePassword,
                temporaryCredentialExpiresAt,
                temporaryCredentialUsedAt,
                authorizationStamp,
                refreshedAuthenticatedAt,
                sessionStartedAt,
                roles,
                permissions,
                authorities,
                projectIds
        );
    }

    public boolean usesTemporaryCredential() {
        return mustChangePassword
                && temporaryCredentialExpiresAt != null
                && temporaryCredentialUsedAt == null;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return status != IamUserStatus.LOCKED;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        if (!mustChangePassword) {
            return true;
        }
        return temporaryCredentialExpiresAt != null
                && temporaryCredentialExpiresAt.isAfter(Instant.now())
                && temporaryCredentialUsedAt == null;
    }

    @Override
    public boolean isEnabled() {
        return status == IamUserStatus.ACTIVE
                && accountType == IamAccountType.HUMAN
                && identitySource == IamIdentitySource.LOCAL
                && interactiveLoginAllowed;
    }

    @Override
    public void eraseCredentials() {
        passwordHash = null;
    }
}
