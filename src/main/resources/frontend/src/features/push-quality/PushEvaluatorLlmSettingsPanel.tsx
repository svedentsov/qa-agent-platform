import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import React, { type FormEvent, useEffect, useMemo, useState } from 'react';
import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushField,
  PushInput,
  PushPageState,
  PushSelect,
  PushStatusBadge,
} from './PushQualityPlatformUi';
import {
  inheritPushProjectLlmSettings,
  listPushAvailableLlmModels,
  readPushEvaluatorLlmSettings,
  readPushProjectLlmSettings,
  updatePushEvaluatorLlmSettings,
  updatePushProjectLlmSettings,
  type PushAvailableLlmModel,
  type PushAvailableLlmModels,
  PushLlmSettingsApiError,
  type PushLlmSettingsSource,
  type PushLlmSettingsValues,
} from './pushEvaluatorLlmSettingsApi';
import { pushErrorText } from './pushQualityLabels';
import { pushIdentityQuery } from './pushQualityQueryKeys';
import styles from './PushEvaluatorLlmSettingsPanel.module.css';

type Draft = { modelName: string; temperature: string };
type ParsedTemperature = { value: number | null; error: string };

const EMPTY_DRAFT: Draft = { modelName: '', temperature: '' };

const sourceLabel = (source: PushLlmSettingsSource): string => (
  source === 'EVALUATOR_OVERRIDE' ? 'Настройки проверки'
    : source === 'PROJECT_DEFAULT' ? 'Настройки проекта'
      : 'Системные значения'
);

const formatTemperature = (value: number): string => String(value).replace('.', ',');

const formatDateTime = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit', second: '2-digit',
}).format(new Date(value));

const draftFrom = (value: PushLlmSettingsValues): Draft => ({
  modelName: value.modelName,
  temperature: formatTemperature(value.temperature),
});

const parseTemperature = (raw: string, capabilities?: PushAvailableLlmModels): ParsedTemperature => {
  const normalized = raw.trim().replace(',', '.');
  const maximumFractionDigits = capabilities?.maximumFractionDigits ?? 4;
  if (!new RegExp(`^\\d+(?:\\.\\d{1,${maximumFractionDigits}})?$`).test(normalized)) {
    return { value: null, error: `Введите число не более чем с ${maximumFractionDigits} знаками после запятой.` };
  }
  const value = Number(normalized);
  const minimum = capabilities?.minimumTemperature ?? 0;
  const maximum = capabilities?.maximumTemperature ?? 2;
  if (!Number.isFinite(value) || value < minimum || value > maximum) {
    return { value: null, error: `Допустимое значение: от ${formatTemperature(minimum)} до ${formatTemperature(maximum)}.` };
  }
  return { value, error: '' };
};

const modelDescription = (model: PushAvailableLlmModel): string => [
  model.provider,
  model.parameterSize,
  model.quantization,
].filter(Boolean).join(' · ');

const isRevisionConflict = (error: unknown): error is PushLlmSettingsApiError => (
  error instanceof PushLlmSettingsApiError && error.status === 409
);

const SettingsFields: React.FC<{
  prefix: string;
  draft: Draft;
  models: PushAvailableLlmModel[];
  modelsLoaded: boolean;
  capabilities?: PushAvailableLlmModels;
  disabled: boolean;
  onChange: (value: Draft) => void;
}> = ({ prefix, draft, models, modelsLoaded, capabilities, disabled, onChange }) => {
  const modelAvailable = !modelsLoaded || models.some(model => model.modelName === draft.modelName);
  const temperature = parseTemperature(draft.temperature, capabilities);
  const options = useMemo(() => {
    if (!draft.modelName || models.some(model => model.modelName === draft.modelName)) return models;
    return [{ provider: 'OLLAMA' as const, modelName: draft.modelName, digest: null, family: null,
      parameterSize: null, quantization: null }, ...models];
  }, [draft.modelName, models]);
  return <div className={styles.fields}>
    <PushField label="Модель" required validationState={modelAvailable ? 'none' : 'warning'}
      validationMessage={modelAvailable ? undefined : 'Сохранённая модель сейчас недоступна. Выберите доступную модель.'}>
      <PushSelect id={`${prefix}-model`} value={draft.modelName} disabled={disabled}
        onChange={(_, data) => onChange({ ...draft, modelName: data.value })}>
        {!draft.modelName && <option value="">Выберите модель</option>}
        {options.map(model => <option key={model.modelName} value={model.modelName}
          disabled={modelsLoaded && !models.some(candidate => candidate.modelName === model.modelName)}>
          {model.modelName}{modelDescription(model) ? ` — ${modelDescription(model)}` : ''}
          {modelsLoaded && !models.some(candidate => candidate.modelName === model.modelName) ? ' — недоступна' : ''}
        </option>)}
      </PushSelect>
    </PushField>
    <PushField label="Температура" required
      hint="Чем выше значение, тем вариативнее ответы. Ноль уменьшает вариативность, но не гарантирует полную повторяемость."
      validationState={temperature.error ? 'error' : 'none'} validationMessage={temperature.error || undefined}>
      <PushInput id={`${prefix}-temperature`} type="text" inputMode="decimal" autoComplete="off"
        value={draft.temperature} disabled={disabled} placeholder="0,2"
        onChange={(_, data) => onChange({ ...draft, temperature: data.value })} />
    </PushField>
  </div>;
};

