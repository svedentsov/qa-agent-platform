import {
    AgentRuntimeApprovalStatus,
    AgentRuntimeJsonObject,
    AgentRuntimeUpdateProposalStatus,
    WorkflowTraceEvent
} from '../../../types';

export type TraceMap = AgentRuntimeJsonObject;

export const asTraceArray = (value: unknown): TraceMap[] => Array.isArray(value)
    ? (value.filter(item => item && typeof item === 'object') as TraceMap[])
    : [];

export const statusLabel = (status?: string): string => {
    switch (status) {
        case 'COMPLETED':
            return 'Завершено';
        case 'SUCCEEDED':
            return 'Успешно';
        case 'FAILED':
            return 'Ошибка';
        case 'CANCELLED':
            return 'Отменено';
        case 'RUNNING':
            return 'Выполняется';
        case 'ACCEPTED':
            return 'Принято';
        case 'SUCCESS':
            return 'Успешно';
        case 'FAILURE':
            return 'Ошибка';
        case 'PENDING':
            return 'Ожидает';
        case 'APPROVED':
            return 'Подтверждено';
        case 'REJECTED':
            return 'Отклонено';
        case 'EXPIRED':
            return 'Просрочено';
        case 'RESUMING':
            return 'Возобновляется';
        case 'RESUMED':
            return 'Возобновлено';
        case 'PENDING_APPROVAL':
            return 'Ожидает подтверждения';
        case 'UNKNOWN':
            return 'Неизвестно';
        case 'agent_runtime_started':
            return 'Агентский режим запущен';
        case 'agent_runtime_decision':
            return 'Решение агентского режима';
        case 'agent_runtime_observation':
            return 'Наблюдение агентского режима';
        case 'approval_required':
            return 'Требуется подтверждение';
        case 'agent_runtime_final_answer':
            return 'Итоговый ответ агентского режима';
        case 'runtime.interrupted':
            return 'Агентский режим прерван';
        case 'runtime.cancelled':
            return 'Агентский режим отменен';
        case 'runtime.rejected':
            return 'Агентский режим отклонен';
        case 'ROUTE_RECOMMENDED':
            return 'Маршрут агентов предложен';
        case 'ROUTE_FROZEN':
            return 'Маршрут зафиксирован';
        case 'ROUTE_STARTED':
            return 'Маршрут запущен';
        case 'ROUTE_GATE_PASSED':
            return 'Проверка маршрута пройдена';
        case 'SUBAGENT_STARTED':
            return 'Агент начал работу';
        case 'SUBAGENT_PROGRESS':
            return 'Агент выполняет шаг';
        case 'SUBAGENT_FINISHED':
            return 'Агент завершил шаг';
        case 'ROUTE_STEP_ARTIFACT_RECORDED':
            return 'Артефакт шага сохранен';
        default:
            return status || 'Событие';
    }
};

export const eventLabel = (event?: string): string => {
    switch (event) {
        case 'agent_runtime_started':
            return 'Агентский режим запущен';
        case 'agent_runtime_decision':
            return 'Решение агентского режима';
        case 'agent_runtime_observation':
            return 'Наблюдение агентского режима';
        case 'agent_runtime_final_answer':
            return 'Итоговый ответ агентского режима';
        case 'approval_required':
            return 'Требуется подтверждение';
        case 'runtime.interrupted':
            return 'Агентский режим прерван';
        case 'runtime.cancelled':
            return 'Агентский режим отменен';
        case 'runtime.rejected':
            return 'Агентский режим отклонен';
        case 'runtime_recoverable_checkpoint':
            return 'Восстанавливаемая контрольная точка';
        case 'runtime_checkpoint_resumed':
            return 'Контрольная точка возобновлена';
        case 'agent_runtime_approval_result_reentered':
            return 'Результат подтверждения добавлен в чат';
        case 'agent_runtime_approval_rejected_reentered':
            return 'Отклонение подтверждения добавлено в чат';
        case 'agent_child_approval_result_reentered':
            return 'Результат дочернего подтверждения добавлен в чат';
        case 'agent_child_approval_rejected_reentered':
            return 'Отклонение дочернего подтверждения добавлено в чат';
        case 'agent_background_child_result_reentered':
            return 'Результат фоновой дочерней задачи добавлен в чат';
        case 'agent_task_board_result_reentered':
            return 'Результат доски задач добавлен в чат';
        case 'workflow_context_retrieved':
            return 'Контекст загружен';
        case 'workflow_completed':
            return 'Сценарий завершен';
        case 'workflow_failed':
            return 'Сценарий завершился ошибкой';
        case 'workflow_cancelled':
            return 'Сценарий отменен';
        case 'workflow_started':
            return 'Сценарий запущен';
        case 'ROUTE_RECOMMENDED':
            return 'Маршрут агентов предложен';
        case 'ROUTE_FROZEN':
            return 'Маршрут зафиксирован';
        case 'ROUTE_STARTED':
            return 'Маршрут запущен';
        case 'ROUTE_GATE_PASSED':
            return 'Проверка маршрута пройдена';
        case 'SUBAGENT_STARTED':
            return 'Агент начал работу';
        case 'SUBAGENT_PROGRESS':
            return 'Агент выполняет шаг';
        case 'SUBAGENT_FINISHED':
            return 'Агент завершил шаг';
        case 'ROUTE_STEP_ARTIFACT_RECORDED':
            return 'Артефакт шага сохранен';
        default:
            return event ? 'Служебная запись' : 'Запись потока';
    }
};

