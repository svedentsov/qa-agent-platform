package com.svedentsov.qa.orchestration.runtime.mode;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.stream.Collectors;

/**
 * Строит стабильный fingerprint для immutable mode spec.
 *
 * <p>Fingerprint используется в trace, diagnostics и replay, чтобы доказуемо связать
 * один ход агентской среды с конкретной версией политики. В него входят только
 * нормализованные policy-поля, поэтому одинаковые specs дают одинаковый hash.</p>
 */
@Component
public class AgentRuntimeModeFingerprintService {

    public String fingerprint(AgentRuntimeModeSpec spec) {
        if (spec == null) {
            return "mode_" + sha256("null-mode").substring(0, 12);
        }
        String payload = String.join("|",
            spec.id(),
            spec.compatibilityProfile().name(),
            spec.decisions().allowedDecisionTypes().stream()
                .map(Enum::name)
                .sorted()
                .collect(Collectors.joining(",")),
            spec.decisions().deniedDecisionTypes().stream()
                .map(Enum::name)
                .sorted()
                .collect(Collectors.joining(",")),
            spec.capabilities().allowedTypes().stream()
                .map(Enum::name)
                .sorted()
                .collect(Collectors.joining(",")),
            sorted(spec.capabilities().allowedLevels()),
            sorted(spec.capabilities().allowedCategories()),
            sorted(spec.capabilities().allowedTags()),
            sorted(spec.capabilities().deniedTags()),
            sorted(spec.capabilities().deniedNames()),
            Boolean.toString(spec.capabilities().allowCustomAgents()),
            Boolean.toString(spec.capabilities().allowPipelines()),
            Boolean.toString(spec.capabilities().allowExternalIntegrations()),
            Boolean.toString(spec.capabilities().allowWriteScopes()),
            Boolean.toString(spec.capabilities().allowAdminRisk()),
            Boolean.toString(spec.approval().requireApprovalForAnySideEffect()),
            Boolean.toString(spec.approval().requireApprovalForExternalIntegration()),
            Boolean.toString(spec.approval().requireApprovalForWriteScope()),
            Boolean.toString(spec.approval().requireApprovalForHighRisk()),
            Boolean.toString(spec.delegation().enabled()),
            Integer.toString(spec.delegation().maxParallelDelegations()),
            Boolean.toString(spec.delegation().allowBackgroundTasks()),
            Boolean.toString(spec.delegation().allowCustomAgentDelegation()),
            Boolean.toString(spec.mutations().allowMemoryProposals()),
            Boolean.toString(spec.mutations().allowSkillUpdateProposals()),
            Boolean.toString(spec.taskBoard().allowHeartbeat()),
            Boolean.toString(spec.taskBoard().allowComplete()),
            Boolean.toString(spec.taskBoard().allowFail()),
            Boolean.toString(spec.taskBoard().allowLinkResult())
        );
        return "mode_" + sha256(payload).substring(0, 12);
    }

    private static String sorted(java.util.Set<String> values) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        return values.stream()
            .sorted(Comparator.naturalOrder())
            .collect(Collectors.joining(","));
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte item : digest) {
                result.append(String.format("%02x", item));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }
}
