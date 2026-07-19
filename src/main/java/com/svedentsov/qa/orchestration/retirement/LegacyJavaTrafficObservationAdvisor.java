package com.svedentsov.qa.orchestration.retirement;

import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import org.aopalliance.aop.Advice;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.reactivestreams.Publisher;
import org.springframework.aop.Pointcut;
import org.springframework.aop.support.AbstractPointcutAdvisor;
import org.springframework.aop.support.AopUtils;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Role;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Flow;
import java.util.function.Supplier;

/** Exact Spring AOP interception for the Java bindings declared by ORCH-603. */
@Component
@Role(BeanDefinition.ROLE_INFRASTRUCTURE)
public final class LegacyJavaTrafficObservationAdvisor extends AbstractPointcutAdvisor {

    private static final Duration DEFAULT_BLOCKING_WRITE_TIMEOUT = Duration.ofSeconds(2);

    private final LegacyRuntimeProbeCatalog catalog;
    private final Supplier<LegacyTrafficRecorder> recorderSupplier;
    private final Supplier<LegacyProbeHealthTracker> healthTrackerSupplier;
    private final Supplier<Clock> clockSupplier;
    private final Duration blockingWriteTimeout;
    private final Supplier<BackgroundTaskSupervisor> backgroundTaskSupervisorSupplier;
    private final Pointcut pointcut;
    private final Advice advice;

    @Autowired
    public LegacyJavaTrafficObservationAdvisor(
        ObjectProvider<LegacyTrafficRecorder> recorderProvider,
        ObjectProvider<LegacyProbeHealthTracker> healthTrackerProvider,
        ObjectProvider<Clock> clockProvider,
        ObjectProvider<BackgroundTaskSupervisor> backgroundTaskSupervisorProvider
    ) {
        this(
            LegacyRuntimeProbeCatalog.current(),
            provider(recorderProvider, "recorderProvider"),
            provider(healthTrackerProvider, "healthTrackerProvider"),
            provider(clockProvider, "clockProvider"),
            DEFAULT_BLOCKING_WRITE_TIMEOUT,
            provider(backgroundTaskSupervisorProvider, "backgroundTaskSupervisorProvider"));
    }

    LegacyJavaTrafficObservationAdvisor(
        LegacyRuntimeProbeCatalog catalog,
        LegacyTrafficRecorder recorder,
        LegacyProbeHealthTracker healthTracker,
        Clock clock,
        Duration blockingWriteTimeout,
        BackgroundTaskSupervisor backgroundTaskSupervisor
    ) {
        this(
            catalog,
            fixed(recorder, "recorder"),
            fixed(healthTracker, "healthTracker"),
            fixed(clock, "clock"),
            blockingWriteTimeout,
            fixed(backgroundTaskSupervisor, "backgroundTaskSupervisor"));
    }

