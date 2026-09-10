package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenControlIsolationPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidencePort;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;

import java.lang.reflect.Modifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@Tag("push-quality-architecture")
class PushGoldenControlIsolationRepositoryArchitectureTest {
    @Test
    void durableEvidenceRepositorySupportsProductionClassBasedExceptionTranslationProxy() throws Exception {
        var type = PostgresPushGoldenIsolationEvidenceRepository.class;
        assertThat(type.isAnnotationPresent(Repository.class)).isTrue();
        assertThat(Modifier.isFinal(type.getModifiers())).isFalse();
        for (var portMethod : PushGoldenIsolationEvidencePort.class.getMethods()) {
            var implementation = type.getMethod(portMethod.getName(), portMethod.getParameterTypes());
            assertThat(Modifier.isFinal(implementation.getModifiers())).isFalse();
        }
        var target = new PostgresPushGoldenIsolationEvidenceRepository(mock(DatabaseClient.class),
            new ObjectMapper(), mock(ReactiveTransactionManager.class));
        var factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice((MethodInterceptor) invocation -> invocation.proceed());
        assertThat(AopUtils.isCglibProxy(factory.getProxy())).isTrue();
    }

    @Test
    void repositorySupportsProductionClassBasedExceptionTranslationProxy() throws Exception {
        var type = PostgresPushGoldenControlIsolationRepository.class;
        assertThat(type.isAnnotationPresent(Repository.class)).isTrue();
        assertThat(Modifier.isFinal(type.getModifiers())).isFalse();
        for (var portMethod : PushGoldenControlIsolationPort.class.getMethods()) {
            var implementation = type.getMethod(portMethod.getName(), portMethod.getParameterTypes());
            assertThat(Modifier.isFinal(implementation.getModifiers()))
                .as("Repository operation %s must remain interceptable", portMethod.getName()).isFalse();
        }

        var target = new PostgresPushGoldenControlIsolationRepository(
            mock(DatabaseClient.class), mock(ReactiveTransactionManager.class));
        var factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice((MethodInterceptor) invocation -> invocation.proceed());

        var proxy = factory.getProxy();
        assertThat(AopUtils.isCglibProxy(proxy)).isTrue();
        assertThat(proxy).isInstanceOf(PostgresPushGoldenControlIsolationRepository.class);
        assertThat(proxy).isInstanceOf(PushGoldenControlIsolationPort.class);
    }
}
