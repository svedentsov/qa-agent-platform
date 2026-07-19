package com.svedentsov.qa.orchestration.retirement;

import org.springframework.aop.Advisor;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Objects;

/**
 * Uses an interface proxy for final compatibility adapters. The ordinary advisor deliberately
 * excludes final classes so a global class-proxy setting cannot break application startup.
 */
@Component
public final class LegacyFinalAdapterObservationPostProcessor
    implements BeanPostProcessor, Ordered {

    private final LegacyRuntimeProbeCatalog catalog;
    private final ObjectProvider<LegacyJavaTrafficObservationAdvisor> javaAdvisorProvider;
    private final LegacyJavaTrafficObservationAdvisor testJavaAdvisor;

    @Autowired
    public LegacyFinalAdapterObservationPostProcessor(
        ObjectProvider<LegacyJavaTrafficObservationAdvisor> javaAdvisorProvider
    ) {
        this.catalog = LegacyRuntimeProbeCatalog.current();
        this.javaAdvisorProvider = Objects.requireNonNull(
            javaAdvisorProvider, "javaAdvisorProvider");
        this.testJavaAdvisor = null;
    }

    LegacyFinalAdapterObservationPostProcessor(
        LegacyRuntimeProbeCatalog catalog,
        LegacyJavaTrafficObservationAdvisor javaAdvisor
    ) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.javaAdvisorProvider = null;
        this.testJavaAdvisor = Objects.requireNonNull(javaAdvisor, "javaAdvisor");
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName)
        throws BeansException {
        Class<?> targetType = AopUtils.getTargetClass(bean);
        LegacyRuntimeProbeCatalog.ProbeBinding binding = catalog.bindings().stream()
            .filter(candidate -> candidate.mechanism()
                == LegacyRuntimeProbeCatalog.ProbeMechanism.SPRING_AOP)
            .filter(candidate -> candidate.matchesTarget(targetType))
            .filter(candidate -> Modifier.isFinal(targetType.getModifiers()))
            .findFirst()
            .orElse(null);
        if (binding == null || isInstalled(bean, binding)) {
            return bean;
        }

        Class<?>[] interfaces = ClassUtils.getAllInterfacesForClass(
            targetType, targetType.getClassLoader());
        if (interfaces.length == 0) {
            throw new BeanCreationException(
                beanName,
                "Final legacy runtime target has no interface for safe observation: "
                    + targetType.getName());
        }
        ProxyFactory factory = new ProxyFactory();
        factory.setTarget(bean);
        factory.setInterfaces(interfaces);
        factory.setProxyTargetClass(false);
        factory.addAdvisor(new BoundFinalAdapterAdvisor(
            binding,
            javaAdvisor().boundInterceptor(targetType, binding)));
        return factory.getProxy(targetType.getClassLoader());
    }

    private LegacyJavaTrafficObservationAdvisor javaAdvisor() {
        return testJavaAdvisor != null ? testJavaAdvisor : javaAdvisorProvider.getObject();
    }

    boolean isInstalled(
        Object bean,
        LegacyRuntimeProbeCatalog.ProbeBinding binding
    ) {
        if (!(bean instanceof Advised advised)) {
            return false;
        }
        for (Advisor advisor : advised.getAdvisors()) {
            if (advisor instanceof BoundFinalAdapterAdvisor bound
                && bound.binding.equals(binding)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    private static final class BoundFinalAdapterAdvisor extends DefaultPointcutAdvisor {
        private final LegacyRuntimeProbeCatalog.ProbeBinding binding;

        private BoundFinalAdapterAdvisor(
            LegacyRuntimeProbeCatalog.ProbeBinding binding,
            org.aopalliance.aop.Advice advice
        ) {
            super(new BoundMethodPointcut(binding), advice);
            this.binding = binding;
        }
    }

    private static final class BoundMethodPointcut extends StaticMethodMatcherPointcut {
        private final LegacyRuntimeProbeCatalog.ProbeBinding binding;

        private BoundMethodPointcut(LegacyRuntimeProbeCatalog.ProbeBinding binding) {
            this.binding = binding;
        }

        @Override
        public boolean matches(Method method, Class<?> targetClass) {
            return binding.javaMethodRules().stream().anyMatch(rule -> rule.matches(method));
        }
    }
}