    private LegacyJavaTrafficObservationAdvisor(
        LegacyRuntimeProbeCatalog catalog,
        Supplier<LegacyTrafficRecorder> recorderSupplier,
        Supplier<LegacyProbeHealthTracker> healthTrackerSupplier,
        Supplier<Clock> clockSupplier,
        Duration blockingWriteTimeout,
        Supplier<BackgroundTaskSupervisor> backgroundTaskSupervisorSupplier
    ) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.recorderSupplier = Objects.requireNonNull(recorderSupplier, "recorderSupplier");
        this.healthTrackerSupplier = Objects.requireNonNull(
            healthTrackerSupplier, "healthTrackerSupplier");
        this.clockSupplier = Objects.requireNonNull(clockSupplier, "clockSupplier");
        this.blockingWriteTimeout = Objects.requireNonNull(
            blockingWriteTimeout, "blockingWriteTimeout");
        this.backgroundTaskSupervisorSupplier = Objects.requireNonNull(
            backgroundTaskSupervisorSupplier, "backgroundTaskSupervisorSupplier");
        this.pointcut = new LegacyJavaPointcut();
        this.advice = (MethodInterceptor) this::observe;
    }

    @Override
    public Pointcut getPointcut() {
        return pointcut;
    }

    @Override
    public Advice getAdvice() {
        return advice;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 200;
    }

    private Object observe(MethodInvocation invocation) throws Throwable {
        Class<?> targetType = targetType(invocation);
        LegacyRuntimeProbeCatalog.ProbeBinding binding = catalog
            .matchJava(targetType, invocation.getMethod())
            .orElse(null);
        if (binding == null) {
            return invocation.proceed();
        }
        return observeBound(invocation, targetType, binding);
    }

    MethodInterceptor boundInterceptor(
        Class<?> targetType,
        LegacyRuntimeProbeCatalog.ProbeBinding binding
    ) {
        Objects.requireNonNull(targetType, "targetType");
        Objects.requireNonNull(binding, "binding");
        return invocation -> observeBound(invocation, targetType, binding);
    }

    private Object observeBound(
        MethodInvocation invocation,
        Class<?> targetType,
        LegacyRuntimeProbeCatalog.ProbeBinding binding
    ) throws Throwable {

        LegacyTrafficRecorder recorder = recorderSupplier.get();
        LegacyProbeHealthTracker healthTracker = healthTrackerSupplier.get();
        BackgroundTaskSupervisor backgroundTaskSupervisor =
            backgroundTaskSupervisorSupplier.get();
        UUID callId = UUID.randomUUID();
        Instant occurredAt = clockSupplier.get().instant();
        Mono<LegacyRetirementContracts.TrafficReceipt> receipt = recorder.recordCall(
                binding.entrypointId(),
                binding.probeId(),
                "java:" + targetType.getName(),
                correlation(invocation.getArguments(), callId),
                occurredAt,
                "legacy-probe-call:" + binding.probeId() + ":" + callId)
            .timeout(blockingWriteTimeout)
            .doOnError(error -> healthTracker.recordDeliveryFailure(binding))
            .onErrorResume(error -> Mono.empty())
            .cache();

        Class<?> returnType = invocation.getMethod().getReturnType();
        if (!isDeferred(returnType)) {
            try {
                backgroundTaskSupervisor.await(
                    "legacy-java-traffic-receipt:" + binding.probeId(),
                    receipt,
                    blockingWriteTimeout.plusMillis(100));
            } catch (Throwable error) {
                healthTracker.recordDeliveryFailure(binding);
            }
            return invocation.proceed();
        }

        Object original;
        try {
            original = invocation.proceed();
        } catch (Throwable businessError) {
            persistExceptionalInvocation(
                receipt, businessError, backgroundTaskSupervisor);
            throw businessError;
        }
        if (original == null) {
            IllegalStateException error = new IllegalStateException(
                "Observed reactive legacy method returned null: " + invocation.getMethod());
            persistExceptionalInvocation(receipt, error, backgroundTaskSupervisor);
            throw error;
        }
        return prependReceipt(returnType, original, receipt);
    }

    private Object prependReceipt(
        Class<?> returnType,
        Object original,
        Mono<LegacyRetirementContracts.TrafficReceipt> receipt
    ) {
        if (Mono.class.isAssignableFrom(returnType)) {
            return receipt.then(Mono.from((Publisher<?>) original));
        }
        if (Flux.class.isAssignableFrom(returnType)) {
            return receipt.thenMany(Flux.from((Publisher<?>) original));
        }
        if (Flow.Publisher.class.isAssignableFrom(returnType)) {
            @SuppressWarnings("unchecked")
            Flow.Publisher<Object> flow = (Flow.Publisher<Object>) original;
            return JdkFlowAdapter.publisherToFlowPublisher(
                receipt.thenMany(JdkFlowAdapter.flowPublisherToFlux(flow)));
        }
        if (Publisher.class.isAssignableFrom(returnType)) {
            return receipt.thenMany(Flux.from((Publisher<?>) original));
        }
        throw new IllegalStateException("Unsupported deferred legacy return type: " + returnType.getName());
    }

    private void persistExceptionalInvocation(
        Mono<LegacyRetirementContracts.TrafficReceipt> receipt,
        Throwable businessError,
        BackgroundTaskSupervisor backgroundTaskSupervisor
    ) {
        try {
            backgroundTaskSupervisor.await(
                "legacy-java-exception-receipt",
                receipt,
                blockingWriteTimeout);
        } catch (Throwable deliveryError) {
            businessError.addSuppressed(deliveryError);
        }
    }

    private boolean isDeferred(Class<?> returnType) {
        return Publisher.class.isAssignableFrom(returnType)
            || Flow.Publisher.class.isAssignableFrom(returnType);
    }

    private Class<?> targetType(MethodInvocation invocation) {
        Object target = invocation.getThis();
        return target == null ? invocation.getMethod().getDeclaringClass() : AopUtils.getTargetClass(target);
    }

    private String correlation(Object[] arguments, UUID fallback) {
        if (arguments != null) {
            for (Object argument : arguments) {
                if (argument instanceof UUID value) {
                    return value.toString();
                }
            }
        }
        return fallback.toString();
    }

    private static <T> Supplier<T> provider(
        ObjectProvider<T> provider,
        String name
    ) {
        Objects.requireNonNull(provider, name);
        return provider::getObject;
    }

    private static <T> Supplier<T> fixed(T value, String name) {
        T required = Objects.requireNonNull(value, name);
        return () -> required;
    }

    private final class LegacyJavaPointcut extends StaticMethodMatcherPointcut {
        @Override
        public boolean matches(Method method, Class<?> targetClass) {
            return !Modifier.isFinal(targetClass.getModifiers())
                && catalog.matchJava(targetClass, method).isPresent();
        }

        @Override
        public org.springframework.aop.ClassFilter getClassFilter() {
            return targetClass -> !Modifier.isFinal(targetClass.getModifiers())
                && catalog.hasJavaTarget(targetClass);
        }
    }
}
