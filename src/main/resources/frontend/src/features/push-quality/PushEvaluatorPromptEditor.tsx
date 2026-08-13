import {
    Button,
    Field,
    Input,
    MessageBar,
    MessageBarBody,
    Select,
    Spinner,
    Text,
    Textarea,
} from '@fluentui/react-components';
import {Save20Regular} from '@fluentui/react-icons';
import {useQuery, useQueryClient} from '@tanstack/react-query';
import React, {useEffect, useLayoutEffect, useMemo, useRef, useState} from 'react';
import {
    createPushEvaluatorIdempotencyKey,
    createInitialPushEvaluatorPromptVersion,
    createPushEvaluatorPromptVersion,
    getPushEvaluatorPromptVersion,
    listPushEvaluatorPromptVersions,
    movePushEvaluatorPromptVersionLabel,
    type PushEvaluatorDetailV1,
    type PushEvaluatorPromptVersionV1,
} from './pushEvaluatorApi';
import type {
    PushEvaluatorPromptModelBindingV1,
    PushEvaluatorPromptModelConfigurationV1,
    PushEvaluatorInputVariableV1,
    PushEvaluatorRuntimeConfigurationV1,
} from './pushQualityAuditApiContract.generated';
import {
    listPushProjectDictionaryVersions,
    type PushProjectDictionaryType,
} from './pushProfileApi';
import {pushProfileKeys} from './pushProfileQueryKeys';
import {pushErrorText} from './pushQualityLabels';
import {pushIdentityQuery, pushQualityKeys} from './pushQualityQueryKeys';
import styles from './PushEvaluatorLibraryWorkspace.module.css';

interface PushEvaluatorPromptEditorProps {
    projectId: string;
    detail: PushEvaluatorDetailV1;
    editing: boolean;
    canEditPrompt: boolean;
    historicalDefinition: boolean;
    onDirtyChange: (dirty: boolean) => void;
}

const emptyPrompt = '';

const projectDictionaryTypes: PushProjectDictionaryType[] = [
    'COUNTRY_POLICY',
    'HOLIDAY_POLICY',
    'LEGAL_REFERENCE',
    'EMOJI_COMPATIBILITY_POLICY',
    'PRODUCT_CATALOG',
    'EDITORIAL_LEXICON',
    'PAIN_WORD_LIST',
    'BRAND_DICTIONARY',
    'WORD_REPLACEMENTS',
    'EXCEPTIONS',
    'EMOJI_ALLOWLIST',
];

const projectDictionaryLabels: Record<PushProjectDictionaryType, string> = {
    COUNTRY_POLICY: 'Политика стран',
    HOLIDAY_POLICY: 'Политика праздников',
    LEGAL_REFERENCE: 'Юридические справки',
    EMOJI_COMPATIBILITY_POLICY: 'Совместимые emoji',
    PRODUCT_CATALOG: 'Каталог продуктов',
    EDITORIAL_LEXICON: 'Редакционный лексикон',
    PAIN_WORD_LIST: 'Болевые слова',
    BRAND_DICTIONARY: 'Словарь бренда',
    WORD_REPLACEMENTS: 'Замены слов',
    EXCEPTIONS: 'Исключения',
    EMOJI_ALLOWLIST: 'Разрешённые эмодзи',
};

interface ProjectReferenceFieldsProps {
    projectId: string;
    input: PushEvaluatorInputVariableV1;
    index: number;
    editable: boolean;
    saving: boolean;
    onChange: (input: PushEvaluatorInputVariableV1) => void;
}

const ProjectReferenceFields: React.FC<ProjectReferenceFieldsProps> = ({
                                                                           projectId,
                                                                           input,
                                                                           index,
                                                                           editable,
                                                                           saving,
                                                                           onChange,
                                                                       }) => {
    const selectedType = input.referenceType as PushProjectDictionaryType | undefined;
    const versions = useQuery({
        queryKey: pushProfileKeys.dictionaryVersions(
            projectId,
            selectedType ?? 'EDITORIAL_LEXICON',
        ),
        queryFn: () => listPushProjectDictionaryVersions(projectId, selectedType!),
        enabled: Boolean(projectId && selectedType),
        ...pushIdentityQuery,
    });
    const publishedVersions = (versions.data ?? []).filter(
        version => version.status === 'PUBLISHED',
    );

    return (
        <>
            <Field label="Тип справочника">
                <Select
                    aria-label={`Тип справочника входной переменной ${index + 1}`}
                    value={selectedType ?? ''}
                    disabled={!editable || saving}
                    onChange={event => onChange({
                        ...input,
                        referenceType: event.target.value
                            ? event.target.value as PushProjectDictionaryType
                            : undefined,
                        referenceVersionId: undefined,
                    })}
                >
                    <option value="">Выберите тип</option>
                    {projectDictionaryTypes.map(type => (
                        <option key={type} value={type}>{projectDictionaryLabels[type]}</option>
                    ))}
                </Select>
            </Field>
            <Field label="Опубликованная версия">
                <Select
                    aria-label={`Версия справочника входной переменной ${index + 1}`}
                    value={input.referenceVersionId ?? ''}
                    disabled={!editable || saving || !selectedType || versions.isLoading}
                    onChange={event => onChange({
                        ...input,
                        referenceVersionId: event.target.value || undefined,
                    })}
                >
                    <option value="">
                        {versions.isLoading ? 'Загрузка…' : 'Выберите точную версию'}
                    </option>
                    {publishedVersions.map(version => (
                        <option key={version.id} value={version.id}>
                            {`Версия ${version.version} · ${version.id}`}
                        </option>
                    ))}
                </Select>
            </Field>
        </>
    );
};

const defaultBinding: PushEvaluatorPromptModelBindingV1 = {
    mode: 'PROJECT_DEFAULT',
    modelRef: null,
    bindingVersion: 'unresolved',
};

const defaultModelConfiguration: PushEvaluatorPromptModelConfigurationV1 = {
    temperature: 0,
    maxOutputTokens: 4_096,
};

const defaultNumericScoreScale = {
    scaleVersion: 'push-evaluator-score-scale-v2' as const,
    direction: 'HIGHER_IS_BETTER' as const,
    mode: 'CONTINUOUS' as const,
    allowedValues: [],
    anchors: [
        {value: 0, label: 'Не соответствует', description: 'Критерий явно не выполнен.'},
        {value: 0.25, label: 'Скорее не соответствует', description: 'Есть существенные отклонения от критерия.'},
        {value: 0.5, label: 'Частично соответствует', description: 'Требование выполнено только частично.'},
        {value: 0.75, label: 'В основном соответствует', description: 'Критерий выполнен с небольшими отклонениями.'},
        {value: 1, label: 'Полностью соответствует', description: 'Критерий выполнен полностью.'},
    ],
};

const binaryAnchors = [
    {value: 0, label: 'Не соответствует', description: 'Критерий не выполнен.'},
    {value: 1, label: 'Соответствует', description: 'Критерий выполнен.'},
];

