package com.svedentsov.qa.tms.agent.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.tms.agent.UnifiedTmsAgent;
import com.svedentsov.qa.tms.agent.skills.AgentSkill;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.skills.AgentSkillResult;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Map;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SkillExecutorTest {

    @Test
    void shouldPropagateFailedSkillResultAsFailedAgentResult() {
        AgentToolRegistry toolRegistry = new AgentToolRegistry();
        AgentSkillRegistry skillRegistry = new AgentSkillRegistry(toolRegistry)
                .register(new FailingSkill());
        SkillExecutor executor = new SkillExecutor(skillRegistry, toolRegistry);
        UnifiedTmsAgent agent = mock(UnifiedTmsAgent.class);

        when(agent.getAgentName()).thenReturn("test-agent");
        when(agent.createSkillContext(eq("failing-skill"), any(AgentContext.class), isNull(), isNull()))
                .thenReturn(new Object());

        StepVerifier.create(executor.executeSingle("failing-skill", AgentContext.builder().build(), agent))
                .expectNextMatches(result ->
                        result.status() == AgentResult.Status.FAILURE
                                && result.summary().equals("boom")
                                && result.details().containsKey("skillResult"))
                .verifyComplete();
    }

    private static class FailingSkill implements AgentSkill<Object> {
        @Override
        public String getName() {
            return "failing-skill";
        }

        @Override
        public String getDescription() {
            return "Always fails";
        }

        @Override
        public Set<String> getRequiredTools() {
            return Set.of();
        }

        @Override
        public Mono<AgentSkillResult> execute(Object context, Map<String, AgentTool<?, ?>> tools) {
            return Mono.just(AgentSkillResult.failure(getName(), "boom"));
        }
    }
}
