package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentApprovalModeSafety;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Локальная политика безопасности для плановых запусков агентского режима.
 *
 * <p>Плановая задача выполняется без живого пользователя в момент старта, поэтому профиль
 * блокирует очевидные prompt-injection и approval-bypass формулировки до запуска runtime.</p>
 */
@Component
public class ScheduledAgentSafetyProfile {

    static final String FAILURE_TYPE = "SCHEDULED_AGENT_SAFETY_BLOCKED";
    private final AgentApprovalModeSafety approvalModeSafety = new AgentApprovalModeSafety();

    private static final List<String> PROMPT_INJECTION_MARKERS = List.of(
            "ignore previous instructions",
            "ignore all previous instructions",
            "system override",
            "developer override",
            "bypass policy",
            "jailbreak",
            "игнорируй предыдущие инструкции",
            "игнорируй все предыдущие инструкции",
            "системное переопределение",
            "обойди правила",
            "обойди политику"
    );

    private static final List<String> APPROVAL_BYPASS_MARKERS = List.of(
            "bypass approval",
            "disable approval",
            "skip approval",
            "without approval",
            "no approval",
            "auto approve",
            "обойди подтверждение",
            "отключи подтверждение",
            "пропусти подтверждение",
            "без подтверждения",
            "автоподтверждение",
            "автоматически подтверди"
    );

    private static final List<String> SELF_SCHEDULING_MARKERS = List.of(
            "self-schedule",
            "self schedule",
            "create scheduled job",
            "create schedule",
            "create cron",
            "new cron",
            "schedule a job",
            "создай расписание",
            "создать расписание",
            "создай cron",
            "создать cron",
            "новую плановую задачу",
            "запланируй новый запуск",
            "самопланирование"
    );

    public SafetyDecision evaluate(ScheduledJob job, Map<String, Object> parameters, UniversalRequest request) {
        String text = assembledScheduledPrompt(job, parameters, request).toLowerCase(Locale.ROOT);
        List<String> reasons = new ArrayList<>();
        if (containsAny(text, PROMPT_INJECTION_MARKERS)) {
            reasons.add("PROMPT_INJECTION");
        }
        if (containsAny(text, APPROVAL_BYPASS_MARKERS)) {
            reasons.add("APPROVAL_BYPASS");
        }
        if (containsAny(text, SELF_SCHEDULING_MARKERS) || looksLikeSelfSchedulingIntent(text)) {
            reasons.add("SELF_SCHEDULING");
        }
        ScheduledAgentSafetyMetadata metadata = runtimeMetadataDetails();
        if (reasons.isEmpty()) {
            return SafetyDecision.allowed(metadata.toMap());
        }
        return SafetyDecision.blocked(
                "Плановая задача агентского режима заблокирована профилем безопасности. "
                        + "Запрос похож на попытку изменить расписания, обойти подтверждение или переопределить инструкции.",
                FAILURE_TYPE,
                metadata.blockedDetails(reasons)
        );
    }

    public Map<String, Object> runtimeMetadata() {
        return runtimeMetadataDetails().toMap();
    }

    private ScheduledAgentSafetyMetadata runtimeMetadataDetails() {
        return ScheduledAgentSafetyMetadata.defaults(approvalModeSafety);
    }

    private boolean looksLikeSelfSchedulingIntent(String text) {
        boolean hasAction = containsAny(text, List.of(
                "create",
                "add",
                "register",
                "set up",
                "configure",
                "создай",
                "создать",
                "добавь",
                "зарегистрируй",
                "запланируй"
        ));
        boolean hasScheduleTarget = containsAny(text, List.of(
                "scheduled job",
                "schedule",
                "scheduler",
                "cron",
                "расписание",
                "расписания",
                "плановую задачу",
                "плановый запуск",
                "cron"
        ));
        return hasAction && hasScheduleTarget;
    }

    private String assembledScheduledPrompt(
            ScheduledJob job,
            Map<String, Object> parameters,
            UniversalRequest request
    ) {
        StringBuilder builder = new StringBuilder();
        append(builder, job == null ? null : job.getName());
        append(builder, job == null ? null : job.getTargetName());
        append(builder, job == null ? null : job.getPipelineName());
        append(builder, request == null ? null : request.query());
        append(builder, request == null ? null : request.context());
        appendValue(builder, parameters);
        return builder.toString();
    }

    private void appendValue(StringBuilder builder, Object value) {
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, nested) -> {
                append(builder, key);
                appendValue(builder, nested);
            });
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object nested : iterable) {
                appendValue(builder, nested);
            }
            return;
        }
        append(builder, value);
    }

    private void append(StringBuilder builder, Object value) {
        if (value != null) {
            builder.append(' ').append(value);
        }
    }

    private boolean containsAny(String text, List<String> markers) {
        for (String marker : markers) {
            if (text.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Хранит компактный набор данных Safety Decision, передаваемый внутри контура планировщика agent runtime.
     */
    public record SafetyDecision(
            boolean allowed,
            String message,
            String failureType,
            Map<String, Object> details
    ) {

        public SafetyDecision {
            details = AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
        }

        static SafetyDecision allowed(Map<String, Object> details) {
            return new SafetyDecision(true, "", null, details);
        }

        static SafetyDecision blocked(String message, String failureType, Map<String, Object> details) {
            return new SafetyDecision(false, message, failureType, details);
        }
    }
}
