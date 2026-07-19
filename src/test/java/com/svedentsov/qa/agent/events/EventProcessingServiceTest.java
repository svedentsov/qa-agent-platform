package com.svedentsov.qa.agent.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.git.tool.GitHubApiClient;
import com.svedentsov.qa.agent.jira.tool.JiraApiClient;
import com.svedentsov.qa.assistant.contract.AssistantWorkflowPort;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class EventProcessingServiceTest {

    @Mock
    private GitHubApiClient gitHubApiClient;

    @Mock
    private JiraApiClient jiraApiClient;

    @Mock
    private AgentPipelineExecutionService pipelineExecutionService;

    @Mock
    private AssistantWorkflowPort workflowPort;

    @Test
    void malformedPullRequestPayloadFailsTheComposedConsumer() {
        EventProcessingService service = new EventProcessingService(
                new ObjectMapper(),
                gitHubApiClient,
                jiraApiClient,
                pipelineExecutionService,
                workflowPort
        );

        Mono<Void> processing = service.processGitHubPullRequestEvent("{");

        verifyNoInteractions(gitHubApiClient, jiraApiClient, pipelineExecutionService, workflowPort);
        StepVerifier.create(processing)
                .expectError(JsonProcessingException.class)
                .verify();
        verifyNoInteractions(gitHubApiClient, jiraApiClient, pipelineExecutionService, workflowPort);
    }
}
