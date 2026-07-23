import React, { useEffect, useMemo, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import {
    Button,
    Checkbox,
    Field as FormField,
    Input,
    Radio,
    RadioGroup,
    Select,
    Textarea,
} from '@fluentui/react-components';
import {
    ArrowClockwise20Regular,
    CheckmarkCircle20Regular,
    Clock20Regular,
    DismissCircle20Regular,
    Warning20Regular,
} from '@fluentui/react-icons';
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
import { FormFieldsGrid } from '../../../components';
import { AppDialog } from '../../../components/fluent';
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

    const fieldValidation = (...fields: string[]) => {
        const validationMessage = fields
            .map(field => getFieldError(errors, field))
            .find((message): message is string => Boolean(message));
        return validationMessage
            ? { validationState: 'error' as const, validationMessage }
            : {};
    };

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

    const renderTriggerField = () => {
        if (formData.triggerType === 'CRON') {
            return (
                <FormField
                    label="Выражение расписания"
                    hint="Поддерживаются 5- и 6-польные выражения."
                    {...fieldValidation('cronExpression')}
                >
                    <Input
                        type="text"
                        className={styles.input}
                        value={formData.cronExpression}
                        onChange={(_, data) => setFormData({ ...formData, cronExpression: data.value })}
                        placeholder="0 2 * * *"
                    />
                </FormField>
            );
        }

        if (formData.triggerType === 'INTERVAL') {
            return (
                <FormField label="Интервал, мс" {...fieldValidation('intervalMs')}>
                    <Input
                        type="number"
                        className={styles.input}
                        value={formData.intervalMs == null ? '' : String(formData.intervalMs)}
                        onChange={(_, data) => setFormData({ ...formData, intervalMs: parseInt(data.value, 10) || null })}
                        min={1000}
                    />
                </FormField>
            );
        }

        if (formData.triggerType === 'EVENT') {
            return (
                <FormField label="Событие" hint="Событийные задачи не имеют прогнозируемых будущих запусков.">
                    <Input
                        type="text"
                        className={styles.input}
                        value="Запуск по внешнему событию"
                        disabled
                    />
                </FormField>
            );
        }

        return (
            <FormField label="Дата и время запуска" {...fieldValidation('executeAt')}>
                <Input
                    type="datetime-local"
                    className={styles.input}
                    value={formData.executeAt}
                    onChange={(_, data) => setFormData({ ...formData, executeAt: data.value })}
                />
            </FormField>
        );
    };

    const footer = (
        <>
            <Button appearance="secondary" onClick={onClose} disabled={isSubmitting}>
                Отмена
            </Button>
            <Button
                appearance="primary"
                type="submit"
                form="create-job-form"
                data-submit-mode="save"
                onClick={() => setSubmitMode('save')}
                disabled={isSubmitting || isPreviewLoading}
            >
                {isSubmitting ? 'Сохранение...' : 'Сохранить'}
            </Button>
            <Button
                appearance="primary"
                type="submit"
                form="create-job-form"
                data-submit-mode="saveAndRun"
                onClick={() => setSubmitMode('saveAndRun')}
                disabled={isSubmitting || isPreviewLoading}
            >
                Сохранить и запустить
            </Button>
        </>
    );

    return (
        <AppDialog
            open={isOpen}
            onOpenChange={(open) => { if (!open && !isSubmitting) onClose(); }}
            title={title}
            actions={footer}
            width="1120px"
        >
            <form id="create-job-form" onSubmit={handleSubmit} className={styles.formShell}>
                <div className={styles.formColumn}>
                    <section className={styles.section}>
                        <div className={styles.sectionHeader}>
                            <span className={styles.step}>1</span>
                            <h3>Основные данные</h3>
                        </div>
                        <FormField label="Название" required {...fieldValidation('name')}>
                            <Input
                                type="text"
                                className={styles.input}
                                value={formData.name}
                                onChange={(_, data) => setFormData({ ...formData, name: data.value })}
                            />
                        </FormField>

                        <FormField label="Описание">
                            <Textarea
                                className={styles.textarea}
                                value={formData.description}
                                onChange={(_, data) => setFormData({ ...formData, description: data.value })}
                                rows={3}
                            />
                        </FormField>
                    </section>

                    <section className={styles.section}>
                        <div className={styles.sectionHeader}>
                            <span className={styles.step}>2</span>
                            <h3>Триггер</h3>
                        </div>
                        <RadioGroup
                            className={styles.segmented}
                            layout="horizontal"
                            aria-label="Тип триггера"
                            value={formData.triggerType}
                            onChange={(_, data) => updateTrigger(data.value as JobTriggerType)}
                        >
                            {(Object.keys(triggerLabels) as JobTriggerType[]).map(type => (
                                <Radio
                                    key={type}
                                    value={type}
                                    label={triggerLabels[type]}
                                />
                            ))}
                        </RadioGroup>
                        {renderTriggerField()}
                        <FormField label="Часовой пояс" required {...fieldValidation('timeZone')}>
                            <Input
                                type="text"
                                className={styles.input}
                                value={formData.timeZone}
                                onChange={(_, data) => setFormData({ ...formData, timeZone: data.value })}
                                placeholder="Europe/Moscow"
                            />
                        </FormField>
                    </section>

                    <section className={styles.section}>
                        <div className={styles.sectionHeader}>
                            <span className={styles.step}>3</span>
                            <h3>Исполнитель</h3>
                        </div>
                        <FormField label="Класс обработчика" required {...fieldValidation('handlerClass')}>
                            <Input
                                type="text"
                                className={styles.input}
                                value={formData.handlerClass}
                                onChange={(_, data) => setFormData({ ...formData, handlerClass: data.value })}
                                placeholder="com.svedentsov.qa.schedule.handlers.MyJobHandler"
                            />
                        </FormField>
                        <FormField label="Режим выполнения" {...fieldValidation('parameters.executionMode')}>
                            <RadioGroup
                                className={styles.segmented}
                                layout="horizontal"
                                aria-label="Режим выполнения"
                                value={formData.executionMode}
                                onChange={(_, data) => setFormData({ ...formData, executionMode: data.value as ScheduledExecutionMode })}
                            >
                                {(Object.keys(executionModeLabels) as ScheduledExecutionMode[]).map(mode => (
                                    <Radio
                                        key={mode}
                                        value={mode}
                                        label={executionModeLabels[mode]}
                                    />
                                ))}
                            </RadioGroup>
                        </FormField>
                        {formData.executionMode === 'NO_AGENT' && (
                            <>
                                <FormField
                                    label="Детерминированный обработчик"
                                    required
                                    {...fieldValidation('deterministicHandlerClass', 'parameters.deterministicHandlerClass')}
                                >
                                    <Input
                                        type="text"
                                        className={styles.input}
                                        value={formData.deterministicHandlerClass}
                                        onChange={(_, data) => setFormData({ ...formData, deterministicHandlerClass: data.value })}
                                        placeholder="com.example.DeterministicHandler"
                                    />
                                </FormField>
                                <FormField label="Параметры NO_AGENT JSON" {...fieldValidation('deterministicParameters')}>
                                    <Textarea
                                        className={`${styles.textarea} ${styles.codeArea}`}
                                        value={formData.deterministicParameters}
                                        onChange={(_, data) => setFormData({ ...formData, deterministicParameters: data.value })}
                                        rows={4}
                                    />
                                </FormField>
                            </>
                        )}
                        {formData.executionMode === 'GATED_AGENT' && (
                            <>
                                <FormField
                                    label="Gate обработчик"
                                    required
                                    {...fieldValidation('gateHandlerClass', 'parameters.gateHandlerClass')}
                                >
                                    <Input
                                        type="text"
                                        className={styles.input}
                                        value={formData.gateHandlerClass}
                                        onChange={(_, data) => setFormData({ ...formData, gateHandlerClass: data.value })}
                                        placeholder="com.example.GateHandler"
                                    />
                                </FormField>
                                <FormField label="Параметры gate JSON" {...fieldValidation('gateParameters')}>
                                    <Textarea
                                        className={`${styles.textarea} ${styles.codeArea}`}
                                        value={formData.gateParameters}
                                        onChange={(_, data) => setFormData({ ...formData, gateParameters: data.value })}
                                        rows={4}
                                    />
                                </FormField>
                            </>
                        )}
                        <FormFieldsGrid>
                            <FormField label="Тип цели">
                                <Select
                                    className={styles.select}
                                    value={formData.targetType}
                                    onChange={(_, data) => setFormData({ ...formData, targetType: data.value as ScheduleTargetType | '' })}
                                >
                                    <option value="">Только обработчик</option>
                                    {(Object.keys(targetTypeLabels) as ScheduleTargetType[]).map(type => (
                                        <option key={type} value={type}>{targetTypeLabels[type]}</option>
                                    ))}
                                </Select>
                            </FormField>
                            <FormField label="Уровень">
                                <Select
                                    className={styles.select}
                                    value={formData.mappingLevel}
                                    onChange={(_, data) => setFormData({ ...formData, mappingLevel: data.value as ScheduleMappingLevel })}
                                >
                                    <option value="INFO">{mappingLevelLabels.INFO}</option>
                                    <option value="WARN">{mappingLevelLabels.WARN}</option>
                                    <option value="ERROR">{mappingLevelLabels.ERROR}</option>
                                </Select>
                            </FormField>
                        </FormFieldsGrid>
                        <FormField label="Имя агента или пайплайна">
                            <Input
                                type="text"
                                className={styles.input}
                                value={formData.targetName}
                                onChange={(_, data) => setFormData({ ...formData, targetName: data.value })}
                                placeholder="test-metrics-collector"
                            />
                        </FormField>
                        <FormFieldsGrid>
                            <FormField label="ID проекта" {...fieldValidation('projectId')}>
                                <Input
                                    type="text"
                                    className={styles.input}
                                    value={formData.projectId}
                                    onChange={(_, data) => setFormData({ ...formData, projectId: data.value })}
                                    placeholder="00000000-0000-0000-0000-000000000000"
                                />
                            </FormField>
                            <FormField label="Владелец">
                                <Input
                                    type="text"
                                    className={styles.input}
                                    value={formData.owner}
                                    onChange={(_, data) => setFormData({ ...formData, owner: data.value })}
                                    placeholder="platform-bot"
                                />
                            </FormField>
                        </FormFieldsGrid>
                        <FormField label="ID схемы">
                            <Input
                                type="text"
                                className={styles.input}
                                value={formData.parameterSchemaId}
                                onChange={(_, data) => setFormData({ ...formData, parameterSchemaId: data.value })}
                                placeholder="test_metrics_collector_v1"
                            />
                        </FormField>
                    </section>

                    <section className={styles.section}>
                        <div className={styles.sectionHeader}>
                            <span className={styles.step}>4</span>
                            <h3>Параметры</h3>
                        </div>
                        <FormField label="Параметры JSON" {...fieldValidation('parameters')}>
                            <Textarea
                                className={`${styles.textarea} ${styles.codeArea}`}
                                value={formData.parameters}
                                onChange={(_, data) => setFormData({ ...formData, parameters: data.value })}
                                rows={7}
                            />
                        </FormField>
                    </section>

                    <section className={styles.section}>
                        <div className={styles.sectionHeader}>
                            <span className={styles.step}>5</span>
                            <h3>Надежность</h3>
                        </div>
                        <FormFieldsGrid>
                            <FormField label="Повторные попытки" {...fieldValidation('maxRetries')}>
                                <Input
                                    type="number"
                                    className={styles.input}
                                    value={String(formData.maxRetries)}
                                    onChange={(_, data) => setFormData({ ...formData, maxRetries: parseInt(data.value, 10) || 0 })}
                                    min={0}
                                />
                            </FormField>

                            <FormField label="Таймаут, мс" {...fieldValidation('timeoutMs')}>
                                <Input
                                    type="number"
                                    className={styles.input}
                                    value={String(formData.timeoutMs)}
                                    onChange={(_, data) => setFormData({ ...formData, timeoutMs: parseInt(data.value, 10) || 0 })}
                                    min={1}
                                />
                            </FormField>
                        </FormFieldsGrid>

                        <Checkbox
                            className={styles.toggleRow}
                            checked={formData.enabled}
                            label="Задача активна"
                            onChange={(_, data) => setFormData({ ...formData, enabled: data.checked === true })}
                        />
                    </section>
                </div>

                <aside className={styles.previewColumn}>
                    <div className={styles.previewHeader}>
                        <h3>Предпросмотр</h3>
                        <Button
                            appearance="subtle"
                            className={styles.refreshButton}
                            icon={<ArrowClockwise20Regular className={isPreviewLoading ? styles.spin : ''} />}
                            onClick={() => void refreshPreview()}
                            disabled={isPreviewLoading}
                            aria-label="Обновить предпросмотр"
                        >
                        </Button>
                    </div>

                    {previewError && (
                        <div className={styles.statusBlock}>
                            <DismissCircle20Regular />
                            <div>
                                <strong>Предпросмотр недоступен</strong>
                                <span>{previewError}</span>
                            </div>
                        </div>
                    )}

                    <div className={`${styles.statusBlock} ${isValid ? styles.valid : styles.invalidStatus}`}>
                        {isValid ? <CheckmarkCircle20Regular /> : <DismissCircle20Regular />}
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
                                        <Warning20Regular />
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
                                        <DismissCircle20Regular />
                                        <span>{errorTextByCode[error.code] || error.message}</span>
                                    </div>
                                ))}
                            </div>
                        </section>
                    )}

                    {isPreviewLoading && (
                        <div className={styles.loadingOverlay}>
                            <Clock20Regular className={styles.spin} />
                            <span>Обновление предпросмотра</span>
                        </div>
                    )}
                </aside>
            </form>
        </AppDialog>
    );
};