export const proposalTypeLabel = (value?: string): string => {
    switch (value) {
        case 'MEMORY_UPDATE':
            return 'Обновление памяти';
        case 'SKILL_UPDATE':
            return 'Обновление навыка';
        default:
            return value || 'Обновление среды выполнения';
    }
};

export const compactDetails = (details?: TraceMap): string | null => {
    if (!details) return null;
    const candidates = [details.message, details.reason, details.errorType, details.status]
        .filter(value => typeof value === 'string' && value.trim())
        .map(String);
    const value = candidates[0] ?? null;
    return value ? statusLabel(value) : null;
};

export const stringValue = (value: unknown): string => {
    if (value === null || value === undefined) return '';
    if (typeof value === 'string') return value.trim();
    if (typeof value === 'number' || typeof value === 'boolean') return String(value);
    if (Array.isArray(value)) return value.map(stringValue).filter(Boolean).join(', ');
    if (typeof value === 'object') {
        try {
            return JSON.stringify(value);
        } catch {
            return '';
        }
    }
    return String(value).trim();
};

const capabilityProfileLabel = (value: unknown): string => {
    switch (stringValue(value).toUpperCase()) {
        case 'CHAT':
            return 'Чат';
        case 'AGENT':
            return 'Агентский';
        case 'TMS':
            return 'Управление тестированием';
        case 'CI_CD':
            return 'CI/CD';
        case 'ADMIN':
            return 'Администрирование';
        case 'WEBHOOK_SAFE':
            return 'Безопасный вебхук';
        default:
            return stringValue(value);
    }
};

const evidenceFreshnessLabel = (value: unknown): string => {
    switch (stringValue(value).toUpperCase()) {
        case 'FRESH':
            return 'Актуальные';
        case 'STALE':
            return 'Устарели';
        case 'NOT_RUN':
            return 'Проверка не запускалась';
        case 'MISSING':
            return 'Нет данных';
        case 'UNKNOWN':
            return 'Неизвестно';
        default:
            return stringValue(value);
    }
};

export const mergedDetails = (details?: TraceMap): TraceMap => {
    const nested = details?.details && typeof details.details === 'object' && !Array.isArray(details.details)
        ? details.details as TraceMap
        : {};
    return { ...(details ?? {}), ...nested };
};

type TraceDetailBadge = { label: string; value: string; href?: string };

const compactId = (value: string) => value.length > 16 ? `${value.slice(0, 8)}...${value.slice(-4)}` : value;

const trajectoryLink = (sessionId: string | undefined, executionId: string) => {
    const params = new URLSearchParams();
    if (sessionId) params.set('sessionId', sessionId);
    params.set('executionId', executionId);
    params.set('limit', '50');
    return `/ai-agent-testing/trajectories?${params.toString()}`;
};

