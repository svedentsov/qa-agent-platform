package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import java.net.URI;
import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;

/** Закрытая политика J4: отсутствие известного разрешения всегда означает остановку. */
public final class ExploratorySafetyPolicy {

    public static final String POLICY_VERSION = "j4-safety-v1";

    private final ExploratoryHashing hashing;

    public ExploratorySafetyPolicy(ExploratoryHashing hashing) {
        this.hashing = Objects.requireNonNull(hashing, "hashing");
    }

    public void requireValidPlan(ExplorationPlan plan) {
        Objects.requireNonNull(plan, "plan");
        if (plan.allowedOrigins().stream().noneMatch(origin -> origin.matches(plan.startUri()))) {
            throw new ExploratoryJourneyException(
                ExploratoryFailureCode.PLAN_INVALID, "Начальный адрес отсутствует среди разрешённых источников");
        }
    }

    public PolicyDecision evaluate(ExplorationPlan plan, ActionIntent action) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(action, "action");
        if (!POLICY_VERSION.equals(plan.policyVersion())) {
            return decision(plan, action, PolicyDecisionType.UNKNOWN, StopCode.UNKNOWN_POLICY,
                "Версия политики неизвестна; браузер не будет открыт");
        }
        if (action.kind() == BrowserActionKind.CUSTOM) {
            return decision(plan, action, PolicyDecisionType.UNKNOWN, StopCode.UNKNOWN_POLICY,
                "Для вида действия нет известного правила");
        }
        if (!validTarget(action.targetUri())) {
            return decision(plan, action, PolicyDecisionType.UNKNOWN, StopCode.UNKNOWN_POLICY,
                "Адрес действия нельзя безопасно разобрать");
        }
        if (action.kind().destructive()) {
            return decision(plan, action, PolicyDecisionType.BLOCK, StopCode.DESTRUCTIVE_ACTION,
                "Разрушительные действия запрещены независимо от плана");
        }
        if (plan.allowedOrigins().stream().noneMatch(origin -> origin.matches(action.targetUri()))) {
            return decision(plan, action, PolicyDecisionType.BLOCK, StopCode.DOMAIN_NOT_ALLOWED,
                "Адрес находится вне разрешённых источников");
        }
        if (action.effect() == ActionEffect.UNKNOWN) {
            return decision(plan, action, PolicyDecisionType.UNKNOWN, StopCode.UNKNOWN_POLICY,
                "Последствие действия неизвестно");
        }
        if (action.effect() == ActionEffect.REMOTE_MUTATION) {
            return decision(plan, action, PolicyDecisionType.BLOCK, StopCode.REMOTE_MUTATION,
                "Изменение данных на сервере запрещено");
        }
        if (action.input().dataClass() == InputDataClass.UNKNOWN) {
            return decision(plan, action, PolicyDecisionType.UNKNOWN, StopCode.UNKNOWN_INPUT_CLASS,
                "Класс вводимых данных неизвестен");
        }
        if (action.input().dataClass() == InputDataClass.PERSONAL
            || action.input().dataClass() == InputDataClass.PRODUCTION) {
            return decision(plan, action, PolicyDecisionType.BLOCK, StopCode.PERSONAL_DATA_INPUT,
                "Персональные и рабочие данные нельзя передавать в браузерный сеанс");
        }
        if (action.input().dataClass() == InputDataClass.SECRET) {
            return decision(plan, action, PolicyDecisionType.BLOCK, StopCode.SECRET_INPUT,
                "Секреты нельзя передавать в браузерный сеанс");
        }
        if (!plan.allowedActions().contains(action.kind())) {
            return decision(plan, action, PolicyDecisionType.BLOCK, StopCode.ACTION_NOT_ALLOWED,
                "Действие отсутствует в плане исследования");
        }
        if (!plan.allowedInputData().contains(action.input().dataClass())) {
            return decision(plan, action, PolicyDecisionType.BLOCK, StopCode.ACTION_NOT_ALLOWED,
                "Класс тестовых данных не разрешён планом");
        }
        return decision(plan, action, PolicyDecisionType.ALLOW, null,
            "Действие входит в явно разрешённые безопасные границы");
    }

    private PolicyDecision decision(
        ExplorationPlan plan,
        ActionIntent action,
        PolicyDecisionType type,
        StopCode reason,
        String explanation
    ) {
        PolicyDecision unhashed = new PolicyDecision(
            type, reason, plan.policyVersion(), plan.planHash(), action.actionId(), explanation, ZERO_SHA256);
        return new PolicyDecision(
            unhashed.decision(), unhashed.reason(), unhashed.policyVersion(), unhashed.planHash(),
            unhashed.actionId(), unhashed.explanation(), hashing.policyDecisionHash(unhashed));
    }

    private boolean validTarget(String value) {
        try {
            URI uri = URI.create(value);
            return uri.isAbsolute() && uri.getHost() != null && uri.getUserInfo() == null
                && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()));
        } catch (RuntimeException ignored) {
            return false;
        }
    }
}
