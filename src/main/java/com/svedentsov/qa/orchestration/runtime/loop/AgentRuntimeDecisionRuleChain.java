package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.command.MultilingualDeterministicCommandParser;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

final class AgentRuntimeDecisionRuleChain {

    static final String PLANNER_FALLBACK = "planner-fallback";

    private final AgentRuntimeDecisionRule explicitAgentRule;
    private final List<AgentRuntimeDecisionRule> firstTurnRules;

    AgentRuntimeDecisionRuleChain(MultilingualDeterministicCommandParser commandParser) {
        MultilingualDeterministicCommandParser parser = Objects.requireNonNull(commandParser, "commandParser");
        this.explicitAgentRule = new ExplicitAgentDecisionRule();
        this.firstTurnRules = List.of(
                new UnsupportedKnowledgeMutationDecisionRule(parser),
                new BoundaryRequirementHistoryDecisionRule(),
                new SafetyClarificationDecisionRule(),
                new ShortTmsIdDecisionRule(),
                new AmbiguousTmsDecisionRule(parser),
                new ChecklistDecisionRule(),
                new DeterministicCommandDecisionRule(parser),
                new ExactTmsTestCaseEvidenceDecisionRule(),
                new ExplicitSkillViewDecisionRule(),
                new ConversationHistoryDecisionRule(),
                new BasicReadOnlyAnswerDecisionRule(),
                new SourceTrustBoundaryDecisionRule(),
                new KnowledgeTitleLookupClarificationDecisionRule(),
                new TmsTitleEvidenceDecisionRule(),
                new ExplicitSourceEvidenceDecisionRule()
        );
    }

    Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        if (!hasUsableRequest(state)) {
            return Optional.empty();
        }
        Optional<AgentRuntimeDecision> explicit = explicitAgentRule.evaluate(state);
        if (explicit.isPresent()) {
            return explicit;
        }
        if (!isUnobservedFirstTurn(state)) {
            return Optional.empty();
        }
        for (AgentRuntimeDecisionRule rule : firstTurnRules) {
            Optional<AgentRuntimeDecision> decision = rule.evaluate(state);
            if (decision.isPresent()) {
                return decision;
            }
        }
        return Optional.empty();
    }

    List<String> orderedRuleIds() {
        return java.util.stream.Stream.concat(
                        java.util.stream.Stream.of(explicitAgentRule.id()),
                        firstTurnRules.stream().map(AgentRuntimeDecisionRule::id)
                )
                .collect(java.util.stream.Collectors.toUnmodifiableList());
    }

    String fallbackId() {
        return PLANNER_FALLBACK;
    }

    private static boolean hasUsableRequest(AgentRuntimeState state) {
        return state != null
                && state.request() != null
                && state.request().query() != null
                && !state.request().query().isBlank();
    }

    private static boolean isUnobservedFirstTurn(AgentRuntimeState state) {
        return state.iteration() == 0
                && (state.observations() == null || state.observations().isEmpty());
    }

}