export const traceDetailBadges = (details?: TraceMap, sessionId?: string): TraceDetailBadge[] => {
    const data = mergedDetails(details);
    const badges: TraceDetailBadge[] = [];
    const push = (label: string, value: unknown, href?: string) => {
        const text = stringValue(value);
        if (text) {
            badges.push({ label, value: text, href });
        }
    };
    const pushTrajectoryLink = (label: string, value: unknown) => {
        const executionId = stringValue(value);
        if (executionId) {
            push(label, compactId(executionId), trajectoryLink(sessionId, executionId));
        }
    };

    if (data.artifactBacked === true || data.artifactId) {
        push('Артефакт', data.artifactId || 'сохранён');
    }
    if (data.artifactReason) {
        push('Причина артефакта', data.artifactReason);
    }
    if (data.artifactPreview) {
        push('Предпросмотр артефакта', data.artifactPreview);
    }
    if (data.artifactPreviewTruncated === true) {
        push('Предпросмотр', 'усечен');
    }
    if (data.aggregateOutputBudgetApplied === true) {
        const before = stringValue(data.aggregateOutputCharsBefore);
        const after = stringValue(data.aggregateOutputCharsAfter);
        const limit = stringValue(data.aggregateOutputBudgetChars);
        push('Бюджет вывода', [before && `до ${before}`, after && `после ${after}`, limit && `лимит ${limit}`].filter(Boolean).join(' · '));
    }
    if (data.approvalScope) {
        push('Область подтверждения', data.approvalScope);
    }
    if (data.sensitivePathDecision) {
        push('Чувствительный путь', data.sensitivePathDecision);
    }
    if (data.diffPreview) {
        push('Предпросмотр diff', 'есть');
    }
    if (data.toolsetSnapshot && typeof data.toolsetSnapshot === 'object') {
        const snapshot = data.toolsetSnapshot as TraceMap;
        push('Набор инструментов', [capabilityProfileLabel(snapshot.profile), snapshot.generation && `#${snapshot.generation}`].filter(Boolean).join(' '));
    }
    if (data.workerOnly === true || data.hiddenFromNormalChat === true || data.workerOnlyTaskToolsVisible === true) {
        push('Только для исполнителя', data.workerOnlyTaskToolsVisible === true ? 'доступен исполнителю' : 'скрыт из обычного чата');
    }
    if (data.scopeDenied === true) {
        push('Отказ по области доступа', data.requiredCapabilityProfile || data.currentCapabilityProfile || 'нужен другой профиль');
    }
    if (data.agentVerificationEvidence && typeof data.agentVerificationEvidence === 'object') {
        const evidence = data.agentVerificationEvidence as TraceMap;
        push('Свежесть доказательств', evidenceFreshnessLabel(evidence.status || evidence.freshness || evidence.reason));
    }
    if (data.verificationEvidenceStatus) {
        push('Свежесть доказательств', evidenceFreshnessLabel(data.verificationEvidenceStatus));
    }
    if (data.hasVerifiableHandle === true) {
        push('Проверяемые ручки', data.verifiableHandleKeys || 'есть');
    }
    if (data.trajectoryExecutionId) {
        pushTrajectoryLink('Траектория дочернего запуска', data.trajectoryExecutionId);
    }
    if (Array.isArray(data.childResults)) {
        data.childResults
            .filter(child => child && typeof child === 'object')
            .slice(0, 3)
            .forEach((child, index) => {
                const childDetails = child as TraceMap;
                pushTrajectoryLink(`Траектория дочернего запуска ${index + 1}`, childDetails.trajectoryExecutionId || childDetails.childExecutionId);
            });
    }
    if (data.childResultSelfReportOnly === true) {
        push('Результат подагента', 'только самосводка');
    }
    if (data.asyncDelegationHandleId) {
        push('Дескриптор фоновой задачи', data.asyncDelegationHandleId);
    }
    if (data.capacityDecision) {
        push('Ёмкость', statusLabel(stringValue(data.capacityDecision)));
    }
    if (data.asyncDelegationStatus) {
        push('Фоновая задача', statusLabel(stringValue(data.asyncDelegationStatus)));
    }
    if (data.busySession === true) {
        push('Занятая сессия', 'обычный текст отклонён');
    }
    if (data.rawContentIncluded === false || data.artifactRawContentInTrace === false) {
        push('Сырой контент', 'скрыт');
    }

    return badges.slice(0, 10);
};

export const isApprovalTrace = (item?: WorkflowTraceEvent): boolean => {
    const details = item?.details ?? {};
    const nestedDetails = details.details && typeof details.details === 'object'
        ? details.details as TraceMap
        : {};
    return item?.event === 'approval_required'
        || details.status === 'PENDING_APPROVAL'
        || nestedDetails.approvalRequired === true;
};

export const approvalDetails = (item?: WorkflowTraceEvent): TraceMap => {
    const details = item?.details ?? {};
    const nestedDetails = details.details && typeof details.details === 'object'
        ? details.details as TraceMap
        : {};
    return { ...details, ...nestedDetails };
};

export const traceObject = (value: unknown): TraceMap => {
    return value && typeof value === 'object' && !Array.isArray(value)
        ? value as TraceMap
        : {};
};

