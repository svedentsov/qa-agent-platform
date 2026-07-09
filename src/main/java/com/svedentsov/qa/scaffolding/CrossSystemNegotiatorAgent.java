package com.svedentsov.qa.scaffolding;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.agent.integrations.domain.SlackNotifierAgent;
import com.svedentsov.qa.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.jgit.revwalk.RevCommit;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L4, category = AgentCategory.INCIDENT_RESPONSE, tags = {"cross-system", "negotiation", "notification", "git-blame"})
@RequiredArgsConstructor
public class CrossSystemNegotiatorAgent implements ToolAgent {

    private static final String DEFAULT_BLAME_REF = "HEAD";
    private static final String DEFAULT_NOTIFICATION_CHANNEL = "#codex-regressions";

    private final GitApiClient gitApiClient;
    private final ObjectProvider<SlackNotifierAgent> slackNotifierProvider;

    @Override
    public String getName() {
        return "cross-system-negotiator";
    }

    @Override
    public String getDescription() {
        return "Orchestrates cross-system interactions, such as notifying a commit author about a regression.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("culprit_file")
                && context.payload().containsKey("culprit_line")
                && context.payload().containsKey("regression_summary");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String culpritFile = (String) context.payload().get("culprit_file");
        int culpritLine = intValue(context.payload().get("culprit_line"));
        String regressionSummary = (String) context.payload().get("regression_summary");
        String blameRef = textValue(
                context.payload().getOrDefault("blameRef", context.payload().getOrDefault("blame_ref", DEFAULT_BLAME_REF)),
                DEFAULT_BLAME_REF
        );
        String notificationChannel = textValue(context.payload().get("notificationChannel"), DEFAULT_NOTIFICATION_CHANNEL);

        if (Boolean.TRUE.equals(context.payload().get("dryRun"))) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run completed. Git blame and Slack notification were not executed.",
                    Map.of(
                            "dryRun", true,
                            "culpritFile", culpritFile,
                            "culpritLine", culpritLine,
                            "blameRef", blameRef,
                            "regressionSummary", regressionSummary,
                            "wouldRunGitBlame", true,
                            "wouldNotifySlack", true
                    )
            ));
        }

        return gitApiClient.blameFile(culpritFile, blameRef)
                .flatMap(blameResult -> {
                    if (blameResult == null) {
                        return Mono.error(new ProcessingException("Unable to run git blame for file " + culpritFile));
                    }
                    RevCommit commit = blameResult.getSourceCommit(culpritLine - 1);
                    if (commit == null) {
                        return Mono.error(new ProcessingException("Unable to identify commit for " + culpritFile + ":" + culpritLine));
                    }

                    String authorEmail = commit.getAuthorIdent().getEmailAddress();
                    String commitHash = commit.getId().getName().substring(0, 7);
                    log.info("Regression culprit commit resolved: {}, author: {}", commitHash, authorEmail);

                    AgentContext slackContext = new AgentContext(Map.of(
                            SlackNotifierAgent.USER_ID_KEY, authorEmail,
                            SlackNotifierAgent.CHANNEL_KEY, notificationChannel,
                            SlackNotifierAgent.MESSAGE_KEY, notificationMessage(commitHash, culpritFile, regressionSummary)
                    ));

                    return slackNotifierProvider.getObject().execute(slackContext)
                            .map(slackResult -> Map.entry(slackResult, Map.of(
                                    "authorEmail", authorEmail,
                                    "commitHash", commitHash
                            )));
                })
                .map(slackEntry -> toAgentResult(
                        slackEntry.getKey(),
                        slackEntry.getValue(),
                        culpritFile,
                        culpritLine,
                        blameRef
                ));
    }

    private AgentResult toAgentResult(
            AgentResult slackResult,
            Map<String, String> blameDetails,
            String culpritFile,
            int culpritLine,
            String blameRef
    ) {
        if (slackResult.status() == AgentResult.Status.FAILURE) {
            return new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Regression owner notification failed: " + slackResult.summary(),
                    slackResult.details()
            );
        }

        Map<String, Object> details = new LinkedHashMap<>(slackResult.details());
        details.put("blameRef", blameRef);
        details.put("culpritFile", culpritFile);
        details.put("culpritLine", culpritLine);
        details.put("authorEmail", blameDetails.get("authorEmail"));
        details.put("commitHash", blameDetails.get("commitHash"));

        String summary = String.format(
                "Regression owner notification delivered: blameRef=%s, culpritFile=%s, culpritLine=%d, authorEmail=%s, commitHash=%s, source=%s, messageId=%s",
                blameRef,
                culpritFile,
                culpritLine,
                blameDetails.get("authorEmail"),
                blameDetails.get("commitHash"),
                details.getOrDefault("source", ""),
                details.getOrDefault("messageId", "")
        );
        return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, details);
    }

    private String notificationMessage(String commitHash, String culpritFile, String regressionSummary) {
        return String.format(
                "Regression analysis detected a possible regression tied to commit `%s` in `%s`.%n%nProblem: %s%n%nPlease review this change.",
                commitHash,
                culpritFile,
                regressionSummary
        );
    }

    private int intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            throw new ProcessingException("culprit_line must be a number.", e);
        }
    }

    private String textValue(Object value, String fallback) {
        if (value instanceof String text && !text.isBlank()) {
            return text;
        }
        return fallback;
    }
}
