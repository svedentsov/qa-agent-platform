package com.svedentsov.qa.pushquality.integration.platform.identity;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PlatformPushPermissionAdapterTest {

    @Test
    void keepsNegativeAndDeniedDecisionsFailClosed() {
        PermissionDecisionService decisions = mock(PermissionDecisionService.class);
        var adapter = new PlatformPushPermissionAdapter(decisions);
        var denied = new AccessDeniedException("denied");

        when(decisions.can(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.just(false));
        when(decisions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.error(denied));
        when(decisions.requireAdminControlPlane(PUSH_QUALITY_PROFILE_READ))
            .thenReturn(Mono.error(denied));

        assertThat(adapter.can(PUSH_QUALITY_PROFILE_READ).block()).isFalse();
        assertThatThrownBy(() -> adapter.require(PUSH_QUALITY_PROFILE_READ).block())
            .isSameAs(denied);
        assertThatThrownBy(() -> adapter.requireAdminControlPlane(PUSH_QUALITY_PROFILE_READ).block())
            .isSameAs(denied);

        verify(decisions).can(PUSH_QUALITY_PROFILE_READ);
        verify(decisions).require(PUSH_QUALITY_PROFILE_READ);
        verify(decisions).requireAdminControlPlane(PUSH_QUALITY_PROFILE_READ);
    }
}
