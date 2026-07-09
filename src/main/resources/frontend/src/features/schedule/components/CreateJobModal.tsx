import React, { useEffect, useMemo, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { AlertTriangle, CheckCircle2, Clock, RefreshCw, XCircle } from 'lucide-react';
import {
    CreateScheduledJobRequest,
    FieldValidationError,
    JobTriggerType,
    ScheduleMappingLevel,
    SchedulePreviewResponse,
    ScheduleTargetType,
    ScheduledExecutionMode,
    ScheduleWarning
} from '../types/schedule.types';
import { FormField, FormFieldsGrid, Modal } from '../../../components';
import { Button } from '../../../components/elements';
import * as api from '../api/scheduleApi';
import styles from './CreateJobModal.module.css';

interface CreateJobModalProps {
    isOpen: boolean;
    onClose: () => void;
    onSuccess: () => void;
    title?: string;
}

interface FormData {
    name: string;
    description: string;
    triggerType: JobTriggerType;
    cronExpression: string;
    intervalMs: number | null;
    executeAt: string;
    timeZone: string;
    handlerClass: string;
    targetType: ScheduleTargetType | '';
    targetName: string;
    mappingLevel: ScheduleMappingLevel;
    owner: string;
    parameterSchemaId: string;
    projectId: string;
    parameters: string;
    executionMode: ScheduledExecutionMode;
    deterministicHandlerClass: string;
    deterministicParameters: string;
    gateHandlerClass: string;
    gateParameters: string;
    maxRetries: number;
    timeoutMs: number;
    enabled: boolean;
}

const initialFormData: FormData = {
    name: '',
    description: '',
    triggerType: 'CRON',
    cronExpression: '0 2 * * *',
    intervalMs: 900000,
    executeAt: '',
    timeZone: 'Europe/Moscow',
    handlerClass: '',
    targetType: '',
    targetName: '',
    mappingLevel: 'INFO',
    owner: '',
    parameterSchemaId: '',
    projectId: '',
    parameters: '{\n  "query": "Проанализируй ночные падения регрессионных тестов",\n  "modelName": "qwen2.5:14b"\n}',
    executionMode: 'AGENT',
    deterministicHandlerClass: '',
    deterministicParameters: '{}',
    gateHandlerClass: '',
    gateParameters: '{}',
    maxRetries: 3,
    timeoutMs: 300000,
    enabled: true,
};

const activateSegmentWithKeyboard = (
    event: React.KeyboardEvent<HTMLButtonElement>,
    activate: () => void
) => {
    if (event.key !== 'Enter' && event.key !== ' ') {
        return;
    }
    event.preventDefault();
    activate();
};

const triggerLabels: Record<JobTriggerType, string> = {
    CRON: 'Расписание',
    INTERVAL: 'Интервал',
    ONE_TIME: 'Один раз',
    EVENT: 'Событие',
};

const targetTypeLabels: Record<ScheduleTargetType, string> = {
    AGENT: 'Агент',
    PIPELINE: 'Пайплайн',
    TMS: 'TMS',
    KNOWLEDGE: 'База знаний',
    MAINTENANCE: 'Обслуживание',
    INTEGRATION: 'Интеграция',
};

const mappingLevelLabels: Record<ScheduleMappingLevel, string> = {
    INFO: 'Информация',
    WARN: 'Предупреждение',
    ERROR: 'Ошибка',
};

const executionModeLabels: Record<ScheduledExecutionMode, string> = {
    AGENT: 'AGENT',
    NO_AGENT: 'NO_AGENT',
    GATED_AGENT: 'GATED_AGENT',
};

const errorTextByCode: Record<string, string> = {
    required: 'Поле обязательно',
    invalid_cron: 'Недопустимое cron-выражение',
    invalid_interval: 'Интервал должен быть больше 0',
    interval_too_small: 'Минимальный интервал: 1000 мс',
    date_in_past: 'Дата запуска должна быть в будущем',
    invalid_datetime: 'Некорректная дата и время',
    invalid_timezone: 'Неизвестный часовой пояс',
    invalid_handler: 'Обработчик не найден или не поддерживается',
    invalid_json: 'Некорректный JSON',
    invalid_retries: 'Количество попыток не может быть отрицательным',
    invalid_timeout: 'Таймаут должен быть больше 0',
    invalid_uuid: 'ID проекта должен быть корректным UUID',
    project_not_found: 'Проект не найден',
    pipeline_not_found: 'Пайплайн не найден',
    preview_failed: 'Не удалось построить предпросмотр',
    preview_in_past: 'Предпросмотр должен содержать только будущие запуски',
    invalid_type: 'Некорректный тип параметра',
    below_min: 'Значение параметра меньше минимума',
    above_max: 'Значение параметра больше максимума',
    not_allowed: 'Недопустимое значение параметра',
    invalid_json_object: 'JSON должен быть объектом',
    handler_not_registered: 'Обработчик не зарегистрирован',
    invalid_handler_type: 'Обработчик должен возвращать результат',
    self_reference: 'Нельзя делегировать задачу этому же обработчику',
    conflicting_execution_mode: 'Конфликт режима выполнения',
    conflicting_handler: 'Конфликт обработчиков',
};

const warningText = (warning: ScheduleWarning) => {
    switch (warning.code) {
        case 'high_retry_count':
            return 'Большое количество повторов может увеличить длительность выполнения';
        case 'high_timeout':
            return 'Большой таймаут может надолго занять ресурсы планировщика';
        case 'high_batch_size':
            return 'Большой размер пакета может создать повышенную нагрузку';
        case 'frequent_schedule':
            return 'Частое расписание может создать нагрузку на планировщик';
        case 'external_source':
            return warning.message.replace('Task depends on an external source', 'Задача зависит от внешнего источника');
        case 'overlap_risk':
            return 'Оценочная длительность может превысить интервал между запусками';
        case 'peak_window_load':
            return 'Запуск может совпасть с ночным окном пакетной нагрузки';
        case 'unknown_parameter':
            return warning.message.replace(
                'Parameter is not declared by the selected handler schema',
                'Параметр не описан в схеме выбранного обработчика'
            );
        case 'llm_skipped':
            return 'NO_AGENT выполнит задачу без вызова LLM';
        case 'gated_agent':
            return 'GATED_AGENT вызовет LLM только при wakeAgent=true';
        case 'scheduled_agent_llm_cost':
            return 'AGENT может вызывать LLM на каждом тике расписания';
        case 'scheduled_gated_agent_llm_ceiling':
            return 'GATED_AGENT ограничивает фактические вызовы LLM решением gate';
        default:
            return warning.message;
    }
};

const formatDateTime = (value: string | null | undefined) => {
    if (!value) return '-';
    return new Date(value).toLocaleString('ru-RU');
};

const formatDuration = (value: number | null | undefined) => {
    if (!value) return '-';
    if (value < 1000) return `${value} мс`;
    const seconds = Math.round(value / 1000);
    if (seconds < 60) return `${seconds} сек`;
    const minutes = Math.floor(seconds / 60);
    const restSeconds = seconds % 60;
    return restSeconds ? `${minutes} мин ${restSeconds} сек` : `${minutes} мин`;
};

const getFieldError = (errors: FieldValidationError[], field: string) => {
    const error = errors.find(item => item.field === field);
    if (!error) return null;
    return errorTextByCode[error.code] || error.message;
};

export const CreateJobModal: React.FC<CreateJobModalProps> = ({ isOpen, onClose, onSuccess, title = 'Создание задачи расписания' }) => {
    const queryClient = useQueryClient();
    const [formData, setFormData] = useState<FormData>(initialFormData);
    const [preview, setPreview] = useState<SchedulePreviewResponse | null>(null);
    const [isPreviewLoading, setIsPreviewLoading] = useState(false);
    const [previewError, setPreviewError] = useState<string | null>(null);
    const [isSubmitting, setIsSubmitting] = useState(false);
    const [submitMode, setSubmitMode] = useState<'save' | 'saveAndRun'>('save');

    const request = useMemo<CreateScheduledJobRequest>(() => ({
        name: formData.name,
        description: formData.description,
        triggerType: formData.triggerType,
        cronExpression: formData.triggerType === 'CRON' ? formData.cronExpression : null,
        intervalMs: formData.triggerType === 'INTERVAL' ? formData.intervalMs : null,
        executeAt: formData.triggerType === 'ONE_TIME' && formData.executeAt
            ? new Date(formData.executeAt).toISOString()
            : null,
        timeZone: formData.timeZone,
        handlerClass: formData.handlerClass,
        projectId: formData.projectId || null,
        pipelineName: formData.targetType === 'PIPELINE' && formData.targetName ? formData.targetName : null,
        targetType: formData.targetType || null,
        targetName: formData.targetName || null,
        mappingLevel: formData.mappingLevel || null,
        owner: formData.owner || null,
        parameterSchemaId: formData.parameterSchemaId || null,
        parameters: formData.parameters || null,
        executionMode: formData.executionMode,
        deterministicHandlerClass: formData.executionMode === 'NO_AGENT' ? formData.deterministicHandlerClass || null : null,
        deterministicParameters: formData.executionMode === 'NO_AGENT' ? formData.deterministicParameters || null : null,
        gateHandlerClass: formData.executionMode === 'GATED_AGENT' ? formData.gateHandlerClass || null : null,
        gateParameters: formData.executionMode === 'GATED_AGENT' ? formData.gateParameters || null : null,
        maxRetries: formData.maxRetries,
        timeoutMs: formData.timeoutMs,
        enabled: formData.enabled,
    }), [formData]);

    const refreshPreview = async (draft: CreateScheduledJobRequest = request) => {
        setIsPreviewLoading(true);
        setPreviewError(null);
        try {
            const response = await api.previewJob(draft, 5);
            setPreview(response);
        } catch (error: unknown) {
            const message = error instanceof Error ? error.message : 'Не удалось обновить предпросмотр';
            setPreviewError(message);
        } finally {
            setIsPreviewLoading(false);
        }
    };

    useEffect(() => {
        if (!isOpen) return;
        const timeoutId = window.setTimeout(() => {
            void refreshPreview(request);
        }, 350);
        return () => window.clearTimeout(timeoutId);
    }, [isOpen, request]);

    useEffect(() => {
        if (!isOpen) {
            setPreview(null);
            setPreviewError(null);
            setIsPreviewLoading(false);
            setIsSubmitting(false);
            setFormData(initialFormData);
        }
    }, [isOpen]);

    const errors = preview?.errors ?? [];
    const isValid = preview?.valid === true;

    const submitModeFromEvent = (event: React.FormEvent<HTMLFormElement>) => {
        const submitter = (event.nativeEvent as SubmitEvent).submitter as HTMLElement | null;
        const value = submitter?.getAttribute('data-submit-mode');
        return value === 'saveAndRun' ? 'saveAndRun' : 'save';
    };

    const handleSubmit = async (e: React.FormEvent<HTMLFormElement>) => {
        e.preventDefault();
        const requestedSubmitMode = submitModeFromEvent(e);
        setSubmitMode(requestedSubmitMode);
        setIsSubmitting(true);

        try {
            const response = await api.previewJob(request, 5);
            setPreview(response);
            if (!response.valid) {
                toast.error('Проверьте ошибки в расписании');
                return;
            }

            const createdJob = await api.createJob(request);
            if (requestedSubmitMode === 'saveAndRun') {
                await api.executeJob(createdJob.id);
            }
            await queryClient.invalidateQueries({ queryKey: ['scheduleJobs'] });
            await queryClient.invalidateQueries({ queryKey: ['scheduleStats'] });
            await queryClient.invalidateQueries({ queryKey: ['scheduleMappings'] });
            toast.success(requestedSubmitMode === 'saveAndRun' ? 'Задача создана и запущена' : 'Задача создана');
            onSuccess();
            onClose();
        } catch (error: unknown) {
            const apiError = error as { responseBody?: SchedulePreviewResponse; message?: string };
            if (apiError.responseBody?.errors) {
                setPreview(apiError.responseBody);
                toast.error('Проверьте ошибки в расписании');
            } else {
                toast.error(`Ошибка: ${apiError.message || 'Не удалось создать задачу'}`);
            }
        } finally {
            setIsSubmitting(false);
        }
    };

    const updateTrigger = (triggerType: JobTriggerType) => {
        setFormData({ ...formData, triggerType });
    };

    const renderFieldError = (field: string) => {
        const message = getFieldError(errors, field);
        if (!message) return null;
        return <div className={styles.fieldError}>{message}</div>;
    };

    const renderTriggerField = () => {
        if (formData.triggerType === 'CRON') {
            return (
                <FormField label="Выражение расписания">
                    <input
                        type="text"
                        className={`${styles.input} ${getFieldError(errors, 'cronExpression') ? styles.invalid : ''}`}
                        value={formData.cronExpression}
                        onChange={(e) => setFormData({ ...formData, cronExpression: e.target.value })}
                        placeholder="0 2 * * *"
                    />
                    <div className={styles.helpText}>Поддерживаются 5- и 6-польные выражения.</div>
                    {renderFieldError('cronExpression')}
                </FormField>
            );
        }

        if (formData.triggerType === 'INTERVAL') {
            return (
                <FormField label="Интервал, мс">
                    <input
                        type="number"
                        className={`${styles.input} ${getFieldError(errors, 'intervalMs') ? styles.invalid : ''}`}
                        value={formData.intervalMs ?? ''}
                        onChange={(e) => setFormData({ ...formData, intervalMs: parseInt(e.target.value, 10) || null })}
                        min={1000}
                    />
                    {renderFieldError('intervalMs')}
                </FormField>
            );
        }

        if (formData.triggerType === 'EVENT') {
            return (
                <FormField label="Событие">
                    <input
                        type="text"
                        className={styles.input}
                        value="Запуск по внешнему событию"
                        disabled
                    />
                    <div className={styles.helpText}>Событийные задачи не имеют прогнозируемых будущих запусков.</div>
                </FormField>
            );
        }

        return (
            <FormField label="Дата и время запуска">
                <input
                    type="datetime-local"
                    className={`${styles.input} ${getFieldError(errors, 'executeAt') ? styles.invalid : ''}`}
                    value={formData.executeAt}
                    onChange={(e) => setFormData({ ...formData, executeAt: e.target.value })}
                />
                {renderFieldError('executeAt')}
            </FormField>
        );
    };

    const footer = (
        <>
            <Button variant="secondary" onClick={onClose} disabled={isSubmitting}>
                Отмена
            </Button>
            <Button
                variant="primary"
                type="submit"
                form="create-job-form"
                data-submit-mode="save"
                onClick={() => setSubmitMode('save')}
                disabled={isSubmitting || isPreviewLoading || !isValid}
            >
                {isSubmitting ? 'Сохранение...' : 'Сохранить'}
            </Button>
            <Button
                variant="primary"
                type="submit"
                form="create-job-form"
                data-submit-mode="saveAndRun"
                onClick={() => setSubmitMode('saveAndRun')}
                disabled={isSubmitting || isPreviewLoading || !isValid}
            >
                Сохранить и запустить
            </Button>
        </>
    );

    return (
        <Modal
            isOpen={isOpen}
            onClose={onClose}
            title={title}
            footer={footer}
            maxWidth="1120px"
            noPadding
        >
            <form id="create-job-form" onSubmit={handleSubmit} className={styles.formShell}>
                <div className={styles.formColumn}>
                    <section className={styles.section}>
                        <div className={styles.sectionHeader}>
                            <span className={styles.step}>1</span>
                            <h3>Основные данные</h3>
                        </div>
                        <FormField label="Название">
                            <input
                                type="text"
                                className={`${styles.input} ${getFieldError(errors, 'name') ? styles.invalid : ''}`}
                                value={formData.name}
                                onChange={(e) => setFormData({ ...formData, name: e.target.value })}
                            />
                            {renderFieldError('name')}
                        </FormField>

                        <FormField label="Описание">
                            <textarea
                                className={styles.textarea}
                                value={formData.description}
                                onChange={(e) => setFormData({ ...formData, description: e.target.value })}
                                rows={3}
                            />
                        </FormField>
                    </section>

                    <section className={styles.section}>
                        <div className={styles.sectionHeader}>
                            <span className={styles.step}>2</span>
                            <h3>Триггер</h3>
                        </div>
                        <div className={styles.segmented} role="group" aria-label="Тип триггера">
                            {(Object.keys(triggerLabels) as JobTriggerType[]).map(type => (
                                <button
                                    key={type}
                                    type="button"
                                    className={`${styles.segmentButton} ${formData.triggerType === type ? styles.active : ''}`}
                                    onClick={() => updateTrigger(type)}
                                    onKeyDown={(event) => activateSegmentWithKeyboard(event, () => updateTrigger(type))}
                                >
                                    {triggerLabels[type]}
                                </button>
                            ))}
                        </div>
                        {renderTriggerField()}
                        <FormField label="Часовой пояс">
                            <input
                                type="text"
                                className={`${styles.input} ${getFieldError(errors, 'timeZone') ? styles.invalid : ''}`}
                                value={formData.timeZone}
                                onChange={(e) => setFormData({ ...formData, timeZone: e.target.value })}
                                placeholder="Europe/Moscow"
                            />
                            {renderFieldError('timeZone')}
                        </FormField>
                    </section>

                    <section className={styles.section}>
                        <div className={styles.sectionHeader}>
                            <span className={styles.step}>3</span>
                            <h3>Исполнитель</h3>
                        </div>
                        <FormField label="Класс обработчика">
                            <input
                                type="text"
                                className={`${styles.input} ${getFieldError(errors, 'handlerClass') ? styles.invalid : ''}`}
                                value={formData.handlerClass}
                                onChange={(e) => setFormData({ ...formData, handlerClass: e.target.value })}
                                placeholder="com.svedentsov.qa.schedule.handlers.MyJobHandler"
                            />
                            {renderFieldError('handlerClass')}
                        </FormField>
                        <FormField label="Режим выполнения">
                            <div className={styles.segmented} role="group" aria-label="Режим выполнения">
                                {(Object.keys(executionModeLabels) as ScheduledExecutionMode[]).map(mode => (
                                    <button
                                        key={mode}
                                        type="button"
                                        className={`${styles.segmentButton} ${formData.executionMode === mode ? styles.active : ''}`}
                                        onClick={() => setFormData({ ...formData, executionMode: mode })}
                                        onKeyDown={(event) => activateSegmentWithKeyboard(event, () => setFormData({ ...formData, executionMode: mode }))}
                                    >
                                        {executionModeLabels[mode]}
                                    </button>
                                ))}
                            </div>
                            {renderFieldError('parameters.executionMode')}
                        </FormField>
                        {formData.executionMode === 'NO_AGENT' && (
                            <>
                                <FormField label="Детерминированный обработчик">
                                    <input
                                        type="text"
                                        className={`${styles.input} ${getFieldError(errors, 'deterministicHandlerClass') || getFieldError(errors, 'parameters.deterministicHandlerClass') ? styles.invalid : ''}`}
                                        value={formData.deterministicHandlerClass}
                                        onChange={(e) => setFormData({ ...formData, deterministicHandlerClass: e.target.value })}
                                        placeholder="com.example.DeterministicHandler"
                                    />
                                    {renderFieldError('deterministicHandlerClass') || renderFieldError('parameters.deterministicHandlerClass')}
                                </FormField>
                                <FormField label="Параметры NO_AGENT JSON">
                                    <textarea
                                        className={`${styles.textarea} ${styles.codeArea} ${getFieldError(errors, 'deterministicParameters') ? styles.invalid : ''}`}
                                        value={formData.deterministicParameters}
                                        onChange={(e) => setFormData({ ...formData, deterministicParameters: e.target.value })}
                                        rows={4}
                                    />
                                    {renderFieldError('deterministicParameters')}
                                </FormField>
                            </>
                        )}
                        {formData.executionMode === 'GATED_AGENT' && (
                            <>
                                <FormField label="Gate обработчик">
                                    <input
                                        type="text"
                                        className={`${styles.input} ${getFieldError(errors, 'gateHandlerClass') || getFieldError(errors, 'parameters.gateHandlerClass') ? styles.invalid : ''}`}
                                        value={formData.gateHandlerClass}
                                        onChange={(e) => setFormData({ ...formData, gateHandlerClass: e.target.value })}
                                        placeholder="com.example.GateHandler"
                                    />
                                    {renderFieldError('gateHandlerClass') || renderFieldError('parameters.gateHandlerClass')}
                                </FormField>
                                <FormField label="Параметры gate JSON">
                                    <textarea
                                        className={`${styles.textarea} ${styles.codeArea} ${getFieldError(errors, 'gateParameters') ? styles.invalid : ''}`}
                                        value={formData.gateParameters}
                                        onChange={(e) => setFormData({ ...formData, gateParameters: e.target.value })}
                                        rows={4}
                                    />
                                    {renderFieldError('gateParameters')}
                                </FormField>
                            </>
                        )}
                        <FormFieldsGrid>
                            <FormField label="Тип цели">
                                <select
                                    className={styles.select}
                                    value={formData.targetType}
                                    onChange={(e) => setFormData({ ...formData, targetType: e.target.value as ScheduleTargetType | '' })}
                                >
                                    <option value="">Только обработчик</option>
                                    {(Object.keys(targetTypeLabels) as ScheduleTargetType[]).map(type => (
                                        <option key={type} value={type}>{targetTypeLabels[type]}</option>
                                    ))}
                                </select>
                            </FormField>
                            <FormField label="Уровень">
                                <select
                                    className={styles.select}
                                    value={formData.mappingLevel}
                                    onChange={(e) => setFormData({ ...formData, mappingLevel: e.target.value as ScheduleMappingLevel })}
                                >
                                    <option value="INFO">{mappingLevelLabels.INFO}</option>
                                    <option value="WARN">{mappingLevelLabels.WARN}</option>
                                    <option value="ERROR">{mappingLevelLabels.ERROR}</option>
                                </select>
                            </FormField>
                        </FormFieldsGrid>
                        <FormField label="Имя агента или пайплайна">
                            <input
                                type="text"
                                className={styles.input}
                                value={formData.targetName}
                                onChange={(e) => setFormData({ ...formData, targetName: e.target.value })}
                                placeholder="test-metrics-collector"
                            />
                        </FormField>
                        <FormFieldsGrid>
                            <FormField label="ID проекта">
                                <input
                                    type="text"
                                    className={styles.input}
                                    value={formData.projectId}
                                    onChange={(e) => setFormData({ ...formData, projectId: e.target.value })}
                                    placeholder="00000000-0000-0000-0000-000000000000"
                                />
                            </FormField>
                            <FormField label="Владелец">
                                <input
                                    type="text"
                                    className={styles.input}
                                    value={formData.owner}
                                    onChange={(e) => setFormData({ ...formData, owner: e.target.value })}
                                    placeholder="platform-bot"
                                />
                            </FormField>
                        </FormFieldsGrid>
                        <FormField label="ID схемы">
                            <input
                                type="text"
                                className={styles.input}
                                value={formData.parameterSchemaId}
                                onChange={(e) => setFormData({ ...formData, parameterSchemaId: e.target.value })}
                                placeholder="test_metrics_collector_v1"
                            />
                        </FormField>
                    </section>

                    <section className={styles.section}>
                        <div className={styles.sectionHeader}>
                            <span className={styles.step}>4</span>
                            <h3>Параметры</h3>
                        </div>
                        <FormField label="Параметры JSON">
                            <textarea
                                className={`${styles.textarea} ${styles.codeArea} ${getFieldError(errors, 'parameters') ? styles.invalid : ''}`}
                                value={formData.parameters}
                                onChange={(e) => setFormData({ ...formData, parameters: e.target.value })}
                                rows={7}
                            />
                            {renderFieldError('parameters')}
                        </FormField>
                    </section>

                    <section className={styles.section}>
                        <div className={styles.sectionHeader}>
                            <span className={styles.step}>5</span>
                            <h3>Надежность</h3>
                        </div>
                        <FormFieldsGrid>
                            <FormField label="Повторные попытки">
                                <input
                                    type="number"
                                    className={`${styles.input} ${getFieldError(errors, 'maxRetries') ? styles.invalid : ''}`}
                                    value={formData.maxRetries}
                                    onChange={(e) => setFormData({ ...formData, maxRetries: parseInt(e.target.value, 10) || 0 })}
                                    min={0}
                                />
                                {renderFieldError('maxRetries')}
                            </FormField>

                            <FormField label="Таймаут, мс">
                                <input
                                    type="number"
                                    className={`${styles.input} ${getFieldError(errors, 'timeoutMs') ? styles.invalid : ''}`}
                                    value={formData.timeoutMs}
                                    onChange={(e) => setFormData({ ...formData, timeoutMs: parseInt(e.target.value, 10) || 0 })}
                                    min={1}
                                />
                                {renderFieldError('timeoutMs')}
                            </FormField>
                        </FormFieldsGrid>

                        <label className={styles.toggleRow}>
                            <input
                                type="checkbox"
                                checked={formData.enabled}
                                onChange={(e) => setFormData({ ...formData, enabled: e.target.checked })}
                            />
                            <span>Задача активна</span>
                        </label>
                    </section>
                </div>

                <aside className={styles.previewColumn}>
                    <div className={styles.previewHeader}>
                        <h3>Предпросмотр</h3>
                        <button
                            type="button"
                            className={styles.refreshButton}
                            onClick={() => void refreshPreview()}
                            disabled={isPreviewLoading}
                            title="Обновить предпросмотр"
                        >
                            <RefreshCw size={16} className={isPreviewLoading ? styles.spin : ''} />
                        </button>
                    </div>

                    {previewError && (
                        <div className={styles.statusBlock}>
                            <XCircle size={18} />
                            <div>
                                <strong>Предпросмотр недоступен</strong>
                                <span>{previewError}</span>
                            </div>
                        </div>
                    )}

                    <div className={`${styles.statusBlock} ${isValid ? styles.valid : styles.invalidStatus}`}>
                        {isValid ? <CheckCircle2 size={18} /> : <XCircle size={18} />}
                        <div>
                            <strong>{isValid ? 'Расписание валидно' : 'Нужны исправления'}</strong>
                            <span>{preview?.timeZone ? `Часовой пояс: ${preview.timeZone}` : 'Проверка черновика'}</span>
                        </div>
                    </div>

                    <section className={styles.previewSection}>
                        <h4>Следующие 5 запусков</h4>
                        {preview?.nextRuns.length ? (
                            <ol className={styles.runList}>
                                {preview.nextRuns.map(run => (
                                    <li key={`${run.ordinal}-${run.scheduledAt}`}>
                                        <span>{run.ordinal}</span>
                                        <time>{formatDateTime(run.scheduledAt)}</time>
                                    </li>
                                ))}
                            </ol>
                        ) : (
                            <p className={styles.emptyPreview}>Нет доступных запусков</p>
                        )}
                    </section>

                    <section className={styles.previewSection}>
                        <h4>Оценка выполнения</h4>
                        <div className={styles.infoRows}>
                            <div>
                                <span>Оценочная длительность</span>
                                <strong>{formatDuration(preview?.executionEstimate.estimatedDurationMs)}</strong>
                            </div>
                            <div>
                                <span>Таймаут</span>
                                <strong>{formatDuration(preview?.reliability.timeoutMs)}</strong>
                            </div>
                            <div>
                                <span>Повторные попытки</span>
                                <strong>{preview?.reliability.maxRetries ?? formData.maxRetries}</strong>
                            </div>
                            <div>
                                <span>Активна</span>
                                <strong>{formData.enabled ? 'Да' : 'Нет'}</strong>
                            </div>
                        </div>
                    </section>

                    <section className={styles.previewSection}>
                        <h4>Предупреждения и риски</h4>
                        {preview?.warnings.length ? (
                            <div className={styles.warningList}>
                                {preview.warnings.map(warning => (
                                    <div key={`${warning.code}-${warning.message}`} className={styles.warningItem}>
                                        <AlertTriangle size={16} />
                                        <span>{warningText(warning)}</span>
                                    </div>
                                ))}
                            </div>
                        ) : (
                            <p className={styles.emptyPreview}>Предупреждений нет</p>
                        )}
                    </section>

                    {errors.length > 0 && (
                        <section className={styles.previewSection}>
                            <h4>Валидация</h4>
                            <div className={styles.errorList}>
                                {errors.map(error => (
                                    <div key={`${error.field}-${error.code}`} className={styles.errorItem}>
                                        <XCircle size={16} />
                                        <span>{errorTextByCode[error.code] || error.message}</span>
                                    </div>
                                ))}
                            </div>
                        </section>
                    )}

                    {isPreviewLoading && (
                        <div className={styles.loadingOverlay}>
                            <Clock size={16} className={styles.spin} />
                            <span>Обновление предпросмотра</span>
                        </div>
                    )}
                </aside>
            </form>
        </Modal>
    );
};
