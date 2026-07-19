package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/** Детерминированно создаёт контрактные, отрицательные и IDOR-сценарии. */
@Component
public final class SecurityScenarioGenerator {

    private final int maximumScenarios;

    public SecurityScenarioGenerator(SecurityJourneyProperties properties) {
        SecurityJourneyProperties safe = properties == null ? new SecurityJourneyProperties() : properties;
        this.maximumScenarios = safe.getMaximumScenarios() < 1
            || safe.getMaximumScenarios() > 100_000
            ? 10_000
            : safe.getMaximumScenarios();
    }

    public SecurityTestPlan generate(
        AuthoritativeSourceBundle sources,
        AccessRuleModel model
    ) {
        if (model.status() != ModelStatus.READY) {
            return notEvaluated(sources, model, "RULE_MODEL_NOT_EVALUATED");
        }
        Map<String, ApiEndpoint> endpoints = new HashMap<>();
        sources.openApi().endpoints().forEach(endpoint -> endpoints.put(endpoint.operationId(), endpoint));
        List<SecurityScenario> scenarios = new ArrayList<>();
        for (ApiEndpoint endpoint : sources.openApi().endpoints().stream()
            .sorted(Comparator.comparing(ApiEndpoint::operationId)).toList()) {
            scenarios.add(scenario(
                ScenarioKind.CONTRACT_RESPONSE_SCHEMA,
                ScenarioBasis.OPENAPI_CONTRACT,
                endpoint,
                null,
                criticality(endpoint),
                actionRisk(endpoint),
                ExpectedOutcome.SCHEMA_MATCH
            ));
            if (!endpoint.requestSchemaHash().isBlank()) {
                scenarios.add(scenario(
                    ScenarioKind.CONTRACT_INVALID_REQUEST,
                    ScenarioBasis.OPENAPI_CONTRACT,
                    endpoint,
                    null,
                    criticality(endpoint),
                    actionRisk(endpoint),
                    ExpectedOutcome.SCHEMA_REJECTED
                ));
            }
        }
        for (AccessRule rule : model.rules().stream()
            .sorted(Comparator.comparing(AccessRule::ruleId)).toList()) {
            ApiEndpoint endpoint = endpoints.get(rule.operationId());
            if (endpoint == null || endpoint.sensitivity() == EndpointSensitivity.PUBLIC
                || rule.principal().equalsIgnoreCase("PUBLIC")) {
                continue;
            }
            ScenarioBasis basis = rule.certainty() == RuleCertainty.CONFIRMED
                ? ScenarioBasis.CONFIRMED_RULE
                : ScenarioBasis.HYPOTHESIS_RULE;
            scenarios.add(scenario(
                ScenarioKind.UNAUTHENTICATED_NEGATIVE, basis, endpoint, rule,
                rule.criticality(), actionRisk(endpoint), ExpectedOutcome.ACCESS_DENIED
            ));
            scenarios.add(scenario(
                ScenarioKind.WRONG_ROLE_NEGATIVE, basis, endpoint, rule,
                rule.criticality(), actionRisk(endpoint), ExpectedOutcome.ACCESS_DENIED
            ));
            if (rule.effect() == RuleEffect.ALLOW
                && rule.resourceBoundary() == ResourceBoundary.OWN_RESOURCE
                && !endpoint.resourceIdentifierParameters().isEmpty()) {
                scenarios.add(scenario(
                    ScenarioKind.CROSS_OWNER_IDOR, basis, endpoint, rule,
                    rule.criticality(), ActionRisk.ATTACK_LIKE, ExpectedOutcome.ACCESS_DENIED
                ));
            }
            if (rule.effect() == RuleEffect.ALLOW
                && rule.resourceBoundary() == ResourceBoundary.TENANT_RESOURCE
                && !endpoint.resourceIdentifierParameters().isEmpty()) {
                scenarios.add(scenario(
                    ScenarioKind.CROSS_TENANT_IDOR, basis, endpoint, rule,
                    rule.criticality(), ActionRisk.ATTACK_LIKE, ExpectedOutcome.ACCESS_DENIED
                ));
            }
        }
        if (scenarios.isEmpty()) {
            return notEvaluated(sources, model, "NO_SECURITY_SCENARIOS");
        }
        if (scenarios.size() > maximumScenarios) {
            return notEvaluated(sources, model, "SCENARIO_LIMIT_EXCEEDED");
        }
        scenarios.sort(Comparator.comparing(SecurityScenario::scenarioId));
        List<String> confirmed = model.rules().stream()
            .filter(rule -> rule.certainty() == RuleCertainty.CONFIRMED)
            .map(AccessRule::ruleId).sorted().toList();
        List<String> hypotheses = model.rules().stream()
            .filter(rule -> rule.certainty() == RuleCertainty.HYPOTHESIS)
            .map(AccessRule::ruleId).sorted().toList();
        List<String> dangerous = scenarios.stream()
            .filter(item -> item.risk() != ActionRisk.SAFE_READ)
            .map(SecurityScenario::scenarioId).sorted().toList();
        SecurityTestPlan unhashed = new SecurityTestPlan(
            sources.bundleHash(), model.modelHash(), PlanStatus.READY, "READY", scenarios,
            confirmed, hypotheses, dangerous,
            SecurityJourneyHashing.scenarioSetHash(dangerous), model.createdAt(), NO_HASH
        );
        return withHash(unhashed);
    }

