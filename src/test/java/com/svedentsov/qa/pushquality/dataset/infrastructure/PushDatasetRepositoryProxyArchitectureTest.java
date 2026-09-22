package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.ReactiveTransactionManager;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@Tag("push-quality-architecture")
class PushDatasetRepositoryProxyArchitectureTest {
    @ParameterizedTest
    @MethodSource("repositories")
    void supportsClassProxyForRepositoryExceptionTranslation(Object repository) {
        var factory = new ProxyFactory(repository);
        factory.setProxyTargetClass(true);
        factory.addAdvice((MethodInterceptor) invocation -> invocation.proceed());

        assertThat(factory.getProxy())
            .isInstanceOf(repository.getClass())
            .isNotSameAs(repository);
    }

    private static Stream<Object> repositories() {
        DatabaseClient database = mock(DatabaseClient.class);
        ObjectMapper mapper = new ObjectMapper();
        return Stream.of(
            new PostgresPushDatasetRevisionAllocator(database),
            new PostgresPushDatasetTemporalReadRepository(database, mapper),
            new PostgresPushDatasetReadyManifestRepository(
                database, mapper, mock(ReactiveTransactionManager.class)
            )
        );
    }
}
