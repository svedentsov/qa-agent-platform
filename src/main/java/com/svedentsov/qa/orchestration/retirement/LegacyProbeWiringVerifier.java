package com.svedentsov.qa.orchestration.retirement;

import org.springframework.aop.Advisor;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.lang.reflect.Modifier;

/** Verifies live Spring wiring before any interval may be called complete. */
@Component
public final class LegacyProbeWiringVerifier {

    private final ApplicationContext applicationContext;
    private final LegacyJavaTrafficObservationAdvisor javaAdvisor;
    private final LegacyFinalAdapterObservationPostProcessor finalAdapterPostProcessor;

    public LegacyProbeWiringVerifier(
        ApplicationContext applicationContext,
        LegacyJavaTrafficObservationAdvisor javaAdvisor,
        LegacyFinalAdapterObservationPostProcessor finalAdapterPostProcessor
    ) {
        this.applicationContext = Objects.requireNonNull(applicationContext, "applicationContext");
        this.javaAdvisor = Objects.requireNonNull(javaAdvisor, "javaAdvisor");
        this.finalAdapterPostProcessor = Objects.requireNonNull(
            finalAdapterPostProcessor, "finalAdapterPostProcessor");
    }

    public ProbeWiringStatus verify(LegacyRuntimeProbeCatalog.ProbeBinding binding) {
        Objects.requireNonNull(binding, "binding");
        if (applicationContext.getBeansOfType(LegacyProbeCoverageScheduler.class).isEmpty()) {
            return ProbeWiringStatus.unhealthy(
                "The durable legacy probe coverage scheduler is not a live bean");
        }
        return switch (binding.mechanism()) {
            case HTTP_FILTER -> verifyHttpFilter();
            case SPRING_AOP -> verifyJavaAdvisor(binding);
        };
    }

    private ProbeWiringStatus verifyHttpFilter() {
        boolean present = !applicationContext
            .getBeansOfType(LegacyHttpTrafficObservationFilter.class)
            .isEmpty();
        return present
            ? ProbeWiringStatus.connected()
            : ProbeWiringStatus.unhealthy("The legacy HTTP observation filter is not a live bean");
    }

    private ProbeWiringStatus verifyJavaAdvisor(
        LegacyRuntimeProbeCatalog.ProbeBinding binding
    ) {
        Class<?> targetType;
        try {
            targetType = ClassUtils.forName(
                binding.targetTypeName(), applicationContext.getClassLoader());
        } catch (Throwable error) {
            return ProbeWiringStatus.unhealthy(
                "The observed Java target cannot be loaded: " + binding.targetTypeName());
        }
        Set<String> beanNames = targetBeanNames(targetType);
        if (beanNames.isEmpty()) {
            return ProbeWiringStatus.unhealthy(
                "The observed Java target is not a live bean: " + binding.targetTypeName());
        }
        boolean targetResolved = false;
        for (String beanName : beanNames) {
            Object bean;
            try {
                bean = applicationContext.getBean(beanName);
            } catch (Throwable error) {
                return ProbeWiringStatus.unhealthy(
                    "The observed Java bean cannot be resolved: " + beanName);
            }
            if (!isTargetBean(bean, targetType)) {
                continue;
            }
            targetResolved = true;
            if (!AopUtils.isAopProxy(bean) || !(bean instanceof Advised advised)) {
                return ProbeWiringStatus.unhealthy(
                    "The observed Java bean has no active proxy: " + beanName);
            }
            boolean installed = Modifier.isFinal(targetType.getModifiers())
                ? finalAdapterPostProcessor.isInstalled(bean, binding)
                : Arrays.stream(advised.getAdvisors())
                    .map(Advisor.class::cast)
                    .anyMatch(candidate -> candidate == javaAdvisor);
            if (!installed) {
                return ProbeWiringStatus.unhealthy(
                    "The exact ORCH-603 advisor is absent from bean: " + beanName);
            }
        }
        return targetResolved
            ? ProbeWiringStatus.connected()
            : ProbeWiringStatus.unhealthy(
                "The observed Java target is not a live bean: " + binding.targetTypeName());
    }

    private Set<String> targetBeanNames(Class<?> targetType) {
        Set<String> result = new LinkedHashSet<>(Arrays.asList(
            applicationContext.getBeanNamesForType(targetType, true, false)));
        if (!Modifier.isFinal(targetType.getModifiers())) {
            return result;
        }
        for (Class<?> contract : ClassUtils.getAllInterfacesForClass(
            targetType, applicationContext.getClassLoader())) {
            result.addAll(Arrays.asList(
                applicationContext.getBeanNamesForType(contract, true, false)));
        }
        return result;
    }

    private boolean isTargetBean(Object bean, Class<?> targetType) {
        Class<?> actualType = bean instanceof Advised advised
            ? advised.getTargetSource().getTargetClass()
            : AopUtils.getTargetClass(bean);
        return actualType != null && targetType.isAssignableFrom(actualType);
    }

    public record ProbeWiringStatus(boolean healthy, String detail) {
        public ProbeWiringStatus {
            detail = detail == null ? "" : detail.trim();
            if (!healthy && detail.isBlank()) {
                throw new IllegalArgumentException("An unhealthy wiring status requires a reason");
            }
        }

        static ProbeWiringStatus connected() {
            return new ProbeWiringStatus(true, "");
        }

        static ProbeWiringStatus unhealthy(String detail) {
            return new ProbeWiringStatus(false, detail);
        }
    }
}
