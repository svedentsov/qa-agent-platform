package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventCatalog;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class AuditEventCatalogTest {

    private static final Pattern STABLE_TYPE = Pattern.compile("[a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*){2,}");

    @Test
    void catalogContainsTheCompleteP0EventSetWithoutDuplicates() {
        assertThat(AuditEventCatalog.definitions()).hasSize(44);
        assertThat(AuditEventCatalog.eventTypes()).hasSize(44).contains(
                "auth.login.succeeded",
                "authorization.request.denied",
                "access.role.permissions_replaced",
                "access.bootstrap.completed",
                "access.user.password_changed",
                "agent.delegation.started",
                "agent.approval.approved",
                "agent.side_effect.failed",
                "assistant.turn.failed",
                "system.settings.updated",
                "integration.delivery.failed",
                "audit.event.sensitive_viewed",
                "audit.export.downloaded",
                "audit.retention.completed"
        );
    }

    @Test
    void everyDefinitionHasStableIdentityAndBoundedMetadataPolicy() {
        AuditEventCatalog.definitions().forEach(definition -> {
            assertThat(definition.eventType()).matches(STABLE_TYPE);
            assertThat(definition.schemaVersion()).isPositive();
            assertThat(definition.action()).isEqualTo(
                    definition.eventType().substring(definition.eventType().lastIndexOf('.') + 1)
            );
            assertThat(definition.summaryCode()).isEqualTo("audit." + definition.eventType());
            assertThat(definition.retentionClass()).isNotBlank();
            assertThat(definition.requiredMetadataKeys())
                    .isSubsetOf(definition.allowedMetadataKeys());
        });
    }

    @Test
    void noDynamicIdentifierIsEmbeddedInEventType() {
        assertThat(AuditEventCatalog.eventTypes())
                .allSatisfy(type -> assertThat(type)
                        .doesNotContain("{", "}", "/")
                        .doesNotMatch(".*[0-9a-f]{8}-[0-9a-f-]{27}.*"));
        assertThat(Set.copyOf(AuditEventCatalog.eventTypes()))
                .containsExactlyInAnyOrderElementsOf(AuditEventCatalog.eventTypes());
    }
}
