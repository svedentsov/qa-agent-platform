package com.svedentsov.qa.agent.config;

import com.svedentsov.qa.crawler.confluence.ConfluenceProperties;
import com.svedentsov.qa.shared.config.properties.GitHubProperties;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ExternalIntegrationPropertiesTest {

    @Test
    void allowsEmptyOptionalSecretsForLocalRuntime() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            assertThat(validator.validate(new GitProperties(
                    "https://github.com/your-organization/your-repository.git",
                    ""
            ))).isEmpty();
            assertThat(validator.validate(new CiProperties(
                    "http://your-jenkins-instance:8080",
                    "your-ci-user",
                    "",
                    "rollback-job"
            ))).isEmpty();
            assertThat(validator.validate(new JiraProperties(
                    "https://your-domain.atlassian.net",
                    "your-email@example.com",
                    "",
                    "rollback-job"
            ))).isEmpty();
            assertThat(validator.validate(new ConfluenceProperties(
                    "https://your-domain.atlassian.net",
                    "your-email@example.com",
                    ""
            ))).isEmpty();
            assertThat(validator.validate(new GitHubProperties("", ""))).isEmpty();
        }
    }

    @Test
    void stillRequiresOperationalIntegrationCoordinates() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            assertThat(validator.validate(new GitProperties(" ", "")))
                    .extracting(violation -> violation.getPropertyPath().toString())
                    .containsExactly("repositoryUrl");
            assertThat(validator.validate(new CiProperties(" ", " ", "", " ")))
                    .extracting(violation -> violation.getPropertyPath().toString())
                    .containsExactlyInAnyOrder("baseUrl", "username", "rollbackJobName");
            assertThat(validator.validate(new JiraProperties(" ", " ", "", " ")))
                    .extracting(violation -> violation.getPropertyPath().toString())
                    .containsExactlyInAnyOrder("baseUrl", "apiUser", "rollbackJobName");
            assertThat(validator.validate(new ConfluenceProperties(" ", " ", "")))
                    .extracting(violation -> violation.getPropertyPath().toString())
                    .containsExactlyInAnyOrder("baseUrl", "apiUser");
        }
    }
}
