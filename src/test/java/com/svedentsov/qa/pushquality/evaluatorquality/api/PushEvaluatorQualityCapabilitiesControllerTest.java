package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ADJUDICATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ANNOTATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_POLICY_MANAGE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATOR_APPROVE_OVERRIDE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ORACLE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorQualityCapabilitiesControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );

    @Test
    void exposesServerFlagsAndIndividualPermissionsWithoutRoleInference() {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(projects.requireProjectAccess(PROJECT_ID))
            .thenReturn(Mono.just(mock(RequestIdentity.class)));
        when(permissions.can(PUSH_QUALITY_EVALUATION_READ)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_ORACLE_READ)).thenReturn(Mono.just(false));
        when(permissions.can(PUSH_QUALITY_ANNOTATE)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_ADJUDICATE)).thenReturn(Mono.just(false));
        when(permissions.can(PUSH_QUALITY_EVALUATOR_APPROVE)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_EVALUATOR_APPROVE_OVERRIDE)).thenReturn(Mono.just(false));
        when(permissions.can(PUSH_QUALITY_EVALUATION_POLICY_MANAGE)).thenReturn(Mono.just(false));
        when(permissions.can(PUSH_QUALITY_GOLDEN_CURATE)).thenReturn(Mono.just(true));

        var controller = new PushEvaluatorQualityCapabilitiesController(
            new PushEvaluatorQualityCapabilitiesService(
                projects,
                permissions,
                new PushEvaluatorQualityFeatureProperties(
                    true, true, true, true, true
                )
            )
        );

        var result = controller.capabilities(PROJECT_ID).block();

        assertThat(result).isNotNull();
        assertThat(result.earlyUiEnabled()).isTrue();
        assertThat(result.fixtureModeAllowed()).isTrue();
        assertThat(result.readModelEnabled()).isTrue();
        assertThat(result.commandsEnabled()).isTrue();
        assertThat(result.canonicalRoutesEnabled()).isTrue();
        assertThat(result.canViewOracleRows()).isFalse();
        assertThat(result.canCreateComparison()).isTrue();
        assertThat(result.canDecide()).isTrue();
        assertThat(result.canOverride()).isFalse();
        assertThat(result.canPinBaseline()).isFalse();
        assertThat(result.canAnnotate()).isTrue();
        assertThat(result.canAdjudicate()).isFalse();
        assertThat(result.canCurateGolden()).isTrue();
        assertThat(result.reasonCodes()).isEmpty();
        verify(projects).requireProjectAccess(PROJECT_ID);
    }

    @Test
    void reportsStableReasonCodesWhenRuntimeFeaturesAreDisabled() {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(projects.requireProjectAccess(PROJECT_ID))
            .thenReturn(Mono.just(mock(RequestIdentity.class)));
        when(permissions.can(PUSH_QUALITY_EVALUATION_READ)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_ORACLE_READ)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_ANNOTATE)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_ADJUDICATE)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_EVALUATOR_APPROVE)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_EVALUATOR_APPROVE_OVERRIDE)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_EVALUATION_POLICY_MANAGE)).thenReturn(Mono.just(true));
        when(permissions.can(PUSH_QUALITY_GOLDEN_CURATE)).thenReturn(Mono.just(true));

        var service = new PushEvaluatorQualityCapabilitiesService(
                projects,
                permissions,
                new PushEvaluatorQualityFeatureProperties(
                    false, false, false, false, false
                )
            );
        var controller = new PushEvaluatorQualityCapabilitiesController(service);

        var result = controller.capabilities(PROJECT_ID).block();

        assertThat(result).isNotNull();
        assertThat(result.earlyUiEnabled()).isFalse();
        assertThat(result.fixtureModeAllowed()).isFalse();
        assertThat(result.readModelEnabled()).isFalse();
        assertThat(result.commandsEnabled()).isFalse();
        assertThat(result.canonicalRoutesEnabled()).isFalse();
        assertThat(result.reasonCodes()).containsExactly(
            "EARLY_UI_FEATURE_DISABLED",
            "SERVER_FIXTURES_DISABLED",
            "READ_MODEL_FEATURE_DISABLED",
            "COMMANDS_FEATURE_DISABLED",
            "CANONICAL_ROUTES_FEATURE_DISABLED"
        );
        assertThatThrownBy(() -> service.requireCommandsEnabled(PROJECT_ID).block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("EVALUATOR_QUALITY_COMMANDS_DISABLED");
    }
}
