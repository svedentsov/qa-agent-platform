package com.svedentsov.qa.shared.security.auth;

import com.svedentsov.qa.iam.security.IamUserPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

import java.time.Instant;
import java.util.List;

public record AuthUser(
        String username,
        String userId,
        String displayName,
        String email,
        List<String> roles,
        List<String> permissions,
        boolean mustChangePassword,
        Instant authenticatedAt,
        String authorizationStamp
) {

    public static AuthUser from(Authentication authentication) {
        if (authentication.getPrincipal() instanceof IamUserPrincipal principal) {
            return new AuthUser(
                    principal.getUsername(),
                    principal.userId().toString(),
                    principal.displayName(),
                    principal.email(),
                    principal.roles(),
                    principal.permissions().stream().sorted().toList(),
                    principal.mustChangePassword(),
                    principal.authenticatedAt(),
                    principal.authorizationStamp()
            );
        }
        String username = authentication.getName();
        List<String> authorities = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority != null && !authority.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
        List<String> roles = authorities.stream()
                .filter(authority -> authority.startsWith("ROLE_"))
                .toList();
        List<String> permissions = authorities.stream()
                .filter(authority -> !authority.startsWith("ROLE_"))
                .toList();
        return new AuthUser(username, username, username, null, roles, permissions,
                false, null, null);
    }
}
