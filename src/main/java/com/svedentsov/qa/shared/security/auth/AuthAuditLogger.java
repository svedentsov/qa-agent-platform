package com.svedentsov.qa.shared.security.auth;

import com.svedentsov.qa.iam.security.IamSecurityMetrics;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

@Slf4j
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnProperty(
        name = "app.security.identity.jwt.enabled",
        havingValue = "false",
        matchIfMissing = true
)
class AuthAuditLogger {

    private final IamSecurityMetrics metrics;
    private final byte[] hmacKey;

    AuthAuditLogger(IamSecurityMetrics metrics, AuthSecurityProperties properties) {
        this.metrics = metrics;
        this.hmacKey = properties.getLoginThrottle().getHmacSecret()
                .getBytes(StandardCharsets.UTF_8);
    }

    void loginSucceeded(String authenticatedUsername, String remoteAddress, boolean administrator) {
        metrics.authentication("login_success", administrator ? "admin" : "user");
        log.info(
                "security_event=login_success principal_fingerprint={} network_fingerprint={}",
                fingerprint("principal", authenticatedUsername),
                fingerprint("network", remoteAddress)
        );
    }

    void loginFailed(String attemptedUsername, String remoteAddress) {
        metrics.authentication("login_failure");
        log.warn(
                "security_event=login_failure principal_fingerprint={} network_fingerprint={}",
                fingerprint("principal", attemptedUsername),
                fingerprint("network", remoteAddress)
        );
    }

    void loginThrottled(String attemptedUsername, String remoteAddress, long retryAfterSeconds) {
        metrics.authentication("login_throttled");
        log.warn(
                "security_event=login_throttled principal_fingerprint={} network_fingerprint={} retry_after_seconds={}",
                fingerprint("principal", attemptedUsername),
                fingerprint("network", remoteAddress),
                retryAfterSeconds
        );
    }

    void loggedOut(String authenticatedUsername, String remoteAddress) {
        metrics.authentication("logout");
        log.info(
                "security_event=logout principal_fingerprint={} network_fingerprint={}",
                fingerprint("principal", authenticatedUsername),
                fingerprint("network", remoteAddress)
        );
    }

    void reauthenticated(String authenticatedUsername, String remoteAddress, boolean administrator) {
        metrics.authentication("reauthentication_success", administrator ? "admin" : "user");
        log.info(
                "security_event=reauthentication_success principal_fingerprint={} network_fingerprint={}",
                fingerprint("principal", authenticatedUsername),
                fingerprint("network", remoteAddress)
        );
    }

    private String fingerprint(String namespace, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(hmacKey, "HmacSHA256"));
            byte[] digest = mac.doFinal(
                    (namespace + '\0' + safe(value)).getBytes(StandardCharsets.UTF_8)
            );
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("HmacSHA256 is unavailable", impossible);
        }
    }

    private String safe(String value) {
        if (value == null || value.isBlank()) {
            return "unknown";
        }
        return value.trim().replace('\r', '_').replace('\n', '_');
    }
}