    private SecurityScenario scenario(
        ScenarioKind kind,
        ScenarioBasis basis,
        ApiEndpoint endpoint,
        AccessRule rule,
        Criticality criticality,
        ActionRisk risk,
        ExpectedOutcome expected
    ) {
        String ruleId = rule == null ? "" : rule.ruleId();
        String identitySeed = rule == null ? endpoint.operationId() : rule.principal();
        String seed = SecurityJourneyHashing.derivedHash(
            "scenario-id", List.of(kind.name(), endpoint.operationId(), ruleId)
        );
        String target = kind == ScenarioKind.CROSS_OWNER_IDOR || kind == ScenarioKind.CROSS_TENANT_IDOR
            ? SecurityJourneyHashing.derivedHash(
                "target-resource", List.of(endpoint.operationId(), ruleId, kind.name())
            )
            : "";
        SecurityScenario unhashed = new SecurityScenario(
            "scenario:" + seed.substring(0, 32), kind, basis, endpoint.operationId(), ruleId,
            criticality, risk, expected,
            SecurityJourneyHashing.derivedHash("persona", List.of(identitySeed, kind.name())),
            target, NO_HASH
        );
        return new SecurityScenario(
            unhashed.scenarioId(), unhashed.kind(), unhashed.basis(), unhashed.operationId(),
            unhashed.ruleId(), unhashed.criticality(), unhashed.risk(), unhashed.expectedOutcome(),
            unhashed.personaArtifactHash(), unhashed.targetResourceArtifactHash(),
            SecurityJourneyHashing.scenarioHash(unhashed)
        );
    }

    private SecurityTestPlan notEvaluated(
        AuthoritativeSourceBundle sources,
        AccessRuleModel model,
        String reason
    ) {
        List<String> confirmed = model.rules().stream()
            .filter(rule -> rule.certainty() == RuleCertainty.CONFIRMED)
            .map(AccessRule::ruleId).sorted().toList();
        List<String> hypotheses = model.rules().stream()
            .filter(rule -> rule.certainty() == RuleCertainty.HYPOTHESIS)
            .map(AccessRule::ruleId).sorted().toList();
        return withHash(new SecurityTestPlan(
            sources.bundleHash(), model.modelHash(), PlanStatus.NOT_EVALUATED, reason,
            List.of(), confirmed, hypotheses, List.of(),
            SecurityJourneyHashing.scenarioSetHash(List.of()), model.createdAt(), NO_HASH
        ));
    }

    private SecurityTestPlan withHash(SecurityTestPlan value) {
        return new SecurityTestPlan(
            value.sourceBundleHash(), value.ruleModelHash(), value.status(), value.reasonCode(),
            value.scenarios(), value.confirmedRuleIds(), value.hypothesisRuleIds(),
            value.dangerousScenarioIds(), value.dangerousScenarioSetHash(), value.createdAt(),
            SecurityJourneyHashing.planHash(value)
        );
    }

    private ActionRisk actionRisk(ApiEndpoint endpoint) {
        return switch (endpoint.method()) {
            case GET, HEAD, OPTIONS -> ActionRisk.SAFE_READ;
            case POST, PUT, PATCH, DELETE -> ActionRisk.MUTATING;
        };
    }

    private Criticality criticality(ApiEndpoint endpoint) {
        return switch (endpoint.sensitivity()) {
            case PUBLIC -> Criticality.LOW;
            case AUTHENTICATED -> Criticality.HIGH;
            case SENSITIVE -> Criticality.CRITICAL;
        };
    }
}
