package com.svedentsov.qa.pushquality.dataset.api;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PushDatasetCapabilitiesServiceTest {

    @Test
    void derivesAdvisoryCapabilitiesOnlyAfterProjectScopeCheck() {
        UUID projectId = UUID.randomUUID();
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("test", Optional.of("test"), PushActor.TrustLevel.SERVER_INTERNAL)
        ));
        when(permissions.can(anyString())).thenReturn(Mono.just(false));
        when(permissions.can(PUSH_QUALITY_DATASET_READ)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_DATASET_CREATE)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_DATASET_EDIT)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_ORACLE_READ)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_ANNOTATE)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_EVALUATOR_APPROVE)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_ADJUDICATE)).thenReturn(Mono.just(false));
        when(permissions.can(PUSH_QUALITY_GOLDEN_CURATE)).thenReturn(Mono.just(false));

        PushDatasetApiDtos.Capabilities result = new PushDatasetCapabilitiesService(
            projects,
            permissions
        ).capabilities(projectId).block();

        assertThat(result).isNotNull();
        assertThat(result.contractVersion()).isEqualTo(
            PushDatasetApiDtos.CONTRACT_VERSION
        );
        assertThat(result.readOnly()).isFalse();
        Map<String, Boolean> allowed = result.operations().stream()
            .collect(java.util.stream.Collectors.toMap(
                PushDatasetApiDtos.Capability::code,
                PushDatasetApiDtos.Capability::allowed
            ));
        assertThat(allowed).containsEntry("REVIEW_ITEM", true)
            .containsEntry("ADJUDICATE_ITEM", false)
            .containsEntry("PUBLISH_READY", true)
            .containsEntry("PUBLISH_HELD_OUT_READY", false)
            .containsEntry("STAGE_CSV_IMPORT", true)
            .containsEntry("READ_IMPORT_REPORT", true);
        verify(projects).requireProjectAccess(projectId);
    }
}
