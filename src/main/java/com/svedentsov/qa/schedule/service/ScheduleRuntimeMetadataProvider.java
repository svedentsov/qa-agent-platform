package com.svedentsov.qa.schedule.service;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;

@Component
public class ScheduleRuntimeMetadataProvider {

    private final Environment environment;

    public ScheduleRuntimeMetadataProvider(Environment environment) {
        this.environment = environment;
    }

    public RuntimeMetadata current() {
        return new RuntimeMetadata(
                activeEnvironment(),
                firstNonBlank(
                        environment.getProperty("build.version"),
                        environment.getProperty("info.app.version"),
                        getClass().getPackage().getImplementationVersion()
                ),
                firstNonBlank(
                        environment.getProperty("git.commit.id.abbrev"),
                        environment.getProperty("git.commit.id"),
                        System.getenv("GIT_COMMIT"),
                        System.getenv("GITHUB_SHA")
                )
        );
    }

    private String activeEnvironment() {
        String configured = environment.getProperty("app.environment");
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        String[] profiles = environment.getActiveProfiles();
        return profiles.length == 0 ? "default" : String.join(",", Arrays.asList(profiles));
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    public record RuntimeMetadata(
            String environment,
            String codeVersion,
            String gitSha
    ) {}
}
