package com.svedentsov.qa.iam.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

public final class AuthorizationStamp {

    private static final String VERSION = "v1";

    private AuthorizationStamp() {
    }

    public static String compute(
            UUID userId,
            long userSecurityVersion,
            List<IamRoleGrant> roles,
            long catalogVersion
    ) {
        StringBuilder framed = new StringBuilder(VERSION)
                .append("|user:").append(userId)
                .append(':').append(userSecurityVersion)
                .append("|catalog:").append(catalogVersion);
        roles.stream()
                .sorted(Comparator.comparing(role -> role.id().toString()))
                .forEach(role -> framed.append("|role:")
                        .append(role.id()).append(':').append(role.securityVersion()));
        try {
            return VERSION + ':' + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(framed.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the JVM", exception);
        }
    }
}
