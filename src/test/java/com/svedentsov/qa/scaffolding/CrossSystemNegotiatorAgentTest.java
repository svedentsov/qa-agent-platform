package com.svedentsov.qa.scaffolding;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.agent.integrations.domain.SlackNotifierAgent;
import org.eclipse.jgit.blame.BlameResult;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Mono;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CrossSystemNegotiatorAgentTest {

    private final GitApiClient gitApiClient = mock(GitApiClient.class);
    private final SlackNotifierAgent slackNotifierAgent = mock(SlackNotifierAgent.class);
    private final ObjectProvider<SlackNotifierAgent> slackNotifierProvider = mock();
    private final CrossSystemNegotiatorAgent agent = new CrossSystemNegotiatorAgent(gitApiClient, slackNotifierProvider);

    @Test
    void shouldRunGitBlameAgainstHeadAndDeliverSlackNotification() {
        BlameResult blameResult = mock(BlameResult.class);
        RevCommit commit = commit("0123456789abcdef0123456789abcdef01234567", "qa@example.com");
        when(gitApiClient.blameFile("src/main/java/Example.java", "HEAD")).thenReturn(Mono.just(blameResult));
        when(blameResult.getSourceCommit(6)).thenReturn(commit);
        when(slackNotifierProvider.getObject()).thenReturn(slackNotifierAgent);
        when(slackNotifierAgent.execute(any())).thenAnswer(invocation -> {
            AgentContext slackContext = invocation.getArgument(0);
            assertThat(slackContext.payload())
                    .containsEntry(SlackNotifierAgent.USER_ID_KEY, "qa@example.com")
                    .containsEntry(SlackNotifierAgent.CHANNEL_KEY, "#codex-regressions");
            assertThat(String.valueOf(slackContext.payload().get(SlackNotifierAgent.MESSAGE_KEY)))
                    .contains("0123456")
                    .contains("src/main/java/Example.java")
                    .contains("payment regression");
            return Mono.just(new AgentResult(
                    "slack-notifier",
                    AgentResult.Status.SUCCESS,
                    "Slack notification delivered: source=local-outbox, messageId=local-slack-test",
                    Map.of("source", "local-outbox", "messageId", "local-slack-test")
            ));
        });

        AgentResult result = agent.execute(new AgentContext(Map.of(
                "culprit_file", "src/main/java/Example.java",
                "culprit_line", 7,
                "regression_summary", "payment regression"
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary()).contains("Regression owner notification delivered")
                .contains("blameRef=HEAD")
                .contains("source=local-outbox")
                .contains("messageId=local-slack-test");
        assertThat(result.details())
                .containsEntry("authorEmail", "qa@example.com")
                .containsEntry("commitHash", "0123456")
                .containsEntry("blameRef", "HEAD");
        verify(gitApiClient).blameFile(eq("src/main/java/Example.java"), eq("HEAD"));
    }

    private RevCommit commit(String objectId, String authorEmail) {
        RevCommit commit = mock(RevCommit.class);
        when(commit.getId()).thenReturn(ObjectId.fromString(objectId));
        when(commit.getAuthorIdent()).thenReturn(new PersonIdent("QA User", authorEmail));
        return commit;
    }
}