export type PushEvaluatorLlmSettingsPanelProps = {
  projectId: string;
  evaluatorCode: string;
  active: boolean;
  canEdit: boolean;
  onDirtyChange?: (dirty: boolean) => void;
};

export const PushEvaluatorLlmSettingsPanel: React.FC<PushEvaluatorLlmSettingsPanelProps> = ({
  projectId,
  evaluatorCode,
  active,
  canEdit,
  onDirtyChange,
}) => {
  const queryClient = useQueryClient();
  const projectKey = useMemo(() => ['push-quality', 'llm-settings', 'project', projectId] as const, [projectId]);
  const evaluatorKey = useMemo(() => ['push-quality', 'llm-settings', 'evaluator', projectId, evaluatorCode] as const,
    [evaluatorCode, projectId]);
  const modelsKey = useMemo(() => ['push-quality', 'llm-settings', 'models', projectId] as const, [projectId]);
  const project = useQuery({ queryKey: projectKey,
    queryFn: ({ signal }) => readPushProjectLlmSettings(projectId, signal), enabled: active, retry: false, ...pushIdentityQuery });
  const evaluator = useQuery({ queryKey: evaluatorKey,
    queryFn: ({ signal }) => readPushEvaluatorLlmSettings(projectId, evaluatorCode, signal), enabled: active, retry: false, ...pushIdentityQuery });
  const models = useQuery({ queryKey: modelsKey,
    queryFn: ({ signal }) => listPushAvailableLlmModels(projectId, signal), enabled: active, retry: false, ...pushIdentityQuery });
  const [projectDraft, setProjectDraft] = useState<Draft>(EMPTY_DRAFT);
  const [evaluatorDraft, setEvaluatorDraft] = useState<Draft>(EMPTY_DRAFT);
  const [projectDirty, setProjectDirty] = useState(false);
  const [evaluatorDirty, setEvaluatorDirty] = useState(false);
  const [conflict, setConflict] = useState<'project' | 'evaluator' | null>(null);
  const [notice, setNotice] = useState('');

  useEffect(() => {
    if (project.data && !projectDirty) setProjectDraft(draftFrom(project.data.effective));
  }, [project.data, projectDirty]);
  useEffect(() => {
    if (evaluator.data && !evaluatorDirty) setEvaluatorDraft(draftFrom(evaluator.data.resolved.values));
  }, [evaluator.data, evaluatorDirty]);
  useEffect(() => {
    onDirtyChange?.(projectDirty || evaluatorDirty);
  }, [evaluatorDirty, onDirtyChange, projectDirty]);

  const available = models.data?.models ?? [];
  const projectTemperature = parseTemperature(projectDraft.temperature, models.data);
  const evaluatorTemperature = parseTemperature(evaluatorDraft.temperature, models.data);
  const projectModelAvailable = models.isSuccess && available.some(model => model.modelName === projectDraft.modelName);
  const evaluatorModelAvailable = models.isSuccess && available.some(model => model.modelName === evaluatorDraft.modelName);

  const refreshEvaluator = async () => {
    await queryClient.invalidateQueries({ queryKey: evaluatorKey });
  };
  const saveProject = useMutation({
    mutationFn: () => updatePushProjectLlmSettings(projectId, {
      expectedRevision: project.data!.expectedRevision,
      modelName: projectDraft.modelName,
      temperature: projectTemperature.value!,
    }),
    onSuccess: async value => {
      queryClient.setQueryData(projectKey, value);
      setProjectDraft(draftFrom(value.effective));
      setProjectDirty(false);
      setConflict(null);
      setNotice('Общие настройки проекта сохранены. Они применятся только к новым запускам наследующих проверок.');
      await refreshEvaluator();
    },
    onError: error => {
      if (isRevisionConflict(error)) setConflict('project');
    },
  });
  const saveEvaluator = useMutation({
    mutationFn: () => updatePushEvaluatorLlmSettings(projectId, evaluatorCode, {
      expectedRevision: evaluator.data!.expectedRevision,
      modelName: evaluatorDraft.modelName,
      temperature: evaluatorTemperature.value!,
    }),
    onSuccess: value => {
      queryClient.setQueryData(evaluatorKey, value);
      setEvaluatorDraft(draftFrom(value.resolved.values));
      setEvaluatorDirty(false);
      setConflict(null);
      setNotice('Настройки проверки сохранены. Они применятся только к её новым запускам.');
    },
    onError: error => {
      if (isRevisionConflict(error)) setConflict('evaluator');
    },
  });
  const inherit = useMutation({
    mutationFn: () => inheritPushProjectLlmSettings(projectId, evaluatorCode, evaluator.data!.expectedRevision),
    onSuccess: value => {
      queryClient.setQueryData(evaluatorKey, value);
      setEvaluatorDraft(draftFrom(value.resolved.values));
      setEvaluatorDirty(false);
      setConflict(null);
      setNotice('Проверка снова использует настройки проекта. Уже начатые запуски не изменены.');
    },
    onError: error => {
      if (isRevisionConflict(error)) setConflict('evaluator');
    },
  });
  const reloadAfterConflict = async () => {
    setNotice('');
    if (conflict === 'project') {
      await Promise.all([project.refetch(), evaluator.refetch()]);
      saveProject.reset();
    } else if (conflict === 'evaluator') {
      await evaluator.refetch();
      saveEvaluator.reset();
      inherit.reset();
    }
    setConflict(null);
  };

  if (!active) return null;
  if (project.isPending || evaluator.isPending) return <div className={styles.root}>
    <PushPageState kind="loading" title="Загружаем настройки модели" />
  </div>;
  if (project.isError || evaluator.isError || !project.data || !evaluator.data) return <div className={styles.root}>
    <PushPageState kind="error" title="Настройки модели недоступны"
      description={pushErrorText(project.error ?? evaluator.error, 'Проверьте доступ к проекту и повторите запрос.')}
      actionLabel="Повторить" onAction={() => void Promise.all([project.refetch(), evaluator.refetch(), models.refetch()])} />
  </div>;

  const effective = evaluator.data.resolved;
  const mutationError = saveProject.error ?? saveEvaluator.error ?? inherit.error;
  const busy = saveProject.isPending || saveEvaluator.isPending || inherit.isPending;
  return <section className={styles.root} aria-labelledby="push-evaluator-llm-settings-title">
    <header className={styles.header}>
      <div>
        <h2 id="push-evaluator-llm-settings-title">Модель и температура</h2>
        <p>Настройки относятся только к проверяемой модели. Golden-конвейер использует отдельные зарегистрированные роли: эта форма их не меняет, а одинаковые модели не выдаются за независимые.</p>
      </div>
      <PushStatusBadge tone={effective.source === 'EVALUATOR_OVERRIDE' ? 'brand' : 'neutral'}>
        {sourceLabel(effective.source)}
      </PushStatusBadge>
    </header>

    <div className={styles.effective} aria-label="Действующие настройки">
      <div><span>Модель</span><strong>{effective.values.modelName}</strong></div>
      <div><span>Температура</span><strong>{formatTemperature(effective.values.temperature)}</strong></div>
      <div><span>Источник настройки</span><strong>{sourceLabel(effective.source)}</strong></div>
      <div><span>Ревизия</span><strong>проект {effective.projectRevision} · проверка {effective.evaluatorRevision}</strong></div>
    </div>

    <PushFeedbackBanner intent="info" title="Применение настроек">
      Изменения применяются только к новым запускам. Активные запуски и их повторы продолжают работу с сохранённым снимком без сброса прогресса. Старые результаты и подтверждения качества не подтверждают новую конфигурацию: создайте для неё отдельный новый запуск.
    </PushFeedbackBanner>
    {!canEdit && <PushFeedbackBanner intent="info" title="Только просмотр">
      Для изменения нужны права редактирования профиля проверок.
    </PushFeedbackBanner>}
    {models.isError && <PushFeedbackBanner intent="warning" title="Список моделей недоступен">
      Сохранённые значения показаны, но изменение отключено до успешной проверки доступных моделей.
    </PushFeedbackBanner>}
    {notice && <PushFeedbackBanner intent="success" title="Готово">{notice}</PushFeedbackBanner>}
    {mutationError && <PushFeedbackBanner intent="error" title={conflict ? 'Настройки изменены в другой сессии' : 'Не удалось сохранить'}>
      {conflict ? <PushFeedbackBody>
        Черновик сохранён в форме. Загрузите актуальную ревизию, затем проверьте значения и повторите сохранение.
        <PushButton appearance="transparent" onClick={() => void reloadAfterConflict()} disabled={busy}>
          Загрузить актуальные настройки
        </PushButton>
      </PushFeedbackBody> : pushErrorText(mutationError, 'Введённые значения сохранены в форме. Повторите запрос.')}
    </PushFeedbackBanner>}

    <div className={styles.cards}>
      <form className={styles.card} onSubmit={(event: FormEvent) => {
        event.preventDefault(); setNotice(''); saveProject.mutate();
      }}>
        <div className={styles.cardHeading}>
          <div><h3>Общие настройки проекта</h3><p>Их наследуют проверки без собственного переопределения.</p></div>
          <PushStatusBadge tone="neutral">{sourceLabel(project.data.source)}</PushStatusBadge>
        </div>
        <SettingsFields prefix="push-project-llm" draft={projectDraft} models={available} modelsLoaded={models.isSuccess}
          capabilities={models.data} disabled={!canEdit || busy || !models.isSuccess}
          onChange={value => {
            setProjectDraft(value); setProjectDirty(true); setNotice(''); saveProject.reset();
            if (conflict === 'project') setConflict(null);
          }} />
        {project.data.configured && <p className={styles.revision}>Сохранено: ревизия {project.data.configured.revision}, {formatDateTime(project.data.configured.changedAt)}</p>}
        {canEdit && <div className={styles.actions}>
          <PushButton type="submit" data-button-height="auto" disabled={!projectDirty || busy || !projectModelAvailable || projectTemperature.value === null}>Сохранить для проекта</PushButton>
          <PushButton appearance="secondary" data-button-height="auto" disabled={!projectDirty || busy} onClick={() => {
            setProjectDraft(draftFrom(project.data.effective)); setProjectDirty(false); saveProject.reset(); setConflict(null);
          }}>Отменить изменения</PushButton>
        </div>}
      </form>

      <form className={styles.card} onSubmit={(event: FormEvent) => {
        event.preventDefault(); setNotice(''); saveEvaluator.mutate();
      }}>
        <div className={styles.cardHeading}>
          <div><h3>Настройки этой проверки</h3><p>Сохранение создаёт явное переопределение только для этого проекта.</p></div>
          <PushStatusBadge tone={effective.source === 'EVALUATOR_OVERRIDE' ? 'brand' : 'neutral'}>
            {effective.source === 'EVALUATOR_OVERRIDE' ? 'Переопределены' : 'Наследуются'}
          </PushStatusBadge>
        </div>
        <SettingsFields prefix="push-evaluator-llm" draft={evaluatorDraft} models={available} modelsLoaded={models.isSuccess}
          capabilities={models.data} disabled={!canEdit || busy || !models.isSuccess}
          onChange={value => {
            setEvaluatorDraft(value); setEvaluatorDirty(true); setNotice(''); saveEvaluator.reset();
            if (conflict === 'evaluator') setConflict(null);
          }} />
        {evaluator.data.override && <p className={styles.revision}>Последняя ревизия: {evaluator.data.override.revision}, {formatDateTime(evaluator.data.override.changedAt)}</p>}
        {canEdit && <div className={styles.actions}>
          <PushButton type="submit" data-button-height="auto" disabled={!evaluatorDirty || busy || !evaluatorModelAvailable || evaluatorTemperature.value === null}>Сохранить для проверки</PushButton>
          <PushButton appearance="secondary" data-button-height="auto" disabled={!evaluatorDirty || busy} onClick={() => {
            setEvaluatorDraft(draftFrom(effective.values)); setEvaluatorDirty(false); saveEvaluator.reset(); setConflict(null);
          }}>Отменить изменения</PushButton>
          {evaluator.data.override?.active && <PushButton appearance="subtle" data-button-height="auto" disabled={busy}
            onClick={() => { setNotice(''); inherit.mutate(); }}>Использовать настройки проекта</PushButton>}
        </div>}
      </form>
    </div>
  </section>;
};
