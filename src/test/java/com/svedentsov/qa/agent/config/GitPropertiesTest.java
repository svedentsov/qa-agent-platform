package com.svedentsov.qa.agent.config;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GitPropertiesTest {

    @Test
    void allowsEmptyPersonalAccessTokenForLocalRuntime() {
        GitProperties properties = new GitProperties(
                "https://github.com/your-organization/your-repository.git",
                ""
        );

        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(properties)).isEmpty();
        }
    }

    @Test
    void stillRequiresRepositoryUrl() {
        GitProperties properties = new GitProperties(" ", "");

        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(properties))
                    .extracting(violation -> violation.getPropertyPath().toString())
                    .containsExactly("repositoryUrl");
        }
    }
}
