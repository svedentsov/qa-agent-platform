package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.ReactiveTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@Tag("push-quality-architecture")
class PushGoldenPipelineRepositoryProxyArchitectureTest {
    @Test
    void supportsTheClassProxyRequiredBySpringRepositoryExceptionTranslation() {
        var repository = new PostgresPushGoldenPipelineRunRepository(
            mock(DatabaseClient.class), mock(ReactiveTransactionManager.class));
        var factory = new ProxyFactory(repository);
        factory.setProxyTargetClass(true);
        factory.addAdvice((MethodInterceptor) invocation -> invocation.proceed());

        assertThat(factory.getProxy())
            .isInstanceOf(PostgresPushGoldenPipelineRunRepository.class)
            .isNotSameAs(repository);
    }
}
