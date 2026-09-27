package com.svedentsov.qa.shared.config;

import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.pool.ConnectionPoolConfiguration;
import io.r2dbc.pool.PoolingConnectionFactoryProvider;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactory;
import io.r2dbc.spi.ConnectionFactoryOptions;
import org.reactivestreams.Publisher;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.boot.autoconfigure.r2dbc.ConnectionFactoryOptionsBuilderCustomizer;
import org.springframework.boot.autoconfigure.r2dbc.R2dbcAutoConfiguration;
import org.springframework.boot.autoconfigure.r2dbc.R2dbcConnectionDetails;
import org.springframework.boot.autoconfigure.r2dbc.R2dbcProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.PropertyMapper;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.r2dbc.ConnectionFactoryBuilder;
import org.springframework.boot.r2dbc.ConnectionFactoryDecorator;
import org.springframework.boot.r2dbc.EmbeddedDatabaseConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.io.ResourceLoader;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;

import java.util.function.Function;

/**
 * Boot 3.5 has no outer-pool builder customizer. Retain its property/URL pool paths,
 * option/decorator ordering and connection-details precedence, adding physical cleanup.
 * This prevents reuse of an already-dirty connection; it does not identify its origin.
 */
@AutoConfiguration(before = R2dbcAutoConfiguration.class)
@ConditionalOnClass({ConnectionPool.class, ConnectionFactory.class})
@ConditionalOnMissingBean(ConnectionFactory.class)
@Conditional(R2dbcPoolCleanupAutoConfiguration.PooledConnectionCondition.class)
@EnableConfigurationProperties(R2dbcProperties.class)
public class R2dbcPoolCleanupAutoConfiguration implements DisposableBean {
    private ConnectionPool managedPool;

    @Bean(destroyMethod = "")
    public ConnectionFactory connectionFactory(
            R2dbcProperties properties, ObjectProvider<R2dbcConnectionDetails> details,
            ObjectProvider<ConnectionFactoryOptionsBuilderCustomizer> customizers,
            ObjectProvider<ConnectionFactoryDecorator> decorators, ResourceLoader resources) {
        R2dbcConnectionDetails connectionDetails = details.getIfAvailable();
        ConnectionFactoryOptions.Builder options = connectionDetails != null
            ? connectionDetails.getConnectionFactoryOptions().mutate()
            : embeddedOptions(properties, resources);
        customizers.orderedStream().forEach(customizer -> customizer.customize(options));
        var existingRelease = options.build().getValue(PoolingConnectionFactoryProvider.PRE_RELEASE);
        var cleanup = cleanupAfter(existingRelease);
        if (new PoolingConnectionFactoryProvider().supports(options.build())) {
            // URL pool options are consumed by Boot's public builder, not an outer pool.
            // Install AFTER all customizers, composing rather than replacing their hook.
            options.option(PoolingConnectionFactoryProvider.PRE_RELEASE, cleanup);
            return ConnectionFactoryBuilder.withOptions(options)
                .decorator(factory -> {
                    managedPool = (ConnectionPool) factory;
                    return factory;
                })
                .decorators(decorators.orderedStream().toList()).build();
        }
        ConnectionFactory underlying = ConnectionFactoryBuilder.withOptions(options)
            .decorators(decorators.orderedStream().toList()).build();
        managedPool = new ConnectionPool(propertyPoolConfiguration(underlying, properties.getPool(), existingRelease));
        return managedPool;
    }

    static ConnectionPoolConfiguration propertyPoolConfiguration(
            ConnectionFactory underlying, R2dbcProperties.Pool pool, Object existingRelease) {
        PropertyMapper map = PropertyMapper.get().alwaysApplyingWhenNonNull();
        var builder = ConnectionPoolConfiguration.builder(underlying);
        map.from(pool.getMaxIdleTime()).to(builder::maxIdleTime);
        map.from(pool.getMaxLifeTime()).to(builder::maxLifeTime);
        map.from(pool.getMaxAcquireTime()).to(builder::maxAcquireTime);
        map.from(pool.getAcquireRetry()).to(builder::acquireRetry);
        map.from(pool.getMaxCreateConnectionTime()).to(builder::maxCreateConnectionTime);
        map.from(pool.getInitialSize()).to(builder::initialSize);
        map.from(pool.getMaxSize()).to(builder::maxSize);
        map.from(pool.getValidationQuery()).whenHasText().to(builder::validationQuery);
        map.from(pool.getValidationDepth()).to(builder::validationDepth);
        map.from(pool.getMinIdle()).to(builder::minIdle);
        map.from(pool.getMaxValidationTime()).to(builder::maxValidationTime);
        return builder.preRelease(cleanupAfter(existingRelease)).build();
    }

    @SuppressWarnings("unchecked")
    private static Function<Connection, Publisher<Void>> cleanupAfter(Object configuredHook) {
        if (configuredHook != null && !(configuredHook instanceof Function<?, ?>)) {
            throw new IllegalArgumentException("R2DBC preRelease must be a programmatic Function");
        }
        var existing = (Function<? super Connection, ? extends Publisher<Void>>) configuredHook;
        return connection -> Mono.defer(() -> existing == null
                ? Mono.empty() : Mono.from(existing.apply(connection)))
            // Never setAutoCommit(true): PostgreSQL would commit pending work.
            // Do not suppress failures: the real pool invalidates on preRelease error.
            .then(Mono.defer(() -> Mono.from(connection.rollbackTransaction())));
    }

    private static ConnectionFactoryOptions.Builder embeddedOptions(
            R2dbcProperties properties, ResourceLoader resources) {
        EmbeddedDatabaseConnection embedded = EmbeddedDatabaseConnection.get(resources.getClassLoader());
        if (embedded == EmbeddedDatabaseConnection.NONE) {
            throw new IllegalStateException("Failed to determine a suitable R2DBC Connection URL");
        }
        String name = properties.isGenerateUniqueName() ? properties.determineUniqueName()
            : StringUtils.hasLength(properties.getName()) ? properties.getName() : "testdb";
        var options = ConnectionFactoryOptions.parse(embedded.getUrl(name)).mutate();
        options.option(ConnectionFactoryOptions.USER,
            StringUtils.hasText(properties.getUsername()) ? properties.getUsername() : "sa");
        if (StringUtils.hasText(properties.getPassword())) {
            options.option(ConnectionFactoryOptions.PASSWORD, properties.getPassword());
        }
        return options;
    }

    @Override
    public void destroy() {
        // Own the pool even when URL-path decorators return a different factory wrapper.
        if (managedPool != null) { managedPool.dispose(); }
    }

    static final class PooledConnectionCondition extends SpringBootCondition {
        @Override
        public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var pool = Binder.get(context.getEnvironment())
                .bind("spring.r2dbc.pool", Bindable.of(R2dbcProperties.Pool.class));
            String url = context.getEnvironment().getProperty("spring.r2dbc.url");
            if (StringUtils.hasText(url) && url.contains(":pool:")) {
                if (pool.isBound()) {
                    throw new IllegalStateException("URL-based and property-based R2DBC pooling cannot be combined");
                }
                return ConditionOutcome.match("URL-based pooling with physical cleanup");
            }
            return pool.orElseGet(R2dbcProperties.Pool::new).isEnabled()
                ? ConditionOutcome.match("Property-based pooling with physical cleanup")
                : ConditionOutcome.noMatch("Property-based pooling is disabled");
        }
    }
}
