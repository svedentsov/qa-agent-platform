-- Native control owns execution and publication. The retired application
-- command has no callers or dependent database objects. Do not use CASCADE:
-- an unexpected dependency must stop the upgrade rather than remove a guard.
DROP FUNCTION public.push_quality_golden_record_ai_control_v771(
    uuid, uuid, uuid, uuid, uuid, text, text, uuid, text, text, uuid,
    timestamp with time zone
);
