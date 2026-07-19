package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeExplicitDelegationArguments;

import java.util.*;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.loop.AgentCapabilityTargetResolver.*;
import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;
import static com.svedentsov.qa.orchestration.runtime.loop.DirectAgentArgumentBinder.*;

/** Direct agent invocation syntax and target discovery. */
final class DirectAgentInvocationResolver {

    private static final Pattern EXPLICIT_DELEGATION_COMMAND = Pattern.compile(
        "(?iu)^\\s*(?:please\\s+)?(?:use|run|execute|invoke|start|выполни|используй|запусти)\\s+"
            + "(?:the\\s+)?(?:delegate_task|delegate\\s+task)\\b"
    );

    static Optional<AgentRuntimeDecision> explicitDelegation(AgentRuntimeState state, String query) {
        if (!hasText(query) || !EXPLICIT_DELEGATION_COMMAND.matcher(query).find()) {
            return Optional.empty();
        }
        Optional<String> target = mentionedAgentCapability(state, query);
        if (target.isEmpty()) {
            return Optional.empty();
        }
        String subtask = explicitDelegationSubtask(query, target.get());
        Map<String, Object> arguments = new LinkedHashMap<>(
            new AgentRuntimeExplicitDelegationArguments(
                subtask,
                null,
                null,
                null,
                false,
                false,
                List.of()
            ).toMap()
        );
        arguments.putAll(directAgentArguments(subtask, query));
        arguments.put("query", subtask);
        arguments.put("subtask", subtask);
        arguments.put("task", subtask);
        arguments.put("readOnly", true);
        arguments.put("requestedAgent", target.get());
        arguments.put("terminalAnswer", true);
        arguments.put("terminalAnswerReason", "EXPLICIT_DELEGATION_SUCCESS");
        arguments.put("terminalFailureReason", "EXPLICIT_DELEGATION_FAILURE");
        arguments.put("policyOverride", "EXPLICIT_DELEGATION_BEFORE_MODEL_PLANNING");
        return Optional.of(AgentRuntimeDecision.delegateTask(
            target.get(),
            arguments,
            "An explicit read-only DELEGATE_TASK command should run before model planning."
        ));
    }

    static Optional<AgentRuntimeDecision> explicitAgentCall(AgentRuntimeState state, String query) {
        DirectAgentCommand command = parseDirectAgentCommand(state, query);
        if (command == null) {
            return Optional.empty();
        }
        Optional<String> target = resolveAgentCapability(state, command.target());
        if (target.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> arguments = directAgentArguments(command.remainder(), query);
        arguments.put("explicitAgentCall", true);
        arguments.put("terminalAnswer", true);
        arguments.put("terminalAnswerReason", "EXPLICIT_AGENT_CALL_SUCCESS");
        arguments.put("terminalFailureReason", "EXPLICIT_AGENT_CALL_FAILURE");
        arguments.put("policyOverride", "EXPLICIT_AGENT_CALL_BEFORE_MODEL_PLANNING");
        arguments.putIfAbsent("query", hasText(command.remainder()) ? command.remainder() : query);
        arguments.putIfAbsent("task", hasText(command.remainder()) ? command.remainder() : query);
        arguments.putIfAbsent("requestedAgent", target.get());
        return Optional.of(AgentRuntimeDecision.callAgent(
            target.get(),
            arguments,
            "Explicit slash-selected agent should run before model planning."
        ));
    }

    static String explicitDelegationSubtask(String query, String target) {
        if (!hasText(query)) {
            return "Выполни делегированную QA-подзадачу.";
        }
        String quotedTarget = Pattern.quote(target == null ? "" : target.trim());
        String commandPrefix = "(?iu)^\\s*(?:please\\s+)?"
            + "(?:use|run|execute|invoke|start|выполни|используй|запусти)\\s+"
            + "(?:the\\s+)?(?:delegate_task|delegate\\s+task)\\b\\s*"
            + "(?:(?:with\\s+)?(?:target|agent|цель|агент)\\s*[:=]?\\s*"
            + "[\"'`]?" + quotedTarget + "[\"'`]?)?\\s*"
            + "(?:to|for|для)?\\s*[:;,.-]?\\s*";
        String subtask = query.replaceFirst(commandPrefix, "").trim();
        return hasText(subtask) ? subtask : "Выполни делегированную QA-подзадачу.";
    }

    static DirectAgentCommand parseDirectAgentCommand(AgentRuntimeState state, String query) {
        if (query == null) {
            return null;
        }
        String trimmed = query.trim();
        if (trimmed.startsWith("/") && trimmed.length() > 1) {
            return parseSlashAgentCommand(trimmed);
        }
        return parseNaturalAgentCommand(state, trimmed);
    }

    static DirectAgentCommand parseSlashAgentCommand(String trimmed) {
        String commandText = trimmed.substring(1).trim();
        if (commandText.isBlank()) {
            return null;
        }
        int separator = firstWhitespace(commandText);
        String target = separator < 0 ? commandText : commandText.substring(0, separator);
        String remainder = separator < 0 ? "" : commandText.substring(separator).trim();
        if (!hasText(target)) {
            return null;
        }
        return new DirectAgentCommand(target, remainder);
    }

    static DirectAgentCommand parseNaturalAgentCommand(AgentRuntimeState state, String query) {
        if (!looksLikeNaturalAgentInvocation(query)) {
            return null;
        }
        Optional<String> target = mentionedAgentCapability(state, query);
        if (target.isEmpty()) {
            return null;
        }
        return new DirectAgentCommand(target.get(), query);
    }

    static boolean looksLikeNaturalAgentInvocation(String query) {
        if (!hasText(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return containsAny(normalized,
            "call agent",
            "invoke agent",
            "run agent",
            "execute agent",
            "use agent",
            "using agent",
            "via agent",
            "through agent",
            "with agent",
            "вызови агента",
            "вызвать агента",
            "запусти агента",
            "запустить агента",
            "проведи агента",
            "провести агента",
            "проведи тестирование агента",
            "провести тестирование агента",
            "тестирование агента",
            "выполни агента",
            "выполнить агента",
            "используй агента",
            "используй вызов целевого агента",
            "использовать агента",
            "через агента",
            "с агентом",
            "с помощью агента",
            "при помощи агента"
        );
    }

    static Optional<String> mentionedAgentCapability(AgentRuntimeState state, String query) {
        if (state == null || state.catalog() == null || !hasText(query)) {
            return Optional.empty();
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return state.catalog().allCapabilities().stream()
            .filter(AgentCapabilityTargetResolver::isAgentCapability)
            .map(AgentCapability::name)
            .filter(DecisionRuleText::hasText)
            .filter(name -> normalized.contains(name.toLowerCase(Locale.ROOT)))
            .sorted(Comparator.comparingInt(String::length).reversed())
            .findFirst();
    }

    static Optional<String> mentionedSkillCapability(AgentRuntimeState state, String query) {
        if (state == null || state.catalog() == null || !hasText(query)) {
            return Optional.empty();
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return state.catalog().allCapabilities().stream()
            .filter(AgentCapabilityTargetResolver::isExecutableSkillCapability)
            .filter(capability -> skillCapabilityMatches(capability, normalized)
                || normalized.contains(capability.name().toLowerCase(Locale.ROOT)))
            .map(AgentCapability::name)
            .sorted(Comparator.comparingInt(String::length).reversed())
            .findFirst();
    }

    static int firstWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i)) || Character.isSpaceChar(value.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    private record DirectAgentCommand(String target, String remainder) {
    }
}