export const approvalMetadataBadges = (approval: TraceMap): Array<{ label: string; value: string }> => {
    const provenance = traceObject(approval.approvalProvenance);
    const diffPreview = traceObject(approval.diffPreview || provenance.diffPreview);
    const sensitivePath = traceObject(approval.sensitivePathDecision || provenance.sensitivePathDecision);
    const sideEffectCheckpoint = traceObject(approval.sideEffectCheckpoint || provenance.sideEffectCheckpoint);
    const badges: Array<{ label: string; value: string }> = [];
    const push = (label: string, value: unknown) => {
        const text = stringValue(value);
        if (text) {
            badges.push({ label, value: text });
        }
    };

    push('Область подтверждения', approval.approvalScope || provenance.approvalScope);
    push('Источник действия', approval.sourceSurface || provenance.sourceSurface);
    push('ID действия', approval.requestedActionId || provenance.requestedActionId);
    if (Object.keys(diffPreview).length > 0) {
        push('Предпросмотр изменения', diffPreview.available === false
            ? 'нет'
            : diffPreview.preview || (diffPreview.length ? `${diffPreview.length} симв.` : 'есть'));
    }
    if (Object.keys(sensitivePath).length > 0) {
        push('Чувствительный путь', sensitivePath.decision || sensitivePath.status || sensitivePath.reason || sensitivePath.path);
    }
    const checkpointId = approval.sideEffectCheckpointId || provenance.sideEffectCheckpointId || sideEffectCheckpoint.checkpointId;
    const checkpointPersisted = approval.sideEffectCheckpointPersisted === true
        || provenance.sideEffectCheckpointPersisted === true
        || sideEffectCheckpoint.persistedBeforeMutation === true;
    const checkpointPayloadRedacted = approval.sideEffectCheckpointPayloadRedacted === true
        || provenance.sideEffectCheckpointPayloadRedacted === true
        || sideEffectCheckpoint.payloadRedacted === true;
    if (checkpointPersisted || checkpointId || Object.keys(sideEffectCheckpoint).length > 0) {
        push('Контроль побочного эффекта', checkpointPersisted ? 'сохранен до мутации' : 'есть');
        push('ID контрольной точки', checkpointId);
        if (checkpointPayloadRedacted) {
            push('Нагрузка контрольной точки', 'скрыта');
        }
    }
    if (approval.approvalRawPayloadIncluded === false || provenance.rawPayloadIncluded === false) {
        push('Сырая нагрузка', 'скрыта');
    }
    return badges.slice(0, 9);
};

export const isProposalTrace = (item?: WorkflowTraceEvent): boolean => {
    const details = item?.details ?? {};
    const nestedDetails = details.details && typeof details.details === 'object'
        ? details.details as TraceMap
        : {};
    const capabilityName = String(details.capabilityName || nestedDetails.capabilityName || '');
    return item?.event === 'agent_runtime_observation'
        && typeof (nestedDetails.proposalId || details.proposalId) === 'string'
        && (capabilityName === 'SKILL_UPDATE_PROPOSE' || capabilityName === 'MEMORY_PROPOSE');
};

export const proposalDetails = (item?: WorkflowTraceEvent): TraceMap => {
    const details = item?.details ?? {};
    const nestedDetails = details.details && typeof details.details === 'object'
        ? details.details as TraceMap
        : {};
    return { ...details, ...nestedDetails };
};

export const isRecoverableCheckpointTrace = (item?: WorkflowTraceEvent): boolean => {
    const details = item?.details ?? {};
    return item?.event === 'runtime_recoverable_checkpoint'
        && details.recoverable === true;
};

export const checkpointDetails = (item?: WorkflowTraceEvent): TraceMap => {
    return item?.details ?? {};
};

export const normalizedApprovalStatus = (status?: unknown): AgentRuntimeApprovalStatus => {
    const value = typeof status === 'string' ? status : '';
    if (value === 'APPROVED' || value === 'REJECTED' || value === 'EXPIRED' || value === 'CANCELLED') {
        return value;
    }
    return 'PENDING';
};

export const normalizedProposalStatus = (status?: unknown): AgentRuntimeUpdateProposalStatus => {
    const value = typeof status === 'string' ? status : '';
    if (value === 'APPROVED' || value === 'REJECTED') {
        return value;
    }
    return 'PENDING';
};

export const isPersistedApproval = (approvalId?: unknown, persisted?: unknown): approvalId is string => {
    return typeof approvalId === 'string'
        && approvalId.trim().length > 0
        && !approvalId.startsWith('volatile-')
        && persisted !== false;
};

export const isPersistedProposal = (proposalId?: unknown): proposalId is string => {
    return typeof proposalId === 'string' && proposalId.trim().length > 0;
};

export const readableError = (error: unknown): string => {
    return error instanceof Error && error.message ? error.message : 'Не удалось выполнить действие подтверждения';
};
