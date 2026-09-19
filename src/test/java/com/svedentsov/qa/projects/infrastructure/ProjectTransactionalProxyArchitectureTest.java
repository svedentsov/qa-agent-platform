package com.svedentsov.qa.projects.infrastructure;

import com.svedentsov.qa.projects.application.ProjectUsageRegistry;
import com.svedentsov.qa.tms.application.port.ProjectDeletionCleanup;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Modifier;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@Tag("projects-architecture")
class ProjectTransactionalProxyArchitectureTest {

    @Test
    void everyNewTransactionalProjectBeanRemainsClassProxyable() throws Exception {
        var type = PostgresProjectDeletionService.class;

        assertThat(Modifier.isFinal(type.getModifiers())).isFalse();
        var method = type.getMethod("deleteIfUnused", UUID.class);
        assertThat(Modifier.isFinal(method.getModifiers())).isFalse();
        assertThat(method.isAnnotationPresent(Transactional.class)).isTrue();

        var target = new PostgresProjectDeletionService(
                mock(DatabaseClient.class),
                mock(ProjectUsageRegistry.class),
                List.<ProjectDeletionCleanup>of());
        var factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice((MethodInterceptor) invocation -> invocation.proceed());

        var proxy = factory.getProxy();
        assertThat(AopUtils.isCglibProxy(proxy)).isTrue();
        assertThat(proxy).isInstanceOf(PostgresProjectDeletionService.class);
    }
}
