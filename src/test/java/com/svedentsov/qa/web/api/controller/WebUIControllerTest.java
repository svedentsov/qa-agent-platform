package com.svedentsov.qa.web.api.controller;

import org.junit.jupiter.api.Test;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;

class WebUIControllerTest {

    @Test
    void mapsAgentLearningRoutesToSpaShell() throws NoSuchMethodException {
        GetMapping mapping = WebUIController.class
                .getMethod("serveSpaShell", Model.class)
                .getAnnotation(GetMapping.class);

        assertThat(mapping.value()).contains(
                "/login",
                "/login/**",
                "/audit",
                "/audit/**",
                "/users",
                "/users/**",
                "/access",
                "/access/**",
                "/design-system",
                "/design-system/**",
                "/agent-skill-curator",
                "/agent-skill-curator/**",
                "/agent-doctor-health",
                "/agent-doctor-health/**",
                "/agent-experience-memory",
                "/agent-experience-memory/**",
                "/agent-learning/**");
    }

    @Test
    void doesNotMapRemovedSettingsPageRoute() throws NoSuchMethodException {
        GetMapping mapping = WebUIController.class
                .getMethod("serveSpaShell", Model.class)
                .getAnnotation(GetMapping.class);

        assertThat(mapping.value()).doesNotContain("/settings", "/settings/**");
    }

    @Test
    void returnsSpaTemplateName() {
        WebUIController controller = new WebUIController();

        StepVerifier.create(controller.serveSpaShell(new ExtendedModelMap()))
                .expectNext("index_spa")
                .verifyComplete();
    }
}
