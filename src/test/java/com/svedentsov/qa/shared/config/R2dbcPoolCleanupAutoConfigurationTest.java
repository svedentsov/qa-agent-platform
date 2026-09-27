package com.svedentsov.qa.shared.config;

import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import io.r2dbc.spi.ConnectionFactoryOptions;
import io.r2dbc.spi.Option;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.r2dbc.ConnectionFactoryOptionsBuilderCustomizer;
import org.springframework.boot.autoconfigure.r2dbc.R2dbcAutoConfiguration;
import org.springframework.boot.autoconfigure.r2dbc.R2dbcConnectionDetails;
import org.springframework.boot.autoconfigure.r2dbc.R2dbcProperties;
import org.springframework.boot.r2dbc.ConnectionFactoryBuilder;
import org.springframework.boot.r2dbc.ConnectionFactoryDecorator;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.Ordered;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class R2dbcPoolCleanupAutoConfigurationTest {
    // Never connects. Synthetic values test precedence without printing credentials.
    private static final String URL = "r2dbc:postgresql://localhost:9/fixture?applicationName=url-name";
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withPropertyValues("spring.r2dbc.username=fixture")
        .withConfiguration(AutoConfigurations.of(R2dbcAutoConfiguration.class,
            R2dbcPoolCleanupAutoConfiguration.class));

    @Test
    void registeredAutoConfigurationRunsBeforeBootAndPreservesPropertyOptionsAndOrder() {
        var captured = new AtomicReference<ConnectionFactoryOptions>();
        var order = new ArrayList<String>();
        runner.withPropertyValues("spring.r2dbc.url=" + URL,
                "spring.r2dbc.username=synthetic-user", "spring.r2dbc.password=synthetic-password",
                "spring.r2dbc.pool.initial-size=0", "spring.r2dbc.pool.max-size=3",
                "spring.r2dbc.pool.max-acquire-time=7s", "spring.r2dbc.pool.max-validation-time=2s",
                "spring.r2dbc.properties.applicationName=property-name")
            .withBean("late", ConnectionFactoryOptionsBuilderCustomizer.class,
                () -> new OptionsCustomizer(20, () -> order.add("late"), "custom-name"))
            .withBean("early", ConnectionFactoryOptionsBuilderCustomizer.class,
                () -> new OptionsCustomizer(10, () -> order.add("early"), "early-name"))
            .withBean(ConnectionFactoryDecorator.class, () -> factory -> {
                order.add("decorator");
                assertThat(factory).isNotInstanceOf(ConnectionPool.class);
                captured.set(ConnectionFactoryBuilder.derivedFrom(factory).buildOptions());
                return factory;
            })
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(ConnectionFactory.class)
                    .hasSingleBean(R2dbcPoolCleanupAutoConfiguration.class);
                var pool = context.getBean(ConnectionPool.class);
                assertThat(pool.getMetrics().orElseThrow().getMaxAllocatedSize()).isEqualTo(3);
                assertThat(ReflectionTestUtils.getField(pool, "maxAcquireTime")).isEqualTo(Duration.ofSeconds(7));
                assertThat(ReflectionTestUtils.getField(pool, "maxValidationTime")).isEqualTo(Duration.ofSeconds(2));
                assertThat(ReflectionTestUtils.getField(pool, "preRelease")).isNotNull();
                assertThat(order).containsExactly("early", "late", "decorator");
                var options = captured.get();
                assertThat(options.getValue(Option.valueOf("applicationName"))).isEqualTo("custom-name");
                assertThat("synthetic-user".equals(options.getValue(ConnectionFactoryOptions.USER))).isTrue();
                assertThat("synthetic-password".equals(options.getValue(ConnectionFactoryOptions.PASSWORD))).isTrue();
            });
    }

    @Test
    void urlCredentialsAndDatabaseTakePrecedenceOverSeparateProperties() {
        var captured = new AtomicReference<ConnectionFactoryOptions>();
        runner.withPropertyValues("spring.r2dbc.url=r2dbc:postgresql://url-user:url-password@localhost:9/url-db",
                "spring.r2dbc.username=ignored-user", "spring.r2dbc.password=ignored-password",
                "spring.r2dbc.name=ignored-db", "spring.r2dbc.pool.initial-size=0")
            .withBean(ConnectionFactoryDecorator.class, () -> factory -> {
                captured.set(ConnectionFactoryBuilder.derivedFrom(factory).buildOptions());
                return factory;
            }).run(context -> {
                assertThat(context).hasNotFailed();
                var options = captured.get();
                assertThat("url-user".equals(options.getValue(ConnectionFactoryOptions.USER))).isTrue();
                assertThat("url-password".equals(options.getValue(ConnectionFactoryOptions.PASSWORD))).isTrue();
                assertThat(options.getValue(ConnectionFactoryOptions.DATABASE)).isEqualTo("url-db");
            });
    }

    @Test
    void serviceConnectionDetailsOverrideAllPropertyConnectionOptions() {
        var captured = new AtomicReference<ConnectionFactoryOptions>();
        var options = ConnectionFactoryOptions.parse(URL).mutate()
            .option(ConnectionFactoryOptions.DATABASE, "details-db")
            .option(ConnectionFactoryOptions.USER, "details-user")
            .option(ConnectionFactoryOptions.PASSWORD, "details-password").build();
        runner.withPropertyValues("spring.r2dbc.url=r2dbc:invalid://ignored/ignored",
                "spring.r2dbc.username=ignored", "spring.r2dbc.password=ignored",
                "spring.r2dbc.pool.initial-size=0")
            .withBean(R2dbcConnectionDetails.class, () -> () -> options)
            .withBean(ConnectionFactoryDecorator.class, () -> factory -> {
                captured.set(ConnectionFactoryBuilder.derivedFrom(factory).buildOptions());
                return factory;
            }).run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(R2dbcConnectionDetails.class);
                assertThat(captured.get().equals(options)).isTrue();
            });
    }

    @Test
    void disabledPoolRemainsBootUnpooledFactory() {
        runner.withPropertyValues("spring.r2dbc.url=" + URL, "spring.r2dbc.pool.enabled=false")
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(ConnectionFactory.class)
                    .doesNotHaveBean(R2dbcPoolCleanupAutoConfiguration.class);
                assertThat(context.getBean(ConnectionFactory.class)).isNotInstanceOf(ConnectionPool.class);
            });
    }

    @Test
    void customUserConnectionFactoryIsNeverReplaced() {
        ConnectionFactory custom = ConnectionFactories.get(ConnectionFactoryOptions.parse(URL).mutate()
            .option(ConnectionFactoryOptions.USER, "fixture").build());
        runner.withBean(ConnectionFactory.class, () -> custom).run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(ConnectionFactory.class)
                .doesNotHaveBean(R2dbcPoolCleanupAutoConfiguration.class);
            assertThat(context.getBean(ConnectionFactory.class)).isSameAs(custom);
        });
    }

    @Test
    void urlPoolKeepsUrlSettingsAndAppliesDecoratorsAfterPoolCreation() {
        var seen = new AtomicReference<ConnectionFactory>();
        runner.withPropertyValues("spring.r2dbc.url=r2dbc:pool:postgresql://localhost:9/fixture"
                + "?initialSize=0&maxSize=4&maxAcquireTime=PT8S")
            .withBean(ConnectionFactoryDecorator.class, () -> factory -> {
                assertThat(factory).isInstanceOf(ConnectionPool.class);
                seen.set(factory);
                return factory;
            }).run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(ConnectionFactory.class);
                var pool = context.getBean(ConnectionPool.class);
                assertThat(pool).isSameAs(seen.get());
                assertThat(pool.getMetrics().orElseThrow().getMaxAllocatedSize()).isEqualTo(4);
                assertThat(ReflectionTestUtils.getField(pool, "maxAcquireTime")).isEqualTo(Duration.ofSeconds(8));
                assertThat(ReflectionTestUtils.getField(pool, "preRelease")).isNotNull();
            });
        assertThat(((ConnectionPool) seen.get()).isDisposed()).isTrue();
    }

    @Test
    void conflictingUrlAndPropertyPoolConfigurationStillFails() {
        runner.withPropertyValues("spring.r2dbc.url=r2dbc:pool:postgresql://localhost:9/fixture",
                "spring.r2dbc.pool.max-size=2").run(context -> assertThat(context).hasFailed());
    }

    @Test
    void invalidConfiguredCleanupIsRejectedRatherThanIgnored() {
        runner.withPropertyValues("spring.r2dbc.url=" + URL, "spring.r2dbc.pool.initial-size=0",
                "spring.r2dbc.properties.preRelease=not-a-function")
            .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void everyPinnedBootPropertyPoolSettingIsPreserved() {
        var properties = new R2dbcProperties.Pool();
        properties.setInitialSize(2);
        properties.setMaxSize(5);
        properties.setMinIdle(1);
        properties.setAcquireRetry(3);
        properties.setMaxAcquireTime(Duration.ofSeconds(7));
        properties.setMaxCreateConnectionTime(Duration.ofSeconds(11));
        properties.setMaxIdleTime(Duration.ofSeconds(13));
        properties.setMaxLifeTime(Duration.ofSeconds(17));
        properties.setMaxValidationTime(Duration.ofSeconds(19));
        properties.setValidationDepth(io.r2dbc.spi.ValidationDepth.REMOTE);
        properties.setValidationQuery("SELECT 42");
        ConnectionFactory factory = ConnectionFactories.get(ConnectionFactoryOptions.parse(URL).mutate()
            .option(ConnectionFactoryOptions.USER, "fixture").build());
        var config = R2dbcPoolCleanupAutoConfiguration.propertyPoolConfiguration(factory, properties, null);
        // Pinned r2dbc-pool exposes configuration accessors package-privately.
        java.util.Map.ofEntries(
            java.util.Map.entry("initialSize", 2), java.util.Map.entry("maxSize", 5),
            java.util.Map.entry("minIdle", 1), java.util.Map.entry("acquireRetry", 3),
            java.util.Map.entry("maxAcquireTime", Duration.ofSeconds(7)),
            java.util.Map.entry("maxCreateConnectionTime", Duration.ofSeconds(11)),
            java.util.Map.entry("maxIdleTime", Duration.ofSeconds(13)),
            java.util.Map.entry("maxLifeTime", Duration.ofSeconds(17)),
            java.util.Map.entry("maxValidationTime", Duration.ofSeconds(19)),
            java.util.Map.entry("validationDepth", io.r2dbc.spi.ValidationDepth.REMOTE),
            java.util.Map.entry("validationQuery", "SELECT 42"))
            .forEach((name, expected) -> assertThat(ReflectionTestUtils.getField(config, name))
                .as(name).isEqualTo(expected));
        assertThat(ReflectionTestUtils.getField(config, "preRelease")).isNotNull();
        assertThat(ReflectionTestUtils.getField(config, "connectionFactory")).isSameAs(factory);
    }

    @Test
    void autoConfigurationIsRegisteredForApplicationDiscovery() throws Exception {
        try (var resource = getClass().getClassLoader().getResourceAsStream(
                "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports")) {
            assertThat(resource).isNotNull();
            assertThat(new String(resource.readAllBytes(), StandardCharsets.UTF_8))
                .contains(R2dbcPoolCleanupAutoConfiguration.class.getName());
        }
    }

    private record OptionsCustomizer(int order, Runnable recordOrder, String applicationName)
            implements ConnectionFactoryOptionsBuilderCustomizer, Ordered {
        @Override public int getOrder() { return order; }
        @Override public void customize(ConnectionFactoryOptions.Builder builder) {
            recordOrder.run();
            builder.option(Option.valueOf("applicationName"), applicationName);
        }
    }
}
