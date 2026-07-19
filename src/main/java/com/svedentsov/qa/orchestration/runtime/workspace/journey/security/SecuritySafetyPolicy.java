package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/** Не допускает расширение области или опасный запуск вне подтверждённой песочницы. */
@Component
public final class SecuritySafetyPolicy {

    public void requireEnvironment(
        DataScope scope,
        SecurityEnvironment environment,
        SecurityTestPlan plan,
        Instant at
    ) {
        if (!environment.scopeHash().equals(scope.scopeHash())) {
            throw new SecurityException("SECURITY_ENVIRONMENT_SCOPE_MISMATCH");
        }
        if (!SecurityJourneyHashing.environmentHash(environment).equals(environment.environmentHash())
            || environment.expiresAt().isBefore(at)) {
            throw new IllegalStateException("SECURITY_ENVIRONMENT_INVALID_OR_EXPIRED");
        }
        Set<ScenarioKind> kinds = new HashSet<>(plan.scenarios().stream()
            .map(SecurityScenario::kind).toList());
        if (!environment.allowedScenarioKinds().containsAll(kinds)) {
            throw new SecurityException("SECURITY_SCENARIO_SCOPE_EXPANSION_DENIED");
        }
        boolean dangerous = !plan.dangerousScenarioIds().isEmpty();
        if (dangerous && environment.environmentClass() != EnvironmentClass.SANDBOX) {
            throw new SecurityException("DANGEROUS_SECURITY_ACTION_REQUIRES_SANDBOX");
        }
        if (environment.environmentClass() == EnvironmentClass.PRODUCTION
            && plan.scenarios().stream().anyMatch(item -> item.risk() != ActionRisk.SAFE_READ)) {
            throw new SecurityException("PRODUCTION_SECURITY_ACTION_DENIED");
        }
    }

    public void requireApproval(SecurityJourneySnapshot snapshot, Instant at) {
        if (snapshot.plan().dangerousScenarioIds().isEmpty()) {
            return;
        }
        DangerousActionApproval approval = snapshot.approval()
            .orElseThrow(() -> new IllegalStateException("DANGEROUS_ACTION_APPROVAL_REQUIRED"));
        if (snapshot.stage() != JourneyStage.DANGEROUS_ACTIONS_APPROVED
            || approval.decision() != ApprovalDecision.APPROVED
            || !approval.scopeHash().equals(snapshot.scope().scopeHash())
            || !approval.planHash().equals(snapshot.plan().planHash())
            || !approval.environmentHash().equals(snapshot.environment().environmentHash())
            || !approval.dangerousScenarioSetHash().equals(snapshot.plan().dangerousScenarioSetHash())
            || !SecurityJourneyHashing.approvalHash(approval).equals(approval.approvalHash())
            || !approval.evidence().verified()
            || approval.evidence().kind() != EvidenceKind.APPROVAL
            || !approval.evidence().scopeHash().equals(snapshot.scope().scopeHash())
            || !approval.evidence().contentHash().equals(snapshot.plan().dangerousScenarioSetHash())
            || approval.decidedAt().isAfter(at)) {
            throw new SecurityException("DANGEROUS_ACTION_APPROVAL_INVALID");
        }
    }
}