const numericScaleInvalid = (
    scale: PushEvaluatorRuntimeConfigurationV1['output']['scoreScale'],
) => {
    if (!scale || scale.anchors.length < 2
        || scale.anchors[0].value !== 0
        || scale.anchors.at(-1)?.value !== 1
        || scale.anchors.some((anchor, index, anchors) => anchor.value < 0
            || anchor.value > 1
            || (index > 0 && anchors[index - 1].value >= anchor.value)
            || !anchor.label.trim() || !anchor.description.trim())) return true;
    if (scale.scaleVersion === 'push-evaluator-score-scale-v1') {
        return !scale.allowedValues
            || scale.allowedValues.length !== scale.anchors.length
            || scale.allowedValues.some(
                (value, index) => value !== scale.anchors[index].value,
            );
    }
    if (scale.mode === 'BINARY') {
        return scale.anchors.length !== 2
            || (scale.allowedValues?.length ?? 0) !== 2
            || scale.allowedValues?.[0] !== 0
            || scale.allowedValues?.[1] !== 1;
    }
    return scale.mode !== 'CONTINUOUS'
        || (scale.allowedValues?.length ?? 0) !== 0
        || scale.anchors.length < 3;
};

const defaultRuntimeConfiguration: PushEvaluatorRuntimeConfigurationV1 = {
    configurationVersion: 'push-configurable-evaluator-runtime-v2',
    mechanism: 'LLM',
    inputs: [
        {name: 'title', source: 'TITLE', required: true},
        {name: 'description', source: 'DESCRIPTION', required: true},
        {name: 'locale', source: 'LOCALE', required: true},
        {name: 'campaign_type', source: 'CAMPAIGN_TYPE', required: false},
    ],
    output: {
        schemaVersion: 'configurable-evaluator-score-v2',
        evidenceRequired: true,
        scoreScale: defaultNumericScoreScale,
    },
    failureAction: 'MARK_FAILED',
};

const promptError = (error: unknown): string => pushErrorText(
    error,
    'Не удалось выполнить операцию с промптом проверки',
);

const formatDate = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
    dateStyle: 'short',
    timeStyle: 'short',
}).format(new Date(value));

