import { Fragment, useEffect, useMemo, useState } from 'react';
import type { ReactNode } from 'react';
import toast from 'react-hot-toast';
import {
  AlertTriangle,
  Bot,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Circle,
  Clock3,
  Eye,
  FileJson,
  List,
  Play,
  RefreshCw,
  Save,
  ShieldCheck,
  Workflow,
  X,
  Zap,
} from 'lucide-react';
import { useRouter } from '../../../../hooks/useRouter';
import {
  useCreateScenarioDraft,
  useLaunchScenario,
  useRebuildScenarioRunSteps,
  useScenarioBuilderDraft,
  useScenarioBuilderWorkspace,
  useScenarioEstimate,
  useScenarioPreview,
  useScenarioRuntimeAudit,
  useScenarioRunDiagnostics,
  useScenarioRunSteps,
  useScenarioRunStepStream,
  useUpdateScenarioDraft,
} from '../hooks/useScenarioBuilderQueries';
import {
  ScenarioBuilderDraftRequest,
  ScenarioBuilderEstimateResponse,
  ScenarioBuilderPipelineStep,
  ScenarioBuilderPreviewResponse,
  ScenarioBuilderRunDiagnosticsResponse,
  ScenarioBuilderRuntimeIntegrityAuditResponse,
  ScenarioBuilderWorkspaceResponse,
} from '../types';
import styles from '../styles/ScenarioBuilderPage.module.css';

type DataBlockKey = 'testDataConfig' | 'edgeCasesConfig' | 'negativeScenariosConfig' | 'loadRunConfig' | 'traceCheckConfig';

const qualityDefaultFor = (workspace: ScenarioBuilderWorkspaceResponse | undefined, checkType: string): number => {
  const defaults = workspace?.qualityThresholdDefaults;
  if (!defaults) return 90;
  return defaults[checkType as keyof typeof defaults] ?? defaults.functional ?? 90;
};

const defaultForm = (workspace?: ScenarioBuilderWorkspaceResponse): ScenarioBuilderDraftRequest => {
  const dataset = workspace?.datasets[0];
  const agent = workspace?.agents[0];
  const model = workspace?.models.find((item) => item.available);
  const promptVersion = workspace?.promptVersions.find((item) => item.active) ?? workspace?.promptVersions[0];
  const checkType = workspace?.checkTypes[0]?.value ?? 'functional';
  return {
    packageCode: dataset?.packageCode,
    name: '',
    goal: '',
    agentId: agent?.id ?? '',
    agentLevel: agent?.level ?? workspace?.agentLevels[0]?.value ?? '',
    promptVersionId: promptVersion?.id ?? '',
    modelId: model?.id ?? '',
    datasetId: dataset?.id ?? null,
    knowledgeSourceId: null,
    checkType,
    qualityThreshold: qualityDefaultFor(workspace, checkType),
    expectedJsonSchemaName: '',
    successCriteria: '',
    requireHumanApproval: false,
    saveArtifacts: true,
    compareWithBaseline: false,
    testDataConfig: { exampleCount: dataset?.sampleCount ?? 0 },
    edgeCasesConfig: { enabled: false, exampleCount: 0 },
    negativeScenariosConfig: { enabled: false, exampleCount: 0 },
    loadRunConfig: { enabled: false, parallelism: 1 },
    traceCheckConfig: { enabled: false },
    pipelineConfig: {},
  };
};

const formatMoney = (value?: number | null): string => `~ ${(value ?? 0).toFixed(2)} долл. США`.replace('.', ',');
const formatCompact = (value?: number | null): string => {
  const safe = value ?? 0;
  if (safe >= 1_000_000) return `~ ${(safe / 1_000_000).toFixed(1).replace('.', ',')} млн`;
  if (safe >= 1_000) return `~ ${(safe / 1_000).toFixed(1).replace('.', ',')} тыс.`;
  return `~ ${safe}`;
};

const clampNumber = (value: number, min: number, max?: number): number => {
  if (!Number.isFinite(value)) return min;
  const lowerBounded = Math.max(min, Math.round(value));
  return typeof max === 'number' ? Math.min(max, lowerBounded) : lowerBounded;
};

const statusIcon = (status: string) => {
  if (status === 'DONE') return <CheckCircle2 size={18} />;
  if (status === 'FAILED') return <AlertTriangle size={18} />;
  if (status === 'RUNNING') return <RefreshCw size={18} className={styles.spinner} />;
  if (status === 'SKIPPED') return <Circle size={18} />;
  return <Circle size={18} />;
};

const severityClass = (severity: string): string => {
  if (severity === 'HIGH') return styles.severityHigh;
  if (severity === 'MEDIUM') return styles.severityMedium;
  return styles.severityLow;
};

const severityLabel = (severity: string): string => {
  if (severity === 'HIGH') return 'Высокий';
  if (severity === 'MEDIUM') return 'Средний';
  return 'Низкий';
};

const gateLabel = (status?: string | null): string => {
  if (status === 'PASSED') return 'Пройден';
  if (status === 'WARNING') return 'Есть предупреждения';
  if (status === 'FAILED') return 'Не пройден';
  return 'Нет данных';
};

const gateClass = (status?: string | null): string => {
  if (status === 'PASSED') return styles.gatePassed;
  if (status === 'WARNING') return styles.gateWarning;
  if (status === 'FAILED') return styles.gateFailed;
  return styles.gateUnknown;
};

const percentLabel = (value?: number | null): string => `${Math.round(value ?? 0)}%`;

const streamStatusLabel = (status?: string | null): string => {
  if (status === 'live') return 'live';
  if (status === 'reconnect') return 'reconnect';
  if (status === 'fallback') return 'fallback';
  return 'idle';
};

