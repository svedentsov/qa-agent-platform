package com.svedentsov.qa.iam.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "app.security.iam")
public class IamSecurityProperties {

    @NotNull
    private Duration temporaryCredentialTtl = Duration.ofHours(24);
    @NotNull
    private Duration recentAuthenticationWindow = Duration.ofMinutes(5);
    @NotNull
    private Duration absoluteSessionTimeout = Duration.ofHours(8);
    @NotNull
    private Duration activityUpdateInterval = Duration.ofMinutes(5);
    @NotNull
    private Duration authorizationLease = Duration.ofSeconds(30);
    @Valid
    @NotNull
    private Bootstrap bootstrap = new Bootstrap();
    @Valid
    @NotNull
    private Recovery recovery = new Recovery();
    @Valid
    @NotNull
    private AuditGovernance audit = new AuditGovernance();

    public Duration getTemporaryCredentialTtl() {
        return temporaryCredentialTtl;
    }

    public void setTemporaryCredentialTtl(Duration temporaryCredentialTtl) {
        this.temporaryCredentialTtl = positive(temporaryCredentialTtl, "temporaryCredentialTtl");
    }

    public Duration getRecentAuthenticationWindow() {
        return recentAuthenticationWindow;
    }

    public void setRecentAuthenticationWindow(Duration recentAuthenticationWindow) {
        this.recentAuthenticationWindow = positive(recentAuthenticationWindow, "recentAuthenticationWindow");
    }

    public Duration getAbsoluteSessionTimeout() {
        return absoluteSessionTimeout;
    }

    public void setAbsoluteSessionTimeout(Duration absoluteSessionTimeout) {
        this.absoluteSessionTimeout = positive(absoluteSessionTimeout, "absoluteSessionTimeout");
    }

    public Duration getActivityUpdateInterval() {
        return activityUpdateInterval;
    }

    public void setActivityUpdateInterval(Duration activityUpdateInterval) {
        this.activityUpdateInterval = positive(activityUpdateInterval, "activityUpdateInterval");
    }

    public Duration getAuthorizationLease() {
        return authorizationLease;
    }

    public void setAuthorizationLease(Duration authorizationLease) {
        this.authorizationLease = positive(authorizationLease, "authorizationLease");
        if (authorizationLease.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalArgumentException("authorizationLease must not exceed 30 seconds");
        }
    }

    public Bootstrap getBootstrap() {
        return bootstrap;
    }

    public void setBootstrap(Bootstrap bootstrap) {
        this.bootstrap = bootstrap;
    }

    public Recovery getRecovery() {
        return recovery;
    }

    public void setRecovery(Recovery recovery) {
        this.recovery = recovery;
    }

    public AuditGovernance getAudit() {
        return audit;
    }

    public void setAudit(AuditGovernance audit) {
        this.audit = audit;
    }

    private Duration positive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    public static class Bootstrap {
        private boolean enabled;
        private boolean failOnEmpty;
        private boolean allowInsecureLocalDefault;
        private String username = "";
        private String displayName = "";
        private String email = "";
        private String password = "";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public boolean isFailOnEmpty() { return failOnEmpty; }
        public void setFailOnEmpty(boolean failOnEmpty) { this.failOnEmpty = failOnEmpty; }
        public boolean isAllowInsecureLocalDefault() { return allowInsecureLocalDefault; }
        public void setAllowInsecureLocalDefault(boolean allowInsecureLocalDefault) {
            this.allowInsecureLocalDefault = allowInsecureLocalDefault;
        }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getDisplayName() { return displayName; }
        public void setDisplayName(String displayName) { this.displayName = displayName; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
    }

    public static class Recovery {
        private boolean enabled;
        private String username = "";
        private String displayName = "";
        private String email = "";
        private String temporaryPassword = "";
        private String operator = "";
        private String reason = "";
        private String changeTicket = "";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getDisplayName() { return displayName; }
        public void setDisplayName(String displayName) { this.displayName = displayName; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getTemporaryPassword() { return temporaryPassword; }
        public void setTemporaryPassword(String temporaryPassword) { this.temporaryPassword = temporaryPassword; }
        public String getOperator() { return operator; }
        public void setOperator(String operator) { this.operator = operator; }
        public String getReason() { return reason; }
        public void setReason(String reason) { this.reason = reason; }
        public String getChangeTicket() { return changeTicket; }
        public void setChangeTicket(String changeTicket) { this.changeTicket = changeTicket; }
    }

    public static class AuditGovernance {
        @Min(1)
        @Max(365)
        private int retentionDays = 365;
        private String retentionOwner = "";
        private String accessOwner = "";
        private String piiOwner = "";
        private String policyReference = "";

        public int getRetentionDays() { return retentionDays; }
        public void setRetentionDays(int retentionDays) { this.retentionDays = retentionDays; }
        public String getRetentionOwner() { return retentionOwner; }
        public void setRetentionOwner(String retentionOwner) { this.retentionOwner = retentionOwner; }
        public String getAccessOwner() { return accessOwner; }
        public void setAccessOwner(String accessOwner) { this.accessOwner = accessOwner; }
        public String getPiiOwner() { return piiOwner; }
        public void setPiiOwner(String piiOwner) { this.piiOwner = piiOwner; }
        public String getPolicyReference() { return policyReference; }
        public void setPolicyReference(String policyReference) { this.policyReference = policyReference; }
    }
}