export const PushEvaluatorPromptEditor: React.FC<PushEvaluatorPromptEditorProps> = ({
                                                                                        projectId,
                                                                                        detail,
                                                                                        editing,
                                                                                        canEditPrompt,
                                                                                        historicalDefinition,
                                                                                        onDirtyChange,
                                                                                    }) => {
    const queryClient = useQueryClient();
    const evaluatorCode = detail.summary.evaluatorCode;
    const semantic = detail.implementation.mechanisms.some(
        mechanism => mechanism === 'SEMANTIC' || mechanism === 'HYBRID',
    );
    const [selectedVersionId, setSelectedVersionId] = useState('');
    const [promptTemplate, setPromptTemplate] = useState(emptyPrompt);
    const promptTextareaRef = useRef<HTMLTextAreaElement>(null);
    const [modelBinding, setModelBinding] = useState<PushEvaluatorPromptModelBindingV1>(
        defaultBinding,
    );
    const [modelConfiguration, setModelConfiguration] = useState<
        PushEvaluatorPromptModelConfigurationV1
    >(defaultModelConfiguration);
    const [runtimeConfiguration, setRuntimeConfiguration] = useState<
        PushEvaluatorRuntimeConfigurationV1
    >(defaultRuntimeConfiguration);
    const [dirty, setDirty] = useState(false);
    const [saving, setSaving] = useState(false);
    const [movingProduction, setMovingProduction] = useState(false);
    const [notice, setNotice] = useState<string | null>(null);
    const [error, setError] = useState<string | null>(null);

    const history = useQuery({
        queryKey: pushQualityKeys.evaluatorPromptVersions(projectId, evaluatorCode),
        queryFn: () => listPushEvaluatorPromptVersions(projectId, evaluatorCode),
        enabled: Boolean(projectId && evaluatorCode && semantic),
        ...pushIdentityQuery,
    });
    const versions = history.data?.resource.versions ?? [];
    const currentVersion = versions.find(version => version.current);
    const selectedVersion = versions.find(
        version => version.evaluatorVersionId === selectedVersionId,
    );

    useEffect(() => {
        setSelectedVersionId('');
        setPromptTemplate(emptyPrompt);
        setModelBinding(defaultBinding);
        setModelConfiguration(defaultModelConfiguration);
        setRuntimeConfiguration(defaultRuntimeConfiguration);
        setDirty(false);
        setNotice(null);
        setError(null);
        setMovingProduction(false);
    }, [evaluatorCode, projectId]);

    useEffect(() => {
        if (!currentVersion || dirty) return;
        if (!selectedVersionId || !versions.some(
            version => version.evaluatorVersionId === selectedVersionId,
        )) {
            setSelectedVersionId(currentVersion.evaluatorVersionId);
        }
    }, [currentVersion, dirty, selectedVersionId, versions]);

    const prompt = useQuery({
        queryKey: pushQualityKeys.evaluatorPromptVersion(
            projectId,
            evaluatorCode,
            selectedVersionId,
        ),
        queryFn: () => getPushEvaluatorPromptVersion(
            projectId,
            evaluatorCode,
            selectedVersionId,
        ),
        enabled: Boolean(
            projectId && evaluatorCode && selectedVersionId && semantic && canEditPrompt,
        ),
        ...pushIdentityQuery,
    });

    const currentPrompt = useQuery({
        queryKey: pushQualityKeys.evaluatorPromptVersion(
            projectId,
            evaluatorCode,
            currentVersion?.evaluatorVersionId ?? '',
        ),
        queryFn: () => getPushEvaluatorPromptVersion(
            projectId,
            evaluatorCode,
            currentVersion!.evaluatorVersionId,
        ),
        enabled: Boolean(
            canEditPrompt
            && currentVersion
            && selectedVersionId
            && selectedVersionId !== currentVersion.evaluatorVersionId,
        ),
        ...pushIdentityQuery,
    });

    useEffect(() => {
        if (!prompt.data || dirty) return;
        setPromptTemplate(prompt.data.resource.promptTemplate);
        setModelBinding(prompt.data.resource.modelBinding);
        setModelConfiguration(prompt.data.resource.modelConfiguration);
        setRuntimeConfiguration(prompt.data.resource.runtimeConfiguration);
    }, [dirty, prompt.data]);

    useEffect(() => onDirtyChange(dirty), [dirty, onDirtyChange]);

    useLayoutEffect(() => {
        const textarea = promptTextareaRef.current;
        if (!textarea) return;
        textarea.style.height = 'auto';
        textarea.style.height = `${textarea.scrollHeight}px`;
    }, [promptTemplate]);
    useEffect(() => () => onDirtyChange(false), [onDirtyChange]);

    const selectedPrompt = prompt.data?.resource;
    const firstVersionMode = detail.summary.definitionOwnership === 'PROJECT'
        && detail.summary.lifecycleState === 'DRAFT'
        && !history.isLoading
        && (!history.data || versions.length === 0);
    const protection = selectedPrompt?.protection;
    const maximumCharacters = protection?.maximumCharacters ?? 4_000;
    const characters = promptTemplate.length;
    const selectedIsCurrent = Boolean(selectedVersion?.current);
    const scoreScale = runtimeConfiguration.output.scoreScale;
    const applicabilityConditions = runtimeConfiguration
        .applicabilityPolicy?.conditions ?? [];
    const effectiveScaleMode = scoreScale?.mode
        ?? (scoreScale?.allowedValues?.length === 2 ? 'BINARY' : 'CONTINUOUS');
    const editable = editing && canEditPrompt
        && (selectedIsCurrent || firstVersionMode) && !historicalDefinition;
    const promptInvalid = !promptTemplate.trim()
        || characters > maximumCharacters
        || (modelBinding.mode === 'PINNED' && !modelBinding.modelRef?.trim())
        || modelConfiguration.temperature < 0
        || modelConfiguration.temperature > 2
        || modelConfiguration.maxOutputTokens < 64
        || modelConfiguration.maxOutputTokens > 16_384
        || runtimeConfiguration.mechanism !== 'LLM'
        || runtimeConfiguration.inputs.length === 0
        || new Set(runtimeConfiguration.inputs.map(input => input.name)).size
        !== runtimeConfiguration.inputs.length
        || runtimeConfiguration.inputs.some(input => !/^[a-z][a-z0-9_]{0,63}$/.test(input.name))
        || runtimeConfiguration.inputs.some(input => (
            input.source === 'PROJECT_REFERENCE'
                ? !input.referenceType || !input.referenceVersionId
                : Boolean(input.referenceType || input.referenceVersionId)
        ))
        || (runtimeConfiguration.applicabilityPolicy != null && (
            runtimeConfiguration.applicabilityPolicy.policyVersion
            !== 'push-evaluator-applicability-v1'
            || applicabilityConditions.length === 0
            || applicabilityConditions.length > 12
            || new Set(applicabilityConditions.map(condition =>
                condition.inputName)).size !== applicabilityConditions.length
            || applicabilityConditions.some(condition => {
                const input = runtimeConfiguration.inputs.find(candidate =>
                    candidate.name === condition.inputName);
                return !input
                    || (condition.operator === 'PRESENT'
                        ? condition.values.length !== 0
                        : condition.operator === 'EQUALS'
                            ? condition.values.length !== 1
                            : condition.values.length === 0
                                || condition.values.length > 20)
                    || (input.source === 'PROJECT_REFERENCE'
                        && condition.operator !== 'PRESENT');
            })
        ))
        || (runtimeConfiguration.output.schemaVersion === 'configurable-evaluator-v1'
            ? (runtimeConfiguration.output.allowedOutcomes?.length ?? 0) === 0
            : numericScaleInvalid(runtimeConfiguration.output.scoreScale));

    const changePrompt = (value: string) => {
        setPromptTemplate(value);
        setDirty(true);
        setNotice(null);
        setError(null);
    };

    const save = async () => {
        if ((!firstVersionMode && (!selectedVersionId || !history.data))
            || promptInvalid || !editable) return;
        setSaving(true);
        setError(null);
        setNotice(null);
        try {
            const update = {
                promptTemplate, modelBinding, modelConfiguration, runtimeConfiguration,
            };
            const updated = firstVersionMode
                ? await createInitialPushEvaluatorPromptVersion(
                    projectId,
                    evaluatorCode,
                    detail.summary.definitionEtag,
                    createPushEvaluatorIdempotencyKey('initial-prompt-save'),
                    update,
                )
                : await createPushEvaluatorPromptVersion(
                    projectId,
                    evaluatorCode,
                    selectedVersionId,
                    history.data!.etag,
                    createPushEvaluatorIdempotencyKey('prompt-save'),
                    update,
                );
            queryClient.setQueryData(
                pushQualityKeys.evaluatorPromptVersion(
                    projectId,
                    evaluatorCode,
                    updated.resource.evaluatorVersionId,
                ),
                updated,
            );
            setDirty(false);
            await queryClient.invalidateQueries({
                queryKey: pushQualityKeys.evaluatorPromptVersions(projectId, evaluatorCode),
            });
            await Promise.all([
                queryClient.invalidateQueries({
                    queryKey: pushQualityKeys.evaluatorDefinition(projectId, evaluatorCode),
                }),
                queryClient.invalidateQueries({
                    queryKey: pushQualityKeys.evaluatorDetail(projectId, evaluatorCode),
                }),
                queryClient.invalidateQueries({
                    queryKey: ['push-evaluator-catalog', projectId],
                }),
            ]);
            setSelectedVersionId(updated.resource.evaluatorVersionId);
            setNotice(firstVersionMode
                ? 'Первая неизменяемая версия создана. Теперь проверку можно активировать.'
                : `Создана неизменяемая версия ${updated.resource.version}. `
                + 'Роль результата определяется настройками самой проверки.');
        } catch (caught) {
            setError(promptError(caught));
        } finally {
            setSaving(false);
        }
    };

    const reset = (value: PushEvaluatorPromptVersionV1) => {
        setPromptTemplate(value.promptTemplate);
        setModelBinding(value.modelBinding);
        setModelConfiguration(value.modelConfiguration);
        setRuntimeConfiguration(value.runtimeConfiguration);
        setDirty(false);
        setError(null);
        setNotice(null);
    };

    useEffect(() => {
        if (editing || !dirty || !selectedPrompt) return;
        reset(selectedPrompt);
    }, [dirty, editing, selectedPrompt]);

    const makeProduction = async () => {
        if (!selectedVersionId || !history.data || dirty || movingProduction) return;
        setMovingProduction(true);
        setError(null);
        setNotice(null);
        try {
            const updated = await movePushEvaluatorPromptVersionLabel(
                projectId,
                evaluatorCode,
                'PRODUCTION',
                history.data.etag,
                {versionId: selectedVersionId},
            );
            queryClient.setQueryData(
                pushQualityKeys.evaluatorPromptVersions(projectId, evaluatorCode),
                updated,
            );
            await queryClient.invalidateQueries({
                queryKey: pushQualityKeys.evaluatorPromptVersions(projectId, evaluatorCode),
            });
            setNotice(`Версия ${selectedVersion?.version ?? ''} назначена рабочей.`);
        } catch (caught) {
            setError(promptError(caught));
        } finally {
            setMovingProduction(false);
        }
    };

    if (!semantic) {
        return (
            <section
                className={`${styles.peekCard} ${styles.promptEditorCard}`}
                aria-labelledby="evaluator-prompt-title"
            >
                <Text as="h3" id="evaluator-prompt-title" size={500} weight="semibold">
                    Prompt и модель
                </Text>
                <Text as="p">
                    Эта проверка выполняется детерминированно. Модель и prompt для неё не используются.
                </Text>
            </section>
        );
    }

    return (
        <section
            className={`${styles.peekCard} ${styles.promptEditorCard}`}
            aria-labelledby="evaluator-prompt-title"
        >
            <div className={styles.peekCardHeading}>
                <div>
                    <Text as="h3" id="evaluator-prompt-title" size={500} weight="semibold">
                        Prompt и модель проверки
                    </Text>
                </div>
                {(selectedPrompt || firstVersionMode) && (
                    <Text size={200} className={styles.peekCounter}>
                        {characters} / {maximumCharacters}
                    </Text>
                )}
            </div>

            {history.isLoading && !history.data ? (
                <Spinner size="small" label="Загружаем версии промпта…"/>
            ) : history.isError && !history.data && !firstVersionMode ? (
                <MessageBar intent="error"><MessageBarBody>
                    {promptError(history.error)}
                </MessageBarBody></MessageBar>
            ) : (
                <>
                    {(selectedPrompt || firstVersionMode) && (
                        <>
                            <Field
                                hint="Полный текст инструкции проверки. Сервер отправляет его модели без скрытого дополнения."
                            >
                                <Textarea
                                    ref={promptTextareaRef}
                                    aria-label="Prompt выбранной проверки"
                                    value={promptTemplate}
                                    readOnly={!editable}
                                    resize="none"
                                    onChange={(_, data) => changePrompt(data.value)}
                                />
                            </Field>
                            <div className={styles.promptVariables} aria-label="Доступные переменные промпта">
                                {(protection?.allowedVariables
                                    ?? runtimeConfiguration.inputs.map(input => input.name))
                                    .map(variable => (
                                        <code key={variable}>{`{{${variable}}}`}</code>
                                    ))}
                            </div>
                        </>
                    )}

                    {versions.length > 0 && <Field
                        label="Версия evaluator"
                        hint="Исторические версии доступны для сверки; редактировать можно только текущую."
                    >
                        <Select
                            aria-label="Версия промпта проверки"
                            value={selectedVersionId}
                            disabled={saving || dirty}
                            onChange={event => {
                                setSelectedVersionId(event.target.value);
                                setDirty(false);
                                setNotice(null);
                                setError(null);
                            }}
                        >
                            {versions.map(version => (
                                <option
                                    key={version.evaluatorVersionId}
                                    value={version.evaluatorVersionId}
                                >
                                    {`Версия ${version.version}`}
                                    {version.labels.includes('LATEST') ? ' · самая новая' : ''}
                                    {version.labels.includes('PRODUCTION') ? ' · рабочая' : ''}
                                    {` · ${version.qualityState}`}
                                </option>
                            ))}
                        </Select>
                    </Field>}

                    {selectedVersion && (
                        <dl className={styles.promptVersionMeta}>
                            <div>
                                <dt>Автор</dt>
                                <dd>{selectedVersion.createdBy}</dd>
                            </div>
                            <div>
                                <dt>Создана</dt>
                                <dd>{formatDate(selectedVersion.createdAt)}</dd>
                            </div>
                            <div>
                                <dt>Модель</dt>
                                <dd>{selectedVersion.modelBinding.mode}</dd>
                            </div>
                            <div>
                                <dt>Состояние</dt>
                                <dd>{selectedVersion.qualityState}</dd>
                            </div>
                            <div>
                                <dt>Метки</dt>
                                <dd>{selectedVersion.labels.length > 0
                                    ? selectedVersion.labels.map(label => (
                                        label === 'LATEST' ? 'Самая новая' : 'Рабочая'
                                    )).join(', ')
                                    : 'Нет'}</dd>
                            </div>
                        </dl>
                    )}

                    {editing && selectedVersion && canEditPrompt && !historicalDefinition
                        && !selectedVersion.labels.includes('PRODUCTION') && (
                            <Button
                                disabled={dirty || movingProduction}
                                onClick={() => {
                                    void makeProduction();
                                }}
                            >
                                {movingProduction ? 'Назначаем…' : 'Назначить рабочей версией'}
                            </Button>
                        )}

                    {!canEditPrompt ? (
                        <MessageBar intent="info"><MessageBarBody>
                            История версий доступна. Для просмотра исходного prompt и создания версии нужно право
                            {' '}PUSH_QUALITY_PROMPT_EDIT.
                        </MessageBarBody></MessageBar>
                    ) : prompt.isLoading && !prompt.data ? (
                        <Spinner size="small" label="Загружаем точную версию prompt…"/>
                    ) : prompt.isError && !prompt.data ? (
                        <MessageBar intent="error"><MessageBarBody>
                            {promptError(prompt.error)}
                        </MessageBarBody></MessageBar>
                    ) : (selectedPrompt || firstVersionMode) && (
                        <>
                            {!selectedIsCurrent && (
                                <MessageBar intent="info"><MessageBarBody>
                                    Открыта историческая неизменяемая версия. Выберите текущую, чтобы создать новую.
                                </MessageBarBody></MessageBar>
                            )}
                            {historicalDefinition && (
                                <MessageBar intent="info"><MessageBarBody>
                                    В исторической версии определения настройка доступна только для чтения.
                                </MessageBarBody></MessageBar>
                            )}

                            <Field label="Привязка модели">
                                <Select
                                    aria-label="Привязка модели проверки"
                                    value={modelBinding.mode}
                                    disabled={!editable || saving}
                                    onChange={event => {
                                        const mode = event.target.value as PushEvaluatorPromptModelBindingV1['mode'];
                                        setModelBinding(current => ({
                                            ...current,
                                            mode,
                                            modelRef: mode === 'PROJECT_DEFAULT' ? null : (current.modelRef ?? ''),
                                        }));
                                        setDirty(true);
                                        setNotice(null);
                                    }}
                                >
                                    <option value="PROJECT_DEFAULT">Модель проекта по умолчанию</option>
                                    <option value="PINNED">Зафиксированная модель</option>
                                </Select>
                            </Field>
                            {modelBinding.mode === 'PINNED' && (
                                <Field
                                    label="Идентификатор модели"
                                    hint="Идентификатор фиксируется внутри новой версии evaluator."
                                >
                                    <Input
                                        aria-label="Идентификатор модели проверки"
                                        value={modelBinding.modelRef ?? ''}
                                        readOnly={!editable}
                                        onChange={(_, data) => {
                                            setModelBinding(current => ({...current, modelRef: data.value}));
                                            setDirty(true);
                                            setNotice(null);
                                        }}
                                    />
                                </Field>
                            )}
                            <Text size={200} className={styles.peekMuted}>
                                Версия подключения {modelBinding.bindingVersion}. Формат ответа задаётся
                                {' '}отдельно и не изменяет текст промпта.
                            </Text>

                            <div className={styles.peekPromptActions}>
                                <Field
                                    label="Температура"
                                    hint="От 0 до 2. Низкое значение делает результат проверки стабильнее."
                                >
                                    <Input
                                        aria-label="Температура модели проверки"
                                        type="number"
                                        min={0}
                                        max={2}
                                        step={0.1}
                                        value={String(modelConfiguration.temperature)}
                                        readOnly={!editable}
                                        onChange={(_, data) => {
                                            setModelConfiguration(current => ({
                                                ...current,
                                                temperature: Number(data.value),
                                            }));
                                            setDirty(true);
                                            setNotice(null);
                                        }}
                                    />
                                </Field>
                                <Field
                                    label="Максимальная длина ответа"
                                    hint="От 64 до 16 384 токенов."
                                >
                                    <Input
                                        aria-label="Максимальная длина ответа модели"
                                        type="number"
                                        min={64}
                                        max={16_384}
                                        step={64}
                                        value={String(modelConfiguration.maxOutputTokens)}
                                        readOnly={!editable}
                                        onChange={(_, data) => {
                                            setModelConfiguration(current => ({
                                                ...current,
                                                maxOutputTokens: Number(data.value),
                                            }));
                                            setDirty(true);
                                            setNotice(null);
                                        }}
                                    />
                                </Field>
                            </div>

                            <Text as="h4" size={400} weight="semibold">
                                Выполнение проверки
                            </Text>
                            <div className={styles.peekPromptActions}>
                                <Field
                                    label="Механизм"
                                    hint="Определяет, вызывается ли модель или применяется детерминированная проверка."
                                >
                                    <Select
                                        aria-label="Механизм выполнения проверки"
                                        value={runtimeConfiguration.mechanism}
                                        disabled={!editable || saving}
                                        onChange={event => {
                                            setRuntimeConfiguration(current => ({
                                                ...current,
                                                mechanism: event.target.value as PushEvaluatorRuntimeConfigurationV1['mechanism'],
                                            }));
                                            setDirty(true);
                                            setNotice(null);
                                        }}
                                    >
                                        <option value="LLM">Модель</option>
                                    </Select>
                                </Field>
                                <Field
                                    label="Если проверка не выполнена"
                                    hint="Явное поведение сохраняется внутри версии проверки."
                                >
                                    <Select
                                        aria-label="Действие при ошибке проверки"
                                        value={runtimeConfiguration.failureAction}
                                        disabled={!editable || saving}
                                        onChange={event => {
                                            setRuntimeConfiguration(current => ({
                                                ...current,
                                                failureAction: event.target.value as PushEvaluatorRuntimeConfigurationV1['failureAction'],
                                            }));
                                            setDirty(true);
                                            setNotice(null);
                                        }}
                                    >
                                        <option value="MARK_FAILED">Отметить ошибку выполнения</option>
                                        {runtimeConfiguration.output.schemaVersion
                                        === 'configurable-evaluator-v1' && (
                                            <option value="REVIEW">
                                                Отправить на проверку человеком
                                            </option>
                                        )}
                                        {runtimeConfiguration.output.schemaVersion
                                        === 'configurable-evaluator-v1' && (
                                            <option value="ABSTAIN">Не выносить оценку</option>
                                        )}
                                    </Select>
                                </Field>
                            </div>

                            <Field
                                label="Формат результата модели"
                                hint="Новые недетерминированные проверки возвращают числовую оценку, краткое объяснение и точные цитаты. Статусы и итоговый вердикт вычисляет платформа."
                            >
                                <Select
                                    aria-label="Формат результата модели"
                                    value={runtimeConfiguration.output.schemaVersion}
                                    disabled={!editable || saving}
                                    onChange={event => {
                                        const numeric = event.target.value
                                            === 'configurable-evaluator-score-v2';
                                        setRuntimeConfiguration(current => ({
                                            ...current,
                                            configurationVersion: numeric
                                                ? 'push-configurable-evaluator-runtime-v2'
                                                : 'push-configurable-evaluator-runtime-v1',
                                            failureAction: 'MARK_FAILED',
                                            output: numeric ? {
                                                schemaVersion: 'configurable-evaluator-score-v2',
                                                evidenceRequired: current.output.evidenceRequired,
                                                scoreScale: defaultNumericScoreScale,
                                            } : {
                                                schemaVersion: 'configurable-evaluator-v1',
                                                allowedOutcomes: [
                                                    'COMPLIANT', 'MINOR_DEVIATION',
                                                    'MAJOR_DEVIATION', 'VIOLATION',
                                                    'REVIEW', 'ABSTAIN',
                                                ],
                                                evidenceRequired: current.output.evidenceRequired,
                                            },
                                        }));
                                        setDirty(true);
                                        setNotice(null);
                                    }}
                                >
                                    <option value="configurable-evaluator-score-v2">
                                        Число 0–1 + объяснение + доказательства
                                    </option>
                                    <option value="configurable-evaluator-v1">
                                        Категории (исторический формат v1)
                                    </option>
                                </Select>
                            </Field>

                            {runtimeConfiguration.output.schemaVersion
                            === 'configurable-evaluator-v1' ? (
                            <Field
                                label="Допустимые результаты"
                                hint="Коды через запятую. Ответ модели с другим кодом будет отклонён."
                            >
                                <Input
                                    aria-label="Допустимые результаты проверки"
                                    value={(runtimeConfiguration.output.allowedOutcomes ?? []).join(', ')}
                                    readOnly={!editable}
                                    onChange={(_, data) => {
                                        const allowedOutcomes = [...new Set(data.value
                                            .split(',')
                                            .map(value => value.trim().toUpperCase())
                                            .filter(value => /^[A-Z][A-Z0-9_]{0,63}$/.test(value)))];
                                        setRuntimeConfiguration(current => ({
                                            ...current,
                                            output: {...current.output, allowedOutcomes},
                                        }));
                                        setDirty(true);
                                        setNotice(null);
                                    }}
                                />
                            </Field>
                            ) : (
                                <div className={styles.scoreScalePanel}>
                                    <Text weight="semibold">Шкала числовой оценки</Text>
                                    <Text size={200} className={styles.peekMuted}>
                                        Чем выше значение, тем лучше выполнен критерий. В непрерывном
                                        режиме модель может вернуть любое число от 0 до 1, а уровни ниже
                                        служат смысловыми ориентирами.
                                    </Text>
                                    <Field label="Режим шкалы">
                                        <Select
                                            aria-label="Режим числовой шкалы"
                                            value={scoreScale?.scaleVersion
                                                === 'push-evaluator-score-scale-v1'
                                                ? 'LEGACY_DISCRETE'
                                                : effectiveScaleMode}
                                            disabled={!editable || saving}
                                            onChange={event => {
                                                const mode = event.target.value as 'BINARY' | 'CONTINUOUS';
                                                setRuntimeConfiguration(current => ({
                                                    ...current,
                                                    output: {
                                                        ...current.output,
                                                        scoreScale: mode === 'BINARY'
                                                            ? {
                                                                scaleVersion: 'push-evaluator-score-scale-v2',
                                                                direction: 'HIGHER_IS_BETTER',
                                                                mode,
                                                                allowedValues: [0, 1],
                                                                anchors: binaryAnchors,
                                                            }
                                                            : defaultNumericScoreScale,
                                                    },
                                                }));
                                                setDirty(true);
                                                setNotice(null);
                                            }}
                                        >
                                            {runtimeConfiguration.output.scoreScale?.scaleVersion
                                                === 'push-evaluator-score-scale-v1' && (
                                                <option value="LEGACY_DISCRETE" disabled>
                                                    Историческая дискретная шкала
                                                </option>
                                            )}
                                            <option value="CONTINUOUS">Непрерывная — любое число 0…1</option>
                                            <option value="BINARY">Бинарная — только 0 или 1</option>
                                        </Select>
                                    </Field>
                                    {runtimeConfiguration.output.scoreScale?.anchors.map(
                                        (anchor, index) => (
                                            <div
                                                className={styles.scoreAnchorRow}
                                                key={`${anchor.value}-${index}`}
                                            >
                                                <Field label="Значение">
                                                    <Input
                                                        aria-label={`Значение якоря ${index + 1}`}
                                                        type="number"
                                                        min={0}
                                                        max={1}
                                                        step={0.0001}
                                                        value={String(anchor.value)}
                                                        readOnly={!editable}
                                                        onChange={(_, data) => {
                                                            const value = Number(data.value);
                                                            setRuntimeConfiguration(current => {
                                                                const scoreScale = current.output.scoreScale!;
                                                                const anchors = scoreScale.anchors.map(
                                                                    (candidate, candidateIndex) => candidateIndex === index
                                                                        ? {...candidate, value}
                                                                        : candidate,
                                                                );
                                                                return {
                                                                    ...current,
                                                                    output: {
                                                                        ...current.output,
                                                                        scoreScale: {
                                                                            ...scoreScale,
                                                                            anchors,
                                                                            allowedValues: scoreScale.mode === 'BINARY'
                                                                                ? anchors.map(item => item.value)
                                                                                : [],
                                                                        },
                                                                    },
                                                                };
                                                            });
                                                            setDirty(true);
                                                            setNotice(null);
                                                        }}
                                                    />
                                                </Field>
                                                <Field label="Название уровня">
                                                    <Input
                                                        aria-label={`Название якоря ${index + 1}`}
                                                        value={anchor.label}
                                                        readOnly={!editable}
                                                        onChange={(_, data) => {
                                                            setRuntimeConfiguration(current => ({
                                                                ...current,
                                                                output: {
                                                                    ...current.output,
                                                                    scoreScale: {
                                                                        ...current.output.scoreScale!,
                                                                        anchors: current.output.scoreScale!.anchors.map(
                                                                            (candidate, candidateIndex) => candidateIndex === index
                                                                                ? {...candidate, label: data.value}
                                                                                : candidate,
                                                                        ),
                                                                    },
                                                                },
                                                            }));
                                                            setDirty(true);
                                                            setNotice(null);
                                                        }}
                                                    />
                                                </Field>
                                                <Field label="Критерий уровня">
                                                    <Input
                                                        aria-label={`Описание якоря ${index + 1}`}
                                                        value={anchor.description}
                                                        readOnly={!editable}
                                                        onChange={(_, data) => {
                                                            setRuntimeConfiguration(current => ({
                                                                ...current,
                                                                output: {
                                                                    ...current.output,
                                                                    scoreScale: {
                                                                        ...current.output.scoreScale!,
                                                                        anchors: current.output.scoreScale!.anchors.map(
                                                                            (candidate, candidateIndex) => candidateIndex === index
                                                                                ? {...candidate, description: data.value}
                                                                                : candidate,
                                                                        ),
                                                                    },
                                                                },
                                                            }));
                                                            setDirty(true);
                                                            setNotice(null);
                                                        }}
                                                    />
                                                </Field>
                                                <Button
                                                    disabled={!editable || saving
                                                        || (runtimeConfiguration.output.scoreScale?.anchors.length ?? 0) <= 2
                                                        || index === 0
                                                        || index === (runtimeConfiguration.output.scoreScale?.anchors.length ?? 1) - 1}
                                                    onClick={() => {
                                                        setRuntimeConfiguration(current => {
                                                            const scoreScale = current.output.scoreScale!;
                                                            const anchors = scoreScale.anchors.filter(
                                                                (_, candidateIndex) => candidateIndex !== index,
                                                            );
                                                            return {
                                                                ...current,
                                                                output: {
                                                                    ...current.output,
                                                                    scoreScale: {
                                                                        ...scoreScale,
                                                                        anchors,
                                                                        allowedValues: scoreScale.mode === 'BINARY'
                                                                            ? anchors.map(item => item.value)
                                                                            : [],
                                                                    },
                                                                },
                                                            };
                                                        });
                                                        setDirty(true);
                                                        setNotice(null);
                                                    }}
                                                >
                                                    Удалить уровень
                                                </Button>
                                            </div>
                                        ),
                                    )}
                                    <Button
                                        disabled={!editable || saving
                                            || (runtimeConfiguration.output.scoreScale?.anchors.length ?? 21) >= 21}
                                        onClick={() => {
                                            setRuntimeConfiguration(current => {
                                                const scoreScale = current.output.scoreScale!;
                                                const lastIndex = scoreScale.anchors.length - 1;
                                                const previous = scoreScale.anchors[lastIndex - 1].value;
                                                const next = scoreScale.anchors[lastIndex].value;
                                                const value = Number(((previous + next) / 2).toFixed(4));
                                                const anchors = [
                                                    ...scoreScale.anchors.slice(0, lastIndex),
                                                    {
                                                        value,
                                                        label: 'Новый уровень',
                                                        description: 'Опишите наблюдаемые признаки этого уровня.',
                                                    },
                                                    scoreScale.anchors[lastIndex],
                                                ];
                                                return {
                                                    ...current,
                                                    output: {
                                                        ...current.output,
                                                        scoreScale: {
                                                            ...scoreScale,
                                                            anchors,
                                                            allowedValues: scoreScale.mode === 'BINARY'
                                                                ? anchors.map(item => item.value)
                                                                : [],
                                                        },
                                                    },
                                                };
                                            });
                                            setDirty(true);
                                            setNotice(null);
                                        }}
                                    >
                                        Добавить уровень
                                    </Button>
                                </div>
                            )}
                            <Field label="Доказательство в ответе">
                                <Select
                                    aria-label="Обязательность доказательства"
                                    value={runtimeConfiguration.output.evidenceRequired ? 'REQUIRED' : 'OPTIONAL'}
                                    disabled={!editable || saving}
                                    onChange={event => {
                                        setRuntimeConfiguration(current => ({
                                            ...current,
                                            output: {
                                                ...current.output,
                                                evidenceRequired: event.target.value === 'REQUIRED',
                                            },
                                        }));
                                        setDirty(true);
                                        setNotice(null);
                                    }}
                                >
                                    <option value="REQUIRED">Обязательно</option>
                                    <option value="OPTIONAL">Необязательно</option>
                                </Select>
                            </Field>

                            <section className={styles.applicabilityPolicyPanel}>
                                <div>
                                    <Text as="h4" size={400} weight="semibold">
                                        Применимость проверки
                                    </Text>
                                    <Text as="p" size={200} className={styles.peekMuted}>
                                        Платформа вычисляет применимость до вызова модели. Если условия
                                        не совпали, результат будет NOT_APPLICABLE, а LLM не вызывается.
                                    </Text>
                                </div>
                                <Field label="Когда выполнять">
                                    <Select
                                        aria-label="Применимость проверки"
                                        value={runtimeConfiguration.applicabilityPolicy
                                            ? 'CONDITIONAL'
                                            : 'ALWAYS'}
                                        disabled={!editable || saving}
                                        onChange={event => {
                                            const conditional = event.target.value
                                                === 'CONDITIONAL';
                                            setRuntimeConfiguration(current => ({
                                                ...current,
                                                applicabilityPolicy: conditional ? {
                                                    policyVersion:
                                                        'push-evaluator-applicability-v1',
                                                    conditions: [{
                                                        inputName: current.inputs[0].name,
                                                        operator: 'PRESENT',
                                                        values: [],
                                                    }],
                                                } : undefined,
                                            }));
                                            setDirty(true);
                                            setNotice(null);
                                        }}
                                    >
                                        <option value="ALWAYS">Всегда</option>
                                        <option value="CONDITIONAL">
                                            Только при совпадении всех условий
                                        </option>
                                    </Select>
                                </Field>
                                {runtimeConfiguration.applicabilityPolicy && (
                                    <div className={styles.applicabilityConditionList}>
                                        {applicabilityConditions.map((condition, index) => {
                                            const selectedInput = runtimeConfiguration.inputs
                                                .find(input => input.name === condition.inputName);
                                            return (
                                                <div
                                                    className={styles.applicabilityConditionRow}
                                                    key={`${condition.inputName}-${index}`}
                                                >
                                                    <Field label="Входное значение">
                                                        <Select
                                                            aria-label={`Вход условия применимости ${index + 1}`}
                                                            value={condition.inputName}
                                                            disabled={!editable || saving}
                                                            onChange={event => {
                                                                const inputName = event.target.value;
                                                                const input = runtimeConfiguration.inputs
                                                                    .find(candidate => candidate.name === inputName);
                                                                setRuntimeConfiguration(current => ({
                                                                    ...current,
                                                                    applicabilityPolicy: {
                                                                        ...current.applicabilityPolicy!,
                                                                        conditions: current
                                                                            .applicabilityPolicy!.conditions
                                                                            .map((value, valueIndex) =>
                                                                                valueIndex === index ? {
                                                                                    ...value,
                                                                                    inputName,
                                                                                    operator: input?.source
                                                                                        === 'PROJECT_REFERENCE'
                                                                                        ? 'PRESENT'
                                                                                        : value.operator,
                                                                                    values: input?.source
                                                                                        === 'PROJECT_REFERENCE'
                                                                                        ? []
                                                                                        : value.values,
                                                                                } : value),
                                                                    },
                                                                }));
                                                                setDirty(true);
                                                                setNotice(null);
                                                            }}
                                                        >
                                                            {runtimeConfiguration.inputs.map(input => (
                                                                <option key={input.name} value={input.name}>
                                                                    {input.name}
                                                                </option>
                                                            ))}
                                                        </Select>
                                                    </Field>
                                                    <Field label="Условие">
                                                        <Select
                                                            aria-label={`Оператор условия применимости ${index + 1}`}
                                                            value={condition.operator}
                                                            disabled={!editable || saving}
                                                            onChange={event => {
                                                                const operator = event.target.value as
                                                                    typeof condition.operator;
                                                                setRuntimeConfiguration(current => ({
                                                                    ...current,
                                                                    applicabilityPolicy: {
                                                                        ...current.applicabilityPolicy!,
                                                                        conditions: current
                                                                            .applicabilityPolicy!.conditions
                                                                            .map((value, valueIndex) =>
                                                                                valueIndex === index ? {
                                                                                    ...value,
                                                                                    operator,
                                                                                    values: operator === 'PRESENT'
                                                                                        ? []
                                                                                        : value.values.length
                                                                                            ? value.values
                                                                                            : [''],
                                                                                } : value),
                                                                    },
                                                                }));
                                                                setDirty(true);
                                                                setNotice(null);
                                                            }}
                                                        >
                                                            <option value="PRESENT">Заполнено</option>
                                                            {selectedInput?.source !== 'PROJECT_REFERENCE' && (
                                                                <option value="EQUALS">Равно</option>
                                                            )}
                                                            {selectedInput?.source !== 'PROJECT_REFERENCE' && (
                                                                <option value="ONE_OF">Одно из значений</option>
                                                            )}
                                                        </Select>
                                                    </Field>
                                                    {condition.operator !== 'PRESENT' && (
                                                        <Field
                                                            label={condition.operator === 'EQUALS'
                                                                ? 'Значение'
                                                                : 'Значения через запятую'}
                                                        >
                                                            <Input
                                                                aria-label={`Значения условия применимости ${index + 1}`}
                                                                value={condition.values.join(', ')}
                                                                readOnly={!editable}
                                                                onChange={(_, data) => {
                                                                    const values = condition.operator === 'EQUALS'
                                                                        ? [data.value]
                                                                        : [...new Set(data.value.split(',')
                                                                            .map(value => value.trim())
                                                                            .filter(Boolean))];
                                                                    setRuntimeConfiguration(current => ({
                                                                        ...current,
                                                                        applicabilityPolicy: {
                                                                            ...current.applicabilityPolicy!,
                                                                            conditions: current
                                                                                .applicabilityPolicy!.conditions
                                                                                .map((value, valueIndex) =>
                                                                                    valueIndex === index
                                                                                        ? {...value, values}
                                                                                        : value),
                                                                        },
                                                                    }));
                                                                    setDirty(true);
                                                                    setNotice(null);
                                                                }}
                                                            />
                                                        </Field>
                                                    )}
                                                    <Button
                                                        appearance="subtle"
                                                        size="small"
                                                        disabled={!editable || saving
                                                            || applicabilityConditions.length === 1}
                                                        onClick={() => {
                                                            setRuntimeConfiguration(current => ({
                                                                ...current,
                                                                applicabilityPolicy: {
                                                                    ...current.applicabilityPolicy!,
                                                                    conditions: current
                                                                        .applicabilityPolicy!.conditions
                                                                        .filter((_, valueIndex) =>
                                                                            valueIndex !== index),
                                                                },
                                                            }));
                                                            setDirty(true);
                                                            setNotice(null);
                                                        }}
                                                    >
                                                        Удалить условие
                                                    </Button>
                                                </div>
                                            );
                                        })}
                                        <Button
                                            disabled={!editable || saving
                                                || applicabilityConditions.length >= 12
                                                || runtimeConfiguration.inputs.every(input =>
                                                    applicabilityConditions.some(condition =>
                                                        condition.inputName === input.name))}
                                            onClick={() => {
                                                const input = runtimeConfiguration.inputs.find(candidate =>
                                                    !applicabilityConditions.some(condition =>
                                                        condition.inputName === candidate.name));
                                                if (!input) return;
                                                setRuntimeConfiguration(current => ({
                                                    ...current,
                                                    applicabilityPolicy: {
                                                        ...current.applicabilityPolicy!,
                                                        conditions: [
                                                            ...current.applicabilityPolicy!.conditions,
                                                            {
                                                                inputName: input.name,
                                                                operator: 'PRESENT',
                                                                values: [],
                                                            },
                                                        ],
                                                    },
                                                }));
                                                setDirty(true);
                                                setNotice(null);
                                            }}
                                        >
                                            Добавить условие
                                        </Button>
                                    </div>
                                )}
                            </section>

                            <details className={styles.peekCompiled}>
                                <summary>Точный контракт запроса и ответа</summary>
                                <Text size={200} className={styles.peekMuted}>
                                    Этот текст будет системным сообщением. Значения входных переменных
                                    передаются отдельно как пользовательские данные; скрытого промпта нет.
                                </Text>
                                <pre>{`[system]\n${promptTemplate}\n\n[applicability]\n${
                                    runtimeConfiguration.applicabilityPolicy
                                        ? JSON.stringify(
                                            runtimeConfiguration.applicabilityPolicy,
                                            null,
                                            2,
                                        )
                                        : 'ALWAYS'
                                }\n\n[response contract]\n${JSON.stringify(
                                    runtimeConfiguration.output,
                                    null,
                                    2,
                                )}`}</pre>
                            </details>

                            <section
                                className={styles.inputValuesSection}
                                aria-labelledby="push-evaluator-input-values-title"
                            >
                                <div className={styles.inputValuesHeading}>
                                    <div>
                                        <Text
                                            as="h4"
                                            id="push-evaluator-input-values-title"
                                            size={400}
                                            weight="semibold"
                                        >
                                            Входные значения
                                        </Text>
                                        <Text as="p" size={200} className={styles.peekMuted}>
                                            Данные, которые платформа передаёт проверке при каждом запуске.
                                        </Text>
                                    </div>
                                    <span className={styles.inputValuesCount}>
                                        {runtimeConfiguration.inputs.length}
                                    </span>
                                </div>
                                <div className={styles.inputValuesList}>
                                {runtimeConfiguration.inputs.map((input, index) => (
                                    <article
                                        className={styles.inputValueCard}
                                        key={`${input.name}-${index}`}
                                        aria-label={`Входное значение ${index + 1}`}
                                    >
                                        <div className={styles.inputValueCardHeader}>
                                            <span className={styles.inputValueIndex}>{index + 1}</span>
                                            <div>
                                                <Text weight="semibold">
                                                    {input.name || `Вход ${index + 1}`}
                                                </Text>
                                                <Text size={200} className={styles.peekMuted}>
                                                    {input.required ? 'Обязательное значение' : 'Необязательное значение'}
                                                </Text>
                                            </div>
                                            <Button
                                                appearance="subtle"
                                                size="small"
                                                disabled={!editable || saving
                                                    || runtimeConfiguration.inputs.length === 1}
                                                onClick={() => {
                                                    setRuntimeConfiguration(current => {
                                                        const removedName = current.inputs[index].name;
                                                        const conditions = current.applicabilityPolicy
                                                            ?.conditions.filter(condition =>
                                                                condition.inputName !== removedName) ?? [];
                                                        return {
                                                            ...current,
                                                            inputs: current.inputs.filter(
                                                                (_, valueIndex) => valueIndex !== index,
                                                            ),
                                                            applicabilityPolicy: conditions.length ? {
                                                                ...current.applicabilityPolicy!,
                                                                conditions,
                                                            } : undefined,
                                                        };
                                                    });
                                                    setDirty(true);
                                                    setNotice(null);
                                                }}
                                            >
                                                Удалить
                                            </Button>
                                        </div>
                                        <div className={styles.inputValueFields}>
                                    <Field label="Переменная">
                                        <Input
                                            aria-label={`Имя входной переменной ${index + 1}`}
                                            value={input.name}
                                            readOnly={!editable}
                                            onChange={(_, data) => {
                                                setRuntimeConfiguration(current => {
                                                    const previousName = current.inputs[index].name;
                                                    return {
                                                        ...current,
                                                        inputs: current.inputs.map((value, valueIndex) => (
                                                            valueIndex === index
                                                                ? {...value, name: data.value}
                                                                : value
                                                        )),
                                                        applicabilityPolicy:
                                                            current.applicabilityPolicy ? {
                                                                ...current.applicabilityPolicy,
                                                                conditions: current
                                                                    .applicabilityPolicy.conditions
                                                                    .map(condition => condition.inputName
                                                                        === previousName ? {
                                                                            ...condition,
                                                                            inputName: data.value,
                                                                        } : condition),
                                                            } : undefined,
                                                    };
                                                });
                                                setDirty(true);
                                                setNotice(null);
                                            }}
                                        />
                                    </Field>
                                    <Field label="Источник">
                                        <Select
                                            aria-label={`Источник входной переменной ${index + 1}`}
                                            value={input.source}
                                            disabled={!editable || saving}
                                            onChange={event => {
                                                const source = event.target.value as typeof input.source;
                                                setRuntimeConfiguration(current => ({
                                                    ...current,
                                                    inputs: current.inputs.map((value, valueIndex) => (
                                                        valueIndex === index ? {
                                                            name: value.name,
                                                            source,
                                                            required: value.required,
                                                        } : value
                                                    )),
                                                    applicabilityPolicy:
                                                        current.applicabilityPolicy ? {
                                                            ...current.applicabilityPolicy,
                                                            conditions: current
                                                                .applicabilityPolicy.conditions
                                                                .map(condition => condition.inputName
                                                                    === input.name
                                                                    && source === 'PROJECT_REFERENCE' ? {
                                                                        ...condition,
                                                                        operator: 'PRESENT',
                                                                        values: [],
                                                                    } : condition),
                                                        } : undefined,
                                                }));
                                                setDirty(true);
                                                setNotice(null);
                                            }}
                                        >
                                            <option value="TITLE">Заголовок</option>
                                            <option value="DESCRIPTION">Текст сообщения</option>
                                            <option value="LOCALE">Язык</option>
                                            <option value="CAMPAIGN_TYPE">Тип кампании</option>
                                            <option value="CAMPAIGN_CONTEXT">Контекст кампании</option>
                                            <option value="PROJECT_REFERENCE">Справочник проекта</option>
                                        </Select>
                                    </Field>
                                    {input.source === 'PROJECT_REFERENCE' && (
                                        <ProjectReferenceFields
                                            projectId={projectId}
                                            input={input}
                                            index={index}
                                            editable={editable}
                                            saving={saving}
                                            onChange={value => {
                                                setRuntimeConfiguration(current => ({
                                                    ...current,
                                                    inputs: current.inputs.map((candidate, valueIndex) => (
                                                        valueIndex === index ? value : candidate
                                                    )),
                                                }));
                                                setDirty(true);
                                                setNotice(null);
                                            }}
                                        />
                                    )}
                                    <Field label="Обязательность">
                                        <Select
                                            aria-label={`Обязательность входной переменной ${index + 1}`}
                                            value={input.required ? 'REQUIRED' : 'OPTIONAL'}
                                            disabled={!editable || saving}
                                            onChange={event => {
                                                setRuntimeConfiguration(current => ({
                                                    ...current,
                                                    inputs: current.inputs.map((value, valueIndex) => (
                                                        valueIndex === index ? {
                                                            ...value,
                                                            required: event.target.value === 'REQUIRED',
                                                        } : value
                                                    )),
                                                }));
                                                setDirty(true);
                                                setNotice(null);
                                            }}
                                        >
                                            <option value="REQUIRED">Обязательно</option>
                                            <option value="OPTIONAL">Необязательно</option>
                                        </Select>
                                    </Field>
                                        </div>
                                    </article>
                                ))}
                                </div>
                                <Button
                                    className={styles.inputValueAddButton}
                                    disabled={!editable || saving}
                                    onClick={() => {
                                        setRuntimeConfiguration(current => ({
                                            ...current,
                                            inputs: [...current.inputs, {
                                                name: `input_${current.inputs.length + 1}`,
                                                source: 'DESCRIPTION',
                                                required: false,
                                            }],
                                        }));
                                        setDirty(true);
                                        setNotice(null);
                                    }}
                                >
                                    Добавить входное значение
                                </Button>
                            </section>

                            {(selectedPrompt?.lintIssues.length ?? 0) > 0 && (
                                <div className={styles.peekLint} aria-live="polite">
                                    <Text weight="semibold">Результат проверки prompt</Text>
                                    <ul>
                                        {selectedPrompt!.lintIssues.map((issue, index) => (
                                            <li key={`${issue.slot}-${issue.code}-${index}`}>
                                                <strong>
                                                    Prompt, строка {issue.line}
                                                </strong>
                                                <span>{issue.message}</span>
                                            </li>
                                        ))}
                                    </ul>
                                </div>
                            )}

                            {editing && dirty && (
                                <div className={styles.peekPromptActions}>
                                    <Button
                                        appearance="primary"
                                        icon={<Save20Regular/>}
                                        disabled={!editable || !dirty || saving || promptInvalid}
                                        onClick={() => {
                                            void save();
                                        }}
                                    >
                                        {saving
                                            ? 'Создаём версию…'
                                            : firstVersionMode
                                                ? 'Сохранить первую версию'
                                                : 'Сохранить как новую версию'}
                                    </Button>
                                    <Button
                                        disabled={saving}
                                        onClick={() => {
                                            if (selectedPrompt) reset(selectedPrompt);
                                            else {
                                                setPromptTemplate(emptyPrompt);
                                                setModelBinding(defaultBinding);
                                                setModelConfiguration(defaultModelConfiguration);
                                                setRuntimeConfiguration(defaultRuntimeConfiguration);
                                                setDirty(false);
                                                setError(null);
                                                setNotice(null);
                                            }
                                        }}
                                    >
                                        Отменить изменения
                                    </Button>
                                </div>
                            )}

                            {currentPrompt.data && !selectedIsCurrent && (
                                <details className={styles.peekCompiled}>
                                    <summary>Сравнить с текущей версией</summary>
                                    <div className={styles.promptComparison}>
                                        <div>
                                            <Text weight="semibold">Выбранная · v{selectedPrompt.version}</Text>
                                            <pre>{selectedPrompt.promptTemplate}</pre>
                                        </div>
                                        <div>
                                            <Text weight="semibold">Текущая ·
                                                v{currentPrompt.data.resource.version}</Text>
                                            <pre>{currentPrompt.data.resource.promptTemplate}</pre>
                                        </div>
                                    </div>
                                </details>
                            )}

                        </>
                    )}

                </>
            )}

            {notice && <MessageBar intent="success"><MessageBarBody>{notice}</MessageBarBody></MessageBar>}
            {error && <MessageBar intent="error"><MessageBarBody>{error}</MessageBarBody></MessageBar>}
        </section>
    );
};
