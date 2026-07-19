package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Ограничения локальных SCM-процессов рабочего окружения.
 */
@Component
@ConfigurationProperties(prefix = "app.agent-workflow.workspace-scm")
public class AgentTaskWorkspaceScmProperties {

    private String gitExecutable = "git";
    private Duration commandTimeout = Duration.ofSeconds(20);
    private Duration terminationGrace = Duration.ofSeconds(2);
    private Duration outputDrainTimeout = Duration.ofSeconds(2);
    private int maxStdoutBytes = 4 * 1024 * 1024;
    private int maxStderrBytes = 1024 * 1024;
    private int schedulerThreads = 4;
    private int schedulerQueueCapacity = 256;
    private List<String> inheritedEnvironmentAllowList = new ArrayList<>(List.of(
        "PATH", "Path", "PATHEXT", "SystemRoot", "WINDIR", "ComSpec",
        "TEMP", "TMP", "TMPDIR", "LANG", "LC_ALL"
    ));

    public String getGitExecutable() {
        return gitExecutable;
    }

    public void setGitExecutable(String gitExecutable) {
        this.gitExecutable = gitExecutable;
    }

    public Duration getCommandTimeout() {
        return commandTimeout;
    }

    public void setCommandTimeout(Duration commandTimeout) {
        this.commandTimeout = commandTimeout;
    }

    public Duration getTerminationGrace() {
        return terminationGrace;
    }

    public void setTerminationGrace(Duration terminationGrace) {
        this.terminationGrace = terminationGrace;
    }

    public Duration getOutputDrainTimeout() {
        return outputDrainTimeout;
    }

    public void setOutputDrainTimeout(Duration outputDrainTimeout) {
        this.outputDrainTimeout = outputDrainTimeout;
    }

    public int getMaxStdoutBytes() {
        return maxStdoutBytes;
    }

    public void setMaxStdoutBytes(int maxStdoutBytes) {
        this.maxStdoutBytes = maxStdoutBytes;
    }

    public int getMaxStderrBytes() {
        return maxStderrBytes;
    }

    public void setMaxStderrBytes(int maxStderrBytes) {
        this.maxStderrBytes = maxStderrBytes;
    }

    public int getSchedulerThreads() {
        return schedulerThreads;
    }

    public void setSchedulerThreads(int schedulerThreads) {
        this.schedulerThreads = schedulerThreads;
    }

    public int getSchedulerQueueCapacity() {
        return schedulerQueueCapacity;
    }

    public void setSchedulerQueueCapacity(int schedulerQueueCapacity) {
        this.schedulerQueueCapacity = schedulerQueueCapacity;
    }

    public List<String> getInheritedEnvironmentAllowList() {
        return inheritedEnvironmentAllowList;
    }

    public void setInheritedEnvironmentAllowList(List<String> inheritedEnvironmentAllowList) {
        this.inheritedEnvironmentAllowList = inheritedEnvironmentAllowList == null
            ? new ArrayList<>()
            : new ArrayList<>(inheritedEnvironmentAllowList);
    }
}
