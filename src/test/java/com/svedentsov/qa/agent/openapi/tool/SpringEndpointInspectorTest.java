package com.svedentsov.qa.agent.openapi.tool;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.reactive.result.method.annotation.RequestMappingHandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SpringEndpointInspectorTest {

    @Test
    void startsInNonWebContextWithoutRequestMappingInfrastructure() {
        new ApplicationContextRunner()
                .withUserConfiguration(SpringEndpointInspector.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(SpringEndpointInspector.class);
                    assertThat(context.getBean(SpringEndpointInspector.class).getImplementedEndpoints()).isEmpty();
                });
    }

    @Test
    void returnsNoEndpointsWhenApplicationRunsWithoutWebInfrastructure() {
        @SuppressWarnings("unchecked")
        ObjectProvider<RequestMappingHandlerMapping> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        SpringEndpointInspector inspector = new SpringEndpointInspector(provider);

        assertThat(inspector.getImplementedEndpoints()).isEmpty();
    }
}
