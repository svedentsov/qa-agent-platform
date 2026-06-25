package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.shared.exception.ProcessingException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public class WorkflowOutputReferenceResolver {

    public static final String REF_KEY = "$ref";
    public static final String WORKFLOW_STEPS_PREFIX = "workflowSteps.";

    public Map<String, Object> resolveArguments(Map<String, Object> arguments, Map<String, Object> accumulatedContext) {
        if (arguments == null || arguments.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> resolved = new LinkedHashMap<>();
        arguments.forEach((key, value) -> resolved.put(key, resolveValue(value, accumulatedContext)));
        return resolved;
    }

    public static boolean isOutputReference(Object value) {
        return value instanceof Map<?, ?> map && map.get(REF_KEY) instanceof String;
    }

    public static String referencedStepId(Object value) {
        if (!isOutputReference(value)) {
            return null;
        }
        Object rawRef = ((Map<?, ?>) value).get(REF_KEY);
        String reference = rawRef == null ? null : rawRef.toString().trim();
        if (reference == null || !reference.startsWith(WORKFLOW_STEPS_PREFIX)) {
            return null;
        }
        String tail = reference.substring(WORKFLOW_STEPS_PREFIX.length());
        int separator = tail.indexOf('.');
        if (separator <= 0) {
            return null;
        }
        return tail.substring(0, separator);
    }

    private Object resolveValue(Object value, Map<String, Object> accumulatedContext) {
        if (isOutputReference(value)) {
            return resolveReference(((Map<?, ?>) value).get(REF_KEY), accumulatedContext);
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> resolved = new LinkedHashMap<>();
            map.forEach((key, nestedValue) -> resolved.put(Objects.toString(key), resolveValue(nestedValue, accumulatedContext)));
            return resolved;
        }
        if (value instanceof List<?> list) {
            List<Object> resolved = new ArrayList<>(list.size());
            for (Object item : list) {
                resolved.add(resolveValue(item, accumulatedContext));
            }
            return resolved;
        }
        return value;
    }

    private Object resolveReference(Object rawReference, Map<String, Object> accumulatedContext) {
        String reference = rawReference == null ? null : rawReference.toString().trim();
        if (reference == null || reference.isBlank()) {
            throw new ProcessingException("Workflow output reference is blank.");
        }
        if (!reference.startsWith(WORKFLOW_STEPS_PREFIX)) {
            throw new ProcessingException("Workflow output reference must start with '" + WORKFLOW_STEPS_PREFIX + "': " + reference);
        }

        Object current = accumulatedContext;
        for (String part : reference.split("\\.")) {
            if (current instanceof Map<?, ?> map && map.containsKey(part)) {
                current = map.get(part);
            } else {
                throw new ProcessingException("Workflow output reference cannot be resolved: " + reference);
            }
        }
        return current;
    }
}
