package com.svedentsov.qa.orchestration.compatibility;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Serialization details stay in the application adapter, not in the neutral contract. */
@Configuration(proxyBeanMethods = false)
class AssistantStreamEventJacksonConfiguration {

    @Bean
    Jackson2ObjectMapperBuilderCustomizer assistantStreamEventJacksonCustomizer() {
        return builder -> builder.mixIn(AssistantStreamEvent.class, AssistantStreamEventMixin.class);
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes({
            @JsonSubTypes.Type(value = AssistantStreamEvent.TaskStarted.class, name = "task_started"),
            @JsonSubTypes.Type(value = AssistantStreamEvent.StatusUpdate.class, name = "status_update"),
            @JsonSubTypes.Type(value = AssistantStreamEvent.ThinkingThought.class, name = "thinking_thought"),
            @JsonSubTypes.Type(value = AssistantStreamEvent.Content.class, name = "content"),
            @JsonSubTypes.Type(value = AssistantStreamEvent.Sources.class, name = "sources"),
            @JsonSubTypes.Type(value = AssistantStreamEvent.WorkflowTrace.class, name = "workflow_trace"),
            @JsonSubTypes.Type(value = AssistantStreamEvent.Code.class, name = "code"),
            @JsonSubTypes.Type(value = AssistantStreamEvent.Done.class, name = "done"),
            @JsonSubTypes.Type(value = AssistantStreamEvent.Error.class, name = "error"),
            @JsonSubTypes.Type(value = AssistantStreamEvent.BugAnalysis.class, name = "bugAnalysis"),
            @JsonSubTypes.Type(value = AssistantStreamEvent.Statistics.class, name = "stats")
    })
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private abstract static class AssistantStreamEventMixin {
    }
}