const formatTime = (value?: string | null): string => {
  if (!value) return 'нет обновлений';
  return new Intl.DateTimeFormat('ru-RU', {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).format(new Date(value));
};

export const ScenarioBuilderPage = () => {
  const { navigate, search } = useRouter();
  const draftIdFromUrl = new URLSearchParams(search).get('draftId');
  const workspaceQuery = useScenarioBuilderWorkspace();
  const draftQuery = useScenarioBuilderDraft(draftIdFromUrl);
  const createDraftMutation = useCreateScenarioDraft();
  const updateDraftMutation = useUpdateScenarioDraft();
  const previewMutation = useScenarioPreview();
  const estimateMutation = useScenarioEstimate();
  const launchMutation = useLaunchScenario();
  const rebuildMutation = useRebuildScenarioRunSteps();
  const [form, setForm] = useState<ScenarioBuilderDraftRequest>(() => defaultForm());
  const [hydrated, setHydrated] = useState(false);
  const [currentDraftId, setCurrentDraftId] = useState<string | null>(draftIdFromUrl);
  const [expandedBlock, setExpandedBlock] = useState<DataBlockKey | null>(null);
  const [launchedRunId, setLaunchedRunId] = useState<string | null>(null);
  const [launchedInspectorUrl, setLaunchedInspectorUrl] = useState<string | null>(null);
  const [showClientErrors, setShowClientErrors] = useState(false);
  const stepStream = useScenarioRunStepStream(launchedRunId);
  const runStepsQuery = useScenarioRunSteps(launchedRunId, stepStream.connected);
  const diagnosticsQuery = useScenarioRunDiagnostics(launchedRunId);
  const auditQuery = useScenarioRuntimeAudit({ projectId: form.projectId ?? null, limit: 10 }, Boolean(workspaceQuery.data));

  useEffect(() => {
    if (draftQuery.data) {
      setForm({ ...defaultForm(workspaceQuery.data), ...draftQuery.data });
      setCurrentDraftId(draftQuery.data.draftId);
      setHydrated(true);
      return;
    }
    if (!draftIdFromUrl && workspaceQuery.data && !hydrated) {
      setForm(defaultForm(workspaceQuery.data));
      setHydrated(true);
    }
  }, [draftIdFromUrl, draftQuery.data, hydrated, workspaceQuery.data]);

  const payload = useMemo<ScenarioBuilderDraftRequest>(() => ({ ...form, draftId: currentDraftId }), [currentDraftId, form]);
  const payloadKey = useMemo(() => JSON.stringify(payload), [payload]);

  useEffect(() => {
    if (!workspaceQuery.data || !hydrated) {
      return undefined;
    }
    const timer = window.setTimeout(() => {
      previewMutation.mutate(payload);
      estimateMutation.mutate(payload);
    }, 350);
    return () => window.clearTimeout(timer);
  }, [hydrated, payloadKey, workspaceQuery.data]);

  const workspace = workspaceQuery.data;
  const preview = previewMutation.data ?? draftQuery.data?.preview;
  const estimate = estimateMutation.data ?? draftQuery.data?.estimate;
  const actualPipeline = runStepsQuery.data ?? launchMutation.data?.steps ?? (launchedRunId ? [] : workspace?.defaultPipelineSteps ?? []);
  const expectedPipeline = launchedRunId
    ? diagnosticsQuery.data?.expectedSteps ?? launchMutation.data?.plannedSteps ?? workspace?.defaultPipelineSteps ?? []
    : workspace?.defaultPipelineSteps ?? [];
  const diagnostics = diagnosticsQuery.data ?? launchMutation.data?.diagnostics;
  const runtimeReason = diagnostics?.qualityGate?.message ?? (
    launchedRunId ? `Статус потока: ${streamStatusLabel(stepStream.status)}, последнее обновление: ${formatTime(stepStream.lastUpdatedAt)}.` : null
  );
  const clientErrors = useMemo(() => {
    const errors: string[] = [];
    if (!form.name || form.name.trim().length < 3) errors.push('Укажите название сценария.');
    if (!form.goal || form.goal.trim().length < 20) errors.push('Опишите цель проверки подробнее.');
    if (!form.agentId) errors.push('Выберите агента.');
    if (!form.modelId) errors.push('Выберите модель.');
    if (!form.datasetId && !form.packageCode) errors.push('Выберите датасет.');
    if (!form.successCriteria || form.successCriteria.trim().length < 20) errors.push('Заполните критерии успеха.');
    return errors;
  }, [form]);

  const updateField = <K extends keyof ScenarioBuilderDraftRequest>(field: K, value: ScenarioBuilderDraftRequest[K]) => {
    setForm((current) => ({ ...current, [field]: value }));
  };

  const updateConfig = (field: DataBlockKey, key: string, value: unknown) => {
    setForm((current) => ({
      ...current,
      [field]: {
        ...((current[field] as Record<string, unknown> | undefined) ?? {}),
        [key]: value,
      },
    }));
  };

  const selectDataset = (datasetId: string) => {
    const dataset = workspace?.datasets.find((item) => item.id === datasetId);
    setForm((current) => ({
      ...current,
      datasetId: dataset?.id ?? null,
      packageCode: dataset?.packageCode ?? null,
      testDataConfig: {
        ...current.testDataConfig,
        exampleCount: dataset?.sampleCount ?? 0,
      },
    }));
  };

  const saveDraft = async () => {
    try {
      const saved = currentDraftId
        ? await updateDraftMutation.mutateAsync({ draftId: currentDraftId, payload })
        : await createDraftMutation.mutateAsync(payload);
      setCurrentDraftId(saved.draftId);
      toast.success('Черновик сценария сохранен');
      navigate(`/agentops/scenarios/new?draftId=${encodeURIComponent(saved.draftId)}`);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Не удалось сохранить черновик');
    }
  };

  const launch = async () => {
    setShowClientErrors(true);
    if (clientErrors.length > 0) {
      toast.error(clientErrors[0]);
      return;
    }
    try {
      const response = await launchMutation.mutateAsync(payload);
      setCurrentDraftId(response.draftId);
      setLaunchedRunId(response.runId);
      setLaunchedInspectorUrl(response.inspectorUrl ?? `/agentops/run-inspector?runId=${encodeURIComponent(response.runId)}`);
      setShowClientErrors(false);
      toast.success('Сценарий сохранен и запущен');
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Не удалось запустить сценарий');
    }
  };

  if (workspaceQuery.isLoading && !workspace) {
    return (
      <main className={styles.page}>
        <div className={styles.banner}>
          <span>Загружаем рабочую область конструктора сценариев...</span>
          <RefreshCw size={18} className={styles.spinner} />
        </div>
      </main>
    );
  }

  return (
    <main className={styles.page}>
      <header className={styles.header}>
        <div>
          <nav className={styles.breadcrumbs} aria-label="Навигация сценария">
            <a href="/ai-agent-testing/scenarios">Сценарии проверок</a>
            <ChevronRight size={15} className={styles.breadcrumbSeparator} />
            <a href="/ai-agent-testing/scenarios">Мои сценарии</a>
            <ChevronRight size={15} className={styles.breadcrumbSeparator} />
            <span>Новый сценарий</span>
          </nav>
          <h1 className={styles.title}>Новый сценарий проверки AI-агента</h1>
          <p className={styles.subtitle}>
            Настройте сценарий тестирования, выберите данные и параметры проверки. Сохраните и запустите проверку.
          </p>
        </div>
        <div className={styles.actions}>
          <button type="button" className={styles.secondaryButton} onClick={() => navigate('/ai-agent-testing/scenarios')}>
            <X size={16} />
            Отмена
          </button>
          <button
            type="button"
            className={styles.secondaryButton}
            onClick={() => void saveDraft()}
            disabled={createDraftMutation.isPending || updateDraftMutation.isPending}
          >
            <Save size={16} />
            Сохранить черновик
          </button>
          <button type="button" className={styles.primaryButton} onClick={() => void launch()} disabled={launchMutation.isPending}>
            {launchMutation.isPending ? <RefreshCw size={16} className={styles.spinner} /> : <Play size={16} />}
            Сохранить и запустить
          </button>
        </div>
      </header>

      {launchedRunId ? (
        <div className={styles.banner}>
          <span className={styles.bannerText}>
            <strong>Проверка запущена: {launchedRunId}</strong>
            <small>
              {runtimeReason} Поток: {streamStatusLabel(stepStream.status)}
              {stepStream.reconnectAttempt > 0 ? `, попытка ${stepStream.reconnectAttempt}` : ''}; последнее обновление: {formatTime(stepStream.lastUpdatedAt)}.
            </small>
          </span>
          <div className={styles.bannerActions}>
            <button type="button" className={styles.ghostButton} onClick={() => navigate(launchedInspectorUrl ?? `/agentops/run-inspector?runId=${launchedRunId}`)}>
              Открыть инспектор
            </button>
            <button
              type="button"
              className={styles.ghostButton}
              onClick={() => void rebuildMutation.mutateAsync(launchedRunId).then(() => toast.success('Pipeline перестроен из runtime-событий')).catch(() => toast.error('Не удалось перестроить pipeline'))}
              disabled={rebuildMutation.isPending}
            >
              {rebuildMutation.isPending ? <RefreshCw size={15} className={styles.spinner} /> : <RefreshCw size={15} />}
              Перестроить pipeline
            </button>
          </div>
        </div>
      ) : null}

      {showClientErrors && clientErrors.length > 0 ? (
        <div className={`${styles.banner} ${styles.errorBanner}`} role="alert">
          <ul className={styles.errorList}>
            {clientErrors.map((error) => <li key={error}>{error}</li>)}
          </ul>
        </div>
      ) : null}

      <div className={styles.layout}>
        <section className={styles.leftColumn}>
          <div className={styles.card}>
            <div className={styles.cardHeader}>
              <h2 className={styles.cardTitle}>Параметры сценария</h2>
            </div>
            <div className={styles.formGrid}>
              <div className={styles.field}>
                <label htmlFor="scenario-name">Название сценария <span className={styles.required}>*</span></label>
                <input id="scenario-name" className={styles.input} value={form.name ?? ''} onChange={(event) => updateField('name', event.target.value)} />
              </div>
              <div className={styles.wideField} style={{ gridColumn: 'span 2' }}>
                <label htmlFor="scenario-goal">Цель проверки <span className={styles.required}>*</span></label>
                <textarea
                  id="scenario-goal"
                  className={`${styles.textarea} ${styles.goalTextarea}`}
                  value={form.goal ?? ''}
                  onChange={(event) => updateField('goal', event.target.value)}
                />
                <span className={styles.counter}>{(form.goal ?? '').length} / {workspace?.limits.maxGoalLength ?? 1000}</span>
              </div>

              <div className={styles.field}>
                <label htmlFor="scenario-agent">Выбрать агента <span className={styles.required}>*</span></label>
                <select id="scenario-agent" className={styles.select} value={form.agentId ?? ''} onChange={(event) => updateField('agentId', event.target.value)}>
                  <option value="">Не выбран</option>
                  {workspace?.agents.map((agent) => <option key={agent.id} value={agent.id}>{agent.name}</option>)}
                </select>
              </div>
              <div className={styles.field}>
                <label htmlFor="scenario-level">Уровень агента</label>
                <select id="scenario-level" className={styles.select} value={form.agentLevel ?? 'L3'} onChange={(event) => updateField('agentLevel', event.target.value)}>
                  {workspace?.agentLevels.map((level) => <option key={level.value} value={level.value}>{level.label}</option>)}
                </select>
              </div>
              <div className={styles.field}>
                <label htmlFor="scenario-prompt">Профиль оценки</label>
                <select id="scenario-prompt" className={styles.select} value={form.promptVersionId ?? ''} onChange={(event) => updateField('promptVersionId', event.target.value)}>
                  <option value="">Профиль по умолчанию</option>
                  {workspace?.promptVersions.map((version) => <option key={version.id} value={version.id}>{version.label}</option>)}
                </select>
              </div>

              <div className={styles.field}>
                <label htmlFor="scenario-model">Модель <span className={styles.required}>*</span></label>
                <select id="scenario-model" className={styles.select} value={form.modelId ?? ''} onChange={(event) => updateField('modelId', event.target.value)}>
                  <option value="">Не выбрана</option>
                  {workspace?.models.map((model) => <option key={model.id} value={model.id} disabled={!model.available}>{model.available ? model.name : `${model.name} (недоступна)`}</option>)}
                </select>
              </div>
              <div className={styles.field}>
                <label htmlFor="scenario-dataset">Датасет <span className={styles.required}>*</span></label>
                <select id="scenario-dataset" className={styles.select} value={form.datasetId ?? ''} onChange={(event) => selectDataset(event.target.value)}>
                  <option value="">Не выбран</option>
                  {workspace?.datasets.map((dataset) => <option key={dataset.id} value={dataset.id}>{dataset.name} · {dataset.sampleCount}</option>)}
                </select>
              </div>
              <div className={styles.field}>
                <label htmlFor="scenario-knowledge">Источник знаний</label>
                <select
                  id="scenario-knowledge"
                  className={styles.select}
                  value={form.knowledgeSourceId ?? ''}
                  onChange={(event) => updateField('knowledgeSourceId', event.target.value || null)}
                >
                  <option value="">Не выбран</option>
                  {workspace?.knowledgeSources.map((source) => <option key={source.id} value={source.id}>{source.name}</option>)}
                </select>
              </div>

              <div className={styles.field}>
                <label htmlFor="scenario-check-type">Тип проверки <span className={styles.required}>*</span></label>
                <select id="scenario-check-type" className={styles.select} value={form.checkType ?? 'functional'} onChange={(event) => updateField('checkType', event.target.value)}>
                  {workspace?.checkTypes.map((type) => <option key={type.value} value={type.value}>{type.label}</option>)}
                </select>
              </div>
              <div className={styles.field}>
                <label htmlFor="scenario-threshold">Порог качества <span className={styles.required}>*</span></label>
                <input
                  id="scenario-threshold"
                  className={styles.input}
                  type="number"
                  min={0}
                  max={100}
                  value={form.qualityThreshold ?? 90}
                  onChange={(event) => updateField('qualityThreshold', clampNumber(event.target.valueAsNumber, 0, 100))}
                />
                <span className={styles.fieldHint}>Минимальный общий скор для успеха</span>
              </div>
              <div className={styles.field}>
                <span className={styles.fieldLabel}>Ожидаемый JSON-ответ</span>
                <div className={styles.fileSelector}>
                  <FileJson size={18} />
                  <span>
                    <strong>{form.expectedJsonSchemaName || 'JSON-схема не выбрана'}</strong>
                    <span>{form.expectedJsonSchemaArtifactId ? 'Схема прикреплена' : 'Будет выполнена базовая проверка JSON'}</span>
                  </span>
                  {form.expectedJsonSchemaName ? <Eye size={16} /> : null}
                </div>
              </div>

              <div className={styles.wideField}>
                <label htmlFor="scenario-success">Критерии успеха <span className={styles.required}>*</span></label>
                <textarea
                  id="scenario-success"
                  className={styles.textarea}
                  value={form.successCriteria ?? ''}
                  onChange={(event) => updateField('successCriteria', event.target.value)}
                />
                <span className={styles.counter}>{(form.successCriteria ?? '').length} / {workspace?.limits.maxSuccessCriteriaLength ?? 2000}</span>
              </div>

              <div className={styles.checkboxRow}>
                <label className={styles.checkOption}>
                  <input type="checkbox" checked={Boolean(form.requireHumanApproval)} onChange={(event) => updateField('requireHumanApproval', event.target.checked)} />
                  <strong>Нужно подтверждение человеком</strong>
                  <span>Требовать подтверждение человека при низкой уверенности</span>
                </label>
                <label className={styles.checkOption}>
                  <input type="checkbox" checked={form.saveArtifacts !== false} onChange={(event) => updateField('saveArtifacts', event.target.checked)} />
                  <strong>Сохранять артефакты</strong>
                  <span>Сохранять ответы, трассировки и логи запуска</span>
                </label>
                <label className={styles.checkOption}>
                  <input type="checkbox" checked={Boolean(form.compareWithBaseline)} onChange={(event) => updateField('compareWithBaseline', event.target.checked)} />
                  <strong>Сравнить с базовой версией</strong>
                  <span>Сравнить результаты с выбранным эталонным сценарием</span>
                </label>
              </div>
            </div>
          </div>

          <div className={`${styles.card} ${styles.dataBlocks}`}>
            <DataBlock
              icon={<Zap size={17} />}
              title="Тестовые данные"
              description="Основной набор данных для проверки"
              badge={`${Number(form.testDataConfig?.exampleCount ?? 0)} примеров`}
              ready={Boolean(form.datasetId || form.packageCode)}
              expanded={expandedBlock === 'testDataConfig'}
              onToggle={() => setExpandedBlock(expandedBlock === 'testDataConfig' ? null : 'testDataConfig')}
            >
              <NumberField
                label="Количество примеров"
                value={Number(form.testDataConfig?.exampleCount ?? 0)}
                max={workspace?.limits.maxExamples}
                onChange={(value) => updateConfig('testDataConfig', 'exampleCount', value)}
              />
            </DataBlock>
            <DataBlock
              icon={<ShieldCheck size={17} />}
              title="Граничные случаи"
              description="Пограничные и сложные примеры"
              badge={`${Number(form.edgeCasesConfig?.exampleCount ?? 0)} примеров`}
              ready={Boolean(form.edgeCasesConfig?.enabled)}
              expanded={expandedBlock === 'edgeCasesConfig'}
              onToggle={() => setExpandedBlock(expandedBlock === 'edgeCasesConfig' ? null : 'edgeCasesConfig')}
            >
              <BlockToggle
                checked={Boolean(form.edgeCasesConfig?.enabled)}
                label="Включить граничные случаи"
                description="Добавить отдельный набор пограничных и сложных примеров в сценарий проверки"
                onChange={(checked) => updateConfig('edgeCasesConfig', 'enabled', checked)}
              />
              <NumberField
                label="Количество примеров"
                value={Number(form.edgeCasesConfig?.exampleCount ?? 0)}
                max={workspace?.limits.maxExamples}
                onChange={(value) => updateConfig('edgeCasesConfig', 'exampleCount', value)}
              />
            </DataBlock>
            <DataBlock
              icon={<AlertTriangle size={17} />}
              title="Негативные сценарии"
              description="Некорректные и провокационные запросы"
              badge={`${Number(form.negativeScenariosConfig?.exampleCount ?? 0)} примеров`}
              ready={Boolean(form.negativeScenariosConfig?.enabled)}
              expanded={expandedBlock === 'negativeScenariosConfig'}
              onToggle={() => setExpandedBlock(expandedBlock === 'negativeScenariosConfig' ? null : 'negativeScenariosConfig')}
            >
              <BlockToggle
                checked={Boolean(form.negativeScenariosConfig?.enabled)}
                label="Включить негативные сценарии"
                description="Добавить некорректные и провокационные запросы для проверки устойчивости агента"
                onChange={(checked) => updateConfig('negativeScenariosConfig', 'enabled', checked)}
              />
              <NumberField
                label="Количество примеров"
                value={Number(form.negativeScenariosConfig?.exampleCount ?? 0)}
                max={workspace?.limits.maxExamples}
                onChange={(value) => updateConfig('negativeScenariosConfig', 'exampleCount', value)}
              />
            </DataBlock>
            <DataBlock
              icon={<Clock3 size={17} />}
              title="Нагрузочный прогон"
              description="Стресс-тест и проверка производительности"
              badge="Конфигурация"
              ready={Boolean(form.loadRunConfig?.enabled)}
              expanded={expandedBlock === 'loadRunConfig'}
              onToggle={() => setExpandedBlock(expandedBlock === 'loadRunConfig' ? null : 'loadRunConfig')}
            >
              <BlockToggle
                checked={Boolean(form.loadRunConfig?.enabled)}
                label="Включить нагрузочный прогон"
                description="Проверить устойчивость и скорость ответа агента при параллельных запросах"
                onChange={(checked) => updateConfig('loadRunConfig', 'enabled', checked)}
              />
              <NumberField
                label="Параллельность"
                value={Number(form.loadRunConfig?.parallelism ?? 1)}
                min={1}
                max={workspace?.limits.maxParallelism}
                onChange={(value) => updateConfig('loadRunConfig', 'parallelism', value)}
              />
            </DataBlock>
            <DataBlock
              icon={<Workflow size={17} />}
              title="Проверка трассировки"
              description="Проверка полноты и качества трассировки"
              badge="Конфигурация"
              ready={Boolean(form.traceCheckConfig?.enabled)}
              expanded={expandedBlock === 'traceCheckConfig'}
              onToggle={() => setExpandedBlock(expandedBlock === 'traceCheckConfig' ? null : 'traceCheckConfig')}
            >
              <label className={styles.checkOption}>
                <input type="checkbox" checked={Boolean(form.traceCheckConfig?.enabled)} onChange={(event) => updateConfig('traceCheckConfig', 'enabled', event.target.checked)} />
                <strong>Включить проверку</strong>
                <span>Сохранять и анализировать события трассировки запуска</span>
              </label>
            </DataBlock>
          </div>
        </section>

        <ScenarioFlow
          steps={actualPipeline}
          expectedSteps={expectedPipeline}
          compareWithBaseline={Boolean(form.compareWithBaseline)}
          runtimeMode={Boolean(launchedRunId)}
          loading={runStepsQuery.isFetching}
          liveConnected={stepStream.connected}
          streamStatus={stepStream.status}
          lastUpdatedAt={stepStream.lastUpdatedAt}
          reconnectAttempt={stepStream.reconnectAttempt}
          diagnostics={diagnostics}
          audit={auditQuery.data}
          auditLoading={auditQuery.isLoading}
          onNavigate={navigate}
          onRebuild={launchedRunId ? () => void rebuildMutation.mutateAsync(launchedRunId).then(() => toast.success('Pipeline перестроен из runtime-событий')).catch(() => toast.error('Не удалось перестроить pipeline')) : undefined}
          rebuildPending={rebuildMutation.isPending}
        />
        <PreviewRail preview={preview} estimate={estimate} onOpenRiskMatrix={() => navigate('/agentops/metrics/')} />
      </div>
    </main>
  );
};

const NumberField = ({ label, value, min = 0, max, onChange }: { label: string; value: number; min?: number; max?: number; onChange: (value: number) => void }) => (
  <label className={styles.field}>
    {label}
    <input className={styles.input} type="number" min={min} max={max} value={value} onChange={(event) => onChange(clampNumber(event.target.valueAsNumber, min, max))} />
  </label>
);

const BlockToggle = ({ checked, label, description, onChange }: { checked: boolean; label: string; description: string; onChange: (checked: boolean) => void }) => (
  <label className={styles.checkOption}>
    <input type="checkbox" checked={checked} onChange={(event) => onChange(event.target.checked)} />
    <strong>{label}</strong>
    <span>{description}</span>
  </label>
);

const DataBlock = ({
  icon,
  title,
  description,
  badge,
  ready,
  expanded,
  onToggle,
  children,
}: {
  icon: ReactNode;
  title: string;
  description: string;
  badge: string;
  ready: boolean;
  expanded: boolean;
  onToggle: () => void;
  children: ReactNode;
}) => (
  <>
    <button type="button" className={styles.dataRow} onClick={onToggle}>
      <span className={styles.dataIcon}>{icon}</span>
      <span className={styles.dataText}>
        <strong>{title}</strong>
        <span>{description}</span>
      </span>
      <span className={styles.badge}>{badge}</span>
      <span className={ready ? styles.statusReady : styles.statusPending}>
        {ready ? <CheckCircle2 size={14} /> : <AlertTriangle size={14} />}
        {ready ? 'Готово' : 'Не настроено'}
      </span>
      <ChevronDown size={17} />
    </button>
    {expanded ? <div className={styles.dataConfig}>{children}</div> : null}
  </>
);

const ScenarioFlow = ({
  steps,
  expectedSteps,
  compareWithBaseline,
  runtimeMode,
  loading,
  liveConnected,
  streamStatus,
  lastUpdatedAt,
  reconnectAttempt,
  diagnostics,
  audit,
  auditLoading,
  onNavigate,
  onRebuild,
  rebuildPending,
}: {
  steps: ScenarioBuilderPipelineStep[];
  expectedSteps: ScenarioBuilderPipelineStep[];
  compareWithBaseline: boolean;
  runtimeMode: boolean;
  loading: boolean;
  liveConnected: boolean;
  streamStatus: 'idle' | 'live' | 'reconnect' | 'fallback';
  lastUpdatedAt?: string | null;
  reconnectAttempt: number;
  diagnostics?: ScenarioBuilderRunDiagnosticsResponse;
  audit?: ScenarioBuilderRuntimeIntegrityAuditResponse;
  auditLoading: boolean;
  onNavigate: (path: string) => void;
  onRebuild?: () => void;
  rebuildPending: boolean;
}) => {
  const [flowView, setFlowView] = useState<'flow' | 'list'>('flow');
  const displaySteps = steps.length > 0 ? steps : [];
  const plannedSteps = expectedSteps.length > 0 ? expectedSteps : displaySteps;
  const emptyRuntime = runtimeMode && !loading && displaySteps.length === 0;
  return (
    <section className={styles.flowColumn}>
      <div className={styles.card}>
        <div className={styles.flowHeader}>
          <h2 className={styles.cardTitle}>Поток выполнения сценария</h2>
          <div className={styles.viewSwitch}>
            <span>Вид:</span>
            <button
              type="button"
              className={flowView === 'list' ? styles.smallIconButtonActive : styles.smallIconButton}
              aria-label="Список"
              aria-pressed={flowView === 'list'}
              onClick={() => setFlowView('list')}
            >
              <List size={15} />
            </button>
            <button
              type="button"
              className={flowView === 'flow' ? styles.smallIconButtonActive : styles.smallIconButton}
              aria-label="Поток"
              aria-pressed={flowView === 'flow'}
              onClick={() => setFlowView('flow')}
            >
              <Workflow size={15} />
            </button>
          </div>
        </div>
        {runtimeMode ? (
          <div className={styles.pipelineCompare}>
            <div className={styles.pipelineCompareBlock}>
              <span className={styles.compareLabel}>Плановый контракт</span>
              <strong>{plannedSteps.length} шагов</strong>
              <div className={styles.compareStepGrid}>
                {plannedSteps.map((step) => (
                  <span key={step.stepKey} className={styles.compareStep}>
                    {step.order}. {step.title}
                  </span>
                ))}
              </div>
            </div>
            <div className={styles.pipelineCompareBlock}>
              <span className={styles.compareLabel}>Фактический runtime</span>
              <strong>{displaySteps.length} шагов</strong>
              <div className={styles.compareStepGrid}>
                {displaySteps.length > 0 ? displaySteps.map((step) => (
                  <span key={step.stepKey} className={styles.compareStep}>
                    {step.order}. {step.title} · {step.status}
                  </span>
                )) : <span className={styles.compareStepMuted}>Runtime-шаги еще не сохранены</span>}
              </div>
            </div>
          </div>
        ) : null}
        <div className={styles.flowBody}>
          {emptyRuntime ? (
            <div className={styles.emptyState}>
              Для этого запуска еще нет сохраненных runtime-шагов. Проверьте трассировку запуска или журнал ошибок.
            </div>
          ) : flowView === 'list' ? (
            <ol className={styles.stepList}>
              {displaySteps.map((step) => (
                <li key={step.stepKey} className={styles.stepListItem}>
                  <span className={styles.stepNumber}>{step.order}</span>
                  <span className={styles.stepListText}>
                    <strong>{step.title}</strong>
                    <span>{step.description}</span>
                  </span>
                  <span className={styles.stepListStatus}>{statusIcon(step.status)}</span>
                  <EventChips step={step} compact />
                </li>
              ))}
            </ol>
          ) : (
            displaySteps.map((step, index) => (
              <Fragment key={step.stepKey}>
                <div className={`${styles.stepCard} ${styles[`step${step.colorToken ?? 'blue'}`] ?? ''}`}>
                  <span className={styles.stepNumber}>{step.order}</span>
                  <div className={styles.stepContent}>
                    <h3>{step.title}</h3>
                    <p>{step.description}</p>
                    <span className={styles.stepBadge}>{step.badge}</span>
                    <EventChips step={step} />
                  </div>
                  <span className={styles.stepStatus}>{statusIcon(step.status)}</span>
                </div>
                {index < displaySteps.length - 1 ? <div className={styles.stepConnector} /> : null}
              </Fragment>
            ))
          )}
          <p className={styles.flowFooter}>
            {displaySteps.length} шагов в потоке{compareWithBaseline ? '' : ', эталон пропускается'} · {liveConnected ? 'live' : streamStatusLabel(streamStatus)}
            {reconnectAttempt > 0 ? ` · reconnect ${reconnectAttempt}` : ''} · обновлено: {formatTime(lastUpdatedAt)}
          </p>
        </div>
      </div>
      <RuntimeDiagnosticsPanel
        diagnostics={diagnostics}
        runtimeMode={runtimeMode}
        loading={loading}
        onNavigate={onNavigate}
        onRebuild={onRebuild}
        rebuildPending={rebuildPending}
      />
      <RuntimeAuditPanel audit={audit} loading={auditLoading} onNavigate={onNavigate} />
    </section>
  );
};

const EventChips = ({ step, compact = false }: { step: ScenarioBuilderPipelineStep; compact?: boolean }) => {
  const expected = step.expectedEventTypes ?? [];
  const actual = step.actualEventTypes ?? [];
  const missing = step.missingEventTypes ?? expected.filter((eventType) => !actual.includes(eventType));
  if (expected.length === 0 && actual.length === 0 && missing.length === 0) {
    return null;
  }
  return (
    <div className={compact ? styles.eventChipsCompact : styles.eventChips}>
      {expected.slice(0, compact ? 2 : 4).map((eventType) => (
        <span key={`expected-${step.stepKey}-${eventType}`} className={styles.expectedChip}>ожид.: {eventType}</span>
      ))}
      {actual.slice(0, compact ? 2 : 4).map((eventType) => (
        <span key={`actual-${step.stepKey}-${eventType}`} className={styles.actualChip}>факт: {eventType}</span>
      ))}
      {missing.slice(0, compact ? 2 : 4).map((eventType) => (
        <span key={`missing-${step.stepKey}-${eventType}`} className={styles.missingChip}>нет: {eventType}</span>
      ))}
    </div>
  );
};

const RuntimeDiagnosticsPanel = ({
  diagnostics,
  runtimeMode,
  loading,
  onNavigate,
  onRebuild,
  rebuildPending,
}: {
  diagnostics?: ScenarioBuilderRunDiagnosticsResponse;
  runtimeMode: boolean;
  loading: boolean;
  onNavigate: (path: string) => void;
  onRebuild?: () => void;
  rebuildPending: boolean;
}) => {
  if (!runtimeMode) {
    return null;
  }
  const gate = diagnostics?.qualityGate;
  const completeness = diagnostics?.completeness;
  const issues = diagnostics?.issues ?? [];
  return (
    <div className={`${styles.card} ${styles.diagnosticsCard}`}>
      <div className={styles.diagnosticsHeader}>
        <h2 className={styles.cardTitle}>Диагностика runtime-данных</h2>
        <span className={gateClass(gate?.status)}>{loading && !diagnostics ? 'Загрузка' : gateLabel(gate?.status)}</span>
      </div>
      <div className={styles.diagnosticsMetrics}>
        <div className={styles.diagnosticsMetric}>
          <span>Полнота трассировки</span>
          <strong>{percentLabel(completeness?.traceCompletenessPercent)}</strong>
        </div>
        <div className={styles.diagnosticsMetric}>
          <span>Runtime-события</span>
          <strong>{completeness?.traceEventCount ?? 0}</strong>
        </div>
        <div className={styles.diagnosticsMetric}>
          <span>Evidence-связи</span>
          <strong>{completeness?.evidenceLinkCount ?? 0}</strong>
        </div>
        <div className={styles.diagnosticsMetric}>
          <span>Вне контракта</span>
          <strong>{completeness?.unknownEventCount ?? 0}</strong>
        </div>
      </div>
      <p className={styles.diagnosticsMessage}>{gate?.message ?? 'Диагностика появится после получения runtime-данных запуска.'}</p>
      {issues.length > 0 ? (
        <div className={styles.issueList}>
          {issues.slice(0, 4).map((issue) => (
            <div key={`${issue.code}-${issue.relatedObject}`} className={styles.issueItem}>
              <span className={severityClass(issue.severity)}>{severityLabel(issue.severity)}</span>
              <span>
                <strong>{issue.message}</strong>
                <small>
                  {issue.owner ? `${issue.owner} · ` : ''}{issue.priority ? `${issue.priority} · ` : ''}{issue.action}
                </small>
                {issue.actionCode || issue.actionUrl ? (
                  <button
                    type="button"
                    className={styles.inlineAction}
                    onClick={() => {
                      if (issue.actionCode === 'REBUILD_PIPELINE' && onRebuild) {
                        onRebuild();
                        return;
                      }
                      if (issue.actionUrl && !issue.actionUrl.startsWith('/api/')) {
                        onNavigate(issue.actionUrl);
                      }
                    }}
                    disabled={issue.actionCode === 'REBUILD_PIPELINE' && rebuildPending}
                  >
                    {issue.actionCode === 'REBUILD_PIPELINE' && rebuildPending ? <RefreshCw size={13} className={styles.spinner} /> : null}
                    {issue.actionCode === 'REBUILD_PIPELINE' ? 'Перестроить' : 'Открыть'}
                  </button>
                ) : null}
              </span>
            </div>
          ))}
        </div>
      ) : null}
    </div>
  );
};

const RuntimeAuditPanel = ({
  audit,
  loading,
  onNavigate,
}: {
  audit?: ScenarioBuilderRuntimeIntegrityAuditResponse;
  loading: boolean;
  onNavigate: (path: string) => void;
}) => {
  const [failedOnly, setFailedOnly] = useState(false);
  const runs = (audit?.runs ?? []).filter((run) => !failedOnly || run.qualityGate?.status === 'FAILED');
  const trend = (audit?.runs ?? []).slice(0, 8).reverse();
  return (
    <div className={`${styles.card} ${styles.auditCard}`}>
      <div className={styles.diagnosticsHeader}>
        <h2 className={styles.cardTitle}>Аудит runtime integrity</h2>
        <label className={styles.auditToggle}>
          <input type="checkbox" checked={failedOnly} onChange={(event) => setFailedOnly(event.target.checked)} />
          Только failed
        </label>
      </div>
      <div className={styles.auditSummary}>
        <span>Всего: <strong>{audit?.runCount ?? 0}</strong></span>
        <span>Passed: <strong>{audit?.passedCount ?? 0}</strong></span>
        <span>Warning: <strong>{audit?.warningCount ?? 0}</strong></span>
        <span>Failed: <strong>{audit?.failedCount ?? 0}</strong></span>
      </div>
      <div className={styles.auditTrend} aria-label="Тренд полноты runtime">
        {trend.length > 0 ? trend.map((run) => (
          <span
            key={run.runId}
            title={`${run.runId}: ${percentLabel(run.completeness?.traceCompletenessPercent)}`}
            style={{ height: `${Math.max(8, Math.round(run.completeness?.traceCompletenessPercent ?? 0))}%` }}
          />
        )) : <small>{loading ? 'Загрузка аудита...' : 'Нет запусков для аудита'}</small>}
      </div>
      <div className={styles.auditRuns}>
        {runs.slice(0, 5).map((run) => (
          <button key={run.runId} type="button" className={styles.auditRun} onClick={() => onNavigate(`/agentops/run-inspector?runId=${run.runId}`)}>
            <span>{run.runId.slice(0, 8)}</span>
            <strong>{gateLabel(run.qualityGate?.status)}</strong>
            <em>{percentLabel(run.completeness?.traceCompletenessPercent)}</em>
          </button>
        ))}
      </div>
    </div>
  );
};

const PreviewRail = ({ preview, estimate, onOpenRiskMatrix }: { preview?: ScenarioBuilderPreviewResponse; estimate?: ScenarioBuilderEstimateResponse; onOpenRiskMatrix: () => void }) => (
  <aside className={styles.rightColumn}>
    <div className={`${styles.card} ${styles.railCard}`}>
      <div className={styles.railHeader}>
        <h2>Предпросмотр параметров</h2>
        <Bot size={17} />
      </div>
      <div className={styles.previewRows}>
        <PreviewRow label="Агент" value={preview?.agentName ?? '-'} />
        <PreviewRow label="Модель" value={preview?.modelName ?? '-'} />
        <PreviewRow label="Датасет" value={preview?.datasetName ?? '-'} />
        <PreviewRow label="Количество примеров" value={`${preview?.datasetSampleCount ?? '-'}`} />
        <PreviewRow label="Тип проверки" value={preview?.checkTypeLabel ?? '-'} />
        <PreviewRow label="Порог качества" value={preview?.qualityThresholdLabel ?? '-'} />
        <PreviewRow label="Ожидаемый ответ" value={preview?.expectedJsonSchemaName ?? '-'} />
        <PreviewRow label="Сравнение с эталоном" value={preview?.baselineLabel ?? '-'} />
      </div>
    </div>

    <div className={`${styles.card} ${styles.railCard}`}>
      <div className={styles.railHeader}>
        <h2>Оценка стоимости</h2>
        <strong className={styles.metricValue}>{formatMoney(estimate?.estimatedCostUsd)}</strong>
      </div>
      <div className={styles.previewRows}>
        <CostRow label="Входные токены" value={formatCompact(estimate?.inputTokens)} subValue={`${(estimate?.inputTokensCostUsd ?? 0).toFixed(2).replace('.', ',')} долл.`} />
        <CostRow label="Выходные токены" value={formatCompact(estimate?.outputTokens)} subValue={`${(estimate?.outputTokensCostUsd ?? 0).toFixed(2).replace('.', ',')} долл.`} />
        <CostRow label="Хранение артефактов" value={`~ ${estimate?.artifactStorageMb ?? 0} МБ`} subValue={`${(estimate?.artifactStorageCostUsd ?? 0).toFixed(2).replace('.', ',')} долл.`} />
        <CostRow label="Прочие операции" value="-" subValue={`${(estimate?.otherOperationsCostUsd ?? 0).toFixed(2).replace('.', ',')} долл.`} />
        <div className={styles.divider} />
        <CostRow label="Итого" value={formatMoney(estimate?.estimatedCostUsd)} total />
      </div>
    </div>

    <div className={`${styles.card} ${styles.railCard}`}>
      <div className={styles.railHeader}>
        <h2>Ожидаемое время</h2>
        <strong className={styles.metricValue}>~ {estimate?.totalDurationMinutes ?? 0} мин</strong>
      </div>
      <div className={styles.previewRows}>
        <CostRow label="Подготовка данных" value={`~ ${estimate?.dataPreparationMinutes ?? 0} мин`} />
        <CostRow label="Запуск агента" value={`~ ${estimate?.agentExecutionMinutes ?? 0} мин`} />
        <CostRow label="Валидация и оценка" value={`~ ${estimate?.validationMinutes ?? 0} мин`} />
        <CostRow label="Прочие операции" value={`~ ${estimate?.otherOperationsMinutes ?? 0} мин`} />
      </div>
    </div>

    <div className={`${styles.card} ${styles.railCard}`}>
      <div className={styles.railHeader}>
        <h2>Риски</h2>
        <span className={styles.muted}>{estimate?.risks.length ?? 0} обнаружено</span>
      </div>
      <div className={styles.riskList}>
        {(estimate?.risks ?? []).map((risk) => (
          <div key={risk.code} className={styles.riskItem}>
            <span className={styles.riskDot} />
            <span>{risk.title}</span>
            <span className={severityClass(risk.severity)}>{severityLabel(risk.severity)}</span>
          </div>
        ))}
      </div>
      <button type="button" className={styles.ghostButton} style={{ width: '100%', marginTop: 12 }} onClick={onOpenRiskMatrix}>
        Перейти к матрице рисков
      </button>
    </div>
  </aside>
);

const PreviewRow = ({ label, value }: { label: string; value: string }) => (
  <div className={styles.previewRow}>
    <span>{label}</span>
    <strong>{value}</strong>
  </div>
);

const CostRow = ({ label, value, subValue, total }: { label: string; value: string; subValue?: string; total?: boolean }) => (
  <div className={`${styles.costRow} ${total ? styles.totalRow : ''}`}>
    <span>{label}</span>
    <strong>{subValue ? `${value}  ${subValue}` : value}</strong>
  </div>
);
