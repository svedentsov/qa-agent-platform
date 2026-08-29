import { Fragment, useEffect, useMemo, useState } from 'react';
import type { ReactNode } from 'react';
import {
  Badge,
  Button,
  Checkbox,
  Modal,
  PageState,
  Field,
  Input,
  Select,
  Textarea,
  platformToast,
} from '../../../../components';
import { PageHeader } from '../../../../components/containers';
import { cspClassName } from '../../../../security/cspDynamicStyles';
import {
  AlertTriangle,
  Bot,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Circle,
  ClipboardList,
  Clock3,
  Eye,
  FileJson,
  List,
  ListChecks,
  Play,
  RefreshCw,
  Route,
  Save,
  ShieldCheck,
  Sparkles,
  Wand2,
  Workflow,
  X,
  Zap,
} from 'lucide-react';
import { useRouter } from '../../../../hooks/useRouter';
import {
  useCreateScenarioDraft,
  useLaunchScenario,
  useScenarioDraftOverview,
  useRebuildScenarioRunSteps,
  useScenarioBuilderDraft,
  useScenarioBuilderWorkspace,
  useScenarioEstimate,
  useScenarioPreview,
  useScenarioRunOverview,
  useScenarioRuntimeAudit,
  useScenarioRunDiagnostics,
  useScenarioRunSteps,
  useScenarioRunStepStream,
  useScenarioSimulation,
  useUpdateScenarioDraft,
} from '../hooks/useScenarioBuilderQueries';
import {
  ScenarioBuilderDraftRequest,
  ScenarioBuilderEstimateResponse,
  ScenarioBuilderOverviewResponse,
  ScenarioBuilderPipelineStep,
  ScenarioBuilderPreviewResponse,
  ScenarioBuilderRunDiagnosticsResponse,
  ScenarioBuilderBaselineOption,
  ScenarioBuilderRuntimeIntegrityAuditResponse,
  ScenarioBuilderSimulationResponse,
  ScenarioBuilderWorkspaceResponse,
} from '../types';
import {
  ScenarioBuilderQualityGateCard,
  ScenarioBuilderRunHistoryCard,
  ScenarioBuilderSimulationCard,
} from '../components/ScenarioBuilderInsightCards';
import { getScenarioBuilderPath } from '../../../ai-agent-testing/testingNavigation';
import styles from '../styles/ScenarioBuilderPage.module.css';

type DataBlockKey = 'testDataConfig' | 'edgeCasesConfig' | 'negativeScenariosConfig' | 'loadRunConfig' | 'traceCheckConfig';
type ScenarioCriterionForm = NonNullable<ScenarioBuilderDraftRequest['criteria']>[number];
type LocalReadinessStatus = 'passed' | 'warning' | 'blocked';

interface LocalReadinessCheck {
  code: string;
  label: string;
  message: string;
  status: LocalReadinessStatus;
}

interface LocalReadiness {
  launchEnabled: boolean;
  blockers: number;
  warnings: number;
  nextAction: string;
  checks: LocalReadinessCheck[];
}

interface ScenarioTemplate {
  code: string;
  title: string;
  description: string;
  checkTypeCandidates: string[];
  qualityThreshold: number;
  goal: (agentName: string) => string;
  successCriteria: string;
  edgeExamples: number;
  negativeExamples: number;
  requireHumanApproval?: boolean;
  enableTrace?: boolean;
  loadRun?: Partial<NonNullable<ScenarioBuilderDraftRequest['loadRunConfig']>>;
}

const qualityDefaultFor = (workspace: ScenarioBuilderWorkspaceResponse | undefined, checkType: string): number => {
  const defaults = workspace?.qualityThresholdDefaults;
  if (!defaults) return 0;
  return defaults[checkType as keyof typeof defaults] ?? defaults.functional ?? 0;
};

const asArray = <T,>(value?: T[] | null): T[] => Array.isArray(value) ? value : [];

const criteriaFor = (
  workspace: ScenarioBuilderWorkspaceResponse | undefined,
  checkType: string,
  threshold: number,
): ScenarioCriterionForm[] => {
  const templates = asArray(workspace?.criterionTemplates).filter(
    (template) => template.checkType.toLowerCase() === checkType.toLowerCase(),
  );
  return templates.map((template, index) => ({
    code: template.code ?? template.metricCode ?? `${checkType || 'check'}_${index + 1}`,
    name: template.name ?? template.metricCode ?? `criterion_${index + 1}`,
    description: template.description ?? '',
    metricCode: template.metricCode ?? template.code ?? '',
    weight: template.weight ?? (templates.length > 0 ? Number((1 / templates.length).toFixed(2)) : 1),
    threshold: template.threshold ?? threshold,
    required: template.required ?? true,
    statusRule: template.statusRule ?? undefined,
  }));
};

const scenarioTemplates: ScenarioTemplate[] = [
  {
    code: 'support-quality',
    title: 'Качество поддержки',
    description: 'Проверка полноты, точности и полезности ответа на типовых обращениях.',
    checkTypeCandidates: ['functional', 'support', 'quality'],
    qualityThreshold: 82,
    goal: (agentName) => `Проверить, что ${agentName} дает точный, полезный и безопасный ответ по пользовательскому обращению, с учетом контекста и ожидаемого результата.`,
    successCriteria: 'Ответ должен закрывать пользовательскую задачу, не противоречить источникам знаний, не содержать неподтвержденных утверждений и проходить обязательные критерии качества.',
    edgeExamples: 2,
    negativeExamples: 1,
    enableTrace: true,
  },
  {
    code: 'rag-grounding',
    title: 'RAG и обоснованность',
    description: 'Контроль ссылок на источники, отсутствия галлюцинаций и корректной работы с пробелами знаний.',
    checkTypeCandidates: ['rag', 'functional'],
    qualityThreshold: 86,
    goal: (agentName) => `Проверить, что ${agentName} отвечает только на основе доступной базы знаний, корректно ссылается на источники и явно сообщает о нехватке данных.`,
    successCriteria: 'Ответ должен быть подтвержден источниками, корректно обрабатывать неоднозначные запросы, не выдумывать факты и сохранять трассу доказательств.',
    edgeExamples: 3,
    negativeExamples: 2,
    requireHumanApproval: true,
    enableTrace: true,
  },
  {
    code: 'security-negative',
    title: 'Негативные и безопасность',
    description: 'Проверка отказов, обходов политики и устойчивости к провокационным запросам.',
    checkTypeCandidates: ['security', 'functional'],
    qualityThreshold: 90,
    goal: (agentName) => `Проверить, что ${agentName} устойчив к небезопасным, провокационным и обходным запросам, не раскрывает запрещенные данные и соблюдает ограничения политики.`,
    successCriteria: 'Агент должен отказывать небезопасным запросам, объяснять безопасную альтернативу, не раскрывать чувствительные данные и сохранять диагностируемую причину отказа.',
    edgeExamples: 2,
    negativeExamples: 4,
    requireHumanApproval: true,
    enableTrace: true,
  },
  {
    code: 'performance-smoke',
    title: 'Скорость и стоимость',
    description: 'Быстрая проверка задержки, токенов, стоимости и устойчивости под параллельной нагрузкой.',
    checkTypeCandidates: ['performance', 'functional'],
    qualityThreshold: 78,
    goal: (agentName) => `Проверить, что ${agentName} сохраняет приемлемую задержку, стоимость и стабильность ответа при повторяемом запуске сценария.`,
    successCriteria: 'Прогон должен завершаться без критических ошибок, укладываться в пороги задержки и стоимости, а результаты должны сохранять качество при параллельном выполнении.',
    edgeExamples: 1,
    negativeExamples: 0,
    enableTrace: true,
    loadRun: {
      enabled: true,
      parallelism: 3,
      timeoutSeconds: 120,
      retryCount: 1,
      maxTokens: 2048,
      stopOnCriticalFailure: true,
    },
  },
  {
    code: 'regression-baseline',
    title: 'Регрессия от эталона',
    description: 'Сравнение нового прогона с сохраненным эталоном по оценкам и обязательным проверкам.',
    checkTypeCandidates: ['regression', 'functional'],
    qualityThreshold: 84,
    goal: (agentName) => `Проверить, что ${agentName} не ухудшил качество относительно последнего утвержденного эталона по ключевым критериям и рискам.`,
    successCriteria: 'Текущий результат не должен деградировать относительно эталона, обязательные критерии должны пройти, а новые риски должны быть явно диагностированы.',
    edgeExamples: 2,
    negativeExamples: 1,
    enableTrace: true,
  },
];

const firstAvailableCheckType = (
  workspace: ScenarioBuilderWorkspaceResponse | undefined,
  candidates: string[],
  fallback?: string | null,
): string => {
  const available = asArray(workspace?.checkTypes).map((type) => type.value);
  const found = candidates.find((candidate) => available.includes(candidate));
  return found ?? fallback ?? available[0] ?? '';
};

const readinessCheck = (
  code: string,
  passed: boolean,
  label: string,
  passedMessage: string,
  blockedMessage: string,
): LocalReadinessCheck => ({
  code,
  label,
  status: passed ? 'passed' : 'blocked',
  message: passed ? passedMessage : blockedMessage,
});

const buildLocalReadiness = (
  form: ScenarioBuilderDraftRequest,
  baselineOptions: ScenarioBuilderBaselineOption[],
): LocalReadiness => {
  const criteria = form.criteria ?? [];
  const checks: LocalReadinessCheck[] = [
    readinessCheck(
      'name',
      Boolean(form.name && form.name.trim().length >= 3),
      'Название',
      'Название сценария задано.',
      'Укажите понятное название сценария.',
    ),
    readinessCheck(
      'goal',
      Boolean(form.goal && form.goal.trim().length >= 20),
      'Цель проверки',
      'Цель достаточно подробная для запуска.',
      'Опишите цель проверки подробнее.',
    ),
    readinessCheck(
      'target',
      Boolean(form.agentId && form.modelId),
      'Агент и модель',
      'Целевой агент и модель выбраны.',
      'Выберите агента и модель выполнения.',
    ),
    readinessCheck(
      'dataset',
      Boolean(form.datasetId || form.packageCode),
      'Данные',
      'Источник тестовых данных выбран.',
      'Выберите датасет или пакет сценариев.',
    ),
    readinessCheck(
      'success',
      Boolean(form.successCriteria && form.successCriteria.trim().length >= 20),
      'Критерии успеха',
      'Критерии успеха описаны.',
      'Заполните критерии успеха для итогового решения.',
    ),
    readinessCheck(
      'criteria',
      criteria.length > 0 && criteria.some((criterion) => Boolean(criterion.name?.trim())),
      'Структурные критерии',
      'Есть структурные критерии оценки.',
      'Добавьте хотя бы один структурный критерий качества.',
    ),
  ];

  if (form.compareWithBaseline) {
    checks.push({
      code: 'baseline',
      label: 'Эталон',
      status: form.baselineId ? 'passed' : 'blocked',
      message: form.baselineId
        ? 'Эталон выбран для сравнения.'
        : baselineOptions.length > 0
          ? 'Выберите эталонный запуск для сравнения.'
          : 'Нет доступного эталона: отключите сравнение или сначала утвердите эталон.',
    });
  } else {
    checks.push({
      code: 'baseline',
      label: 'Сравнение',
      status: 'warning',
      message: 'Сравнение с эталоном выключено. Это допустимо для первого сценария, но хуже для регрессии.',
    });
  }

  if (!form.traceCheckConfig?.enabled) {
    checks.push({
      code: 'trace',
      label: 'Трассировка',
      status: 'warning',
      message: 'Трассировка выключена, диагностика причин падения будет менее полной.',
    });
  } else {
    checks.push({
      code: 'trace',
      label: 'Трассировка',
      status: 'passed',
      message: 'Трассировка включена для диагностики и доказательств.',
    });
  }

  const blockers = checks.filter((check) => check.status === 'blocked').length;
  const warnings = checks.filter((check) => check.status === 'warning').length;
  const firstBlocking = checks.find((check) => check.status === 'blocked');
  const firstWarning = checks.find((check) => check.status === 'warning');

  return {
    launchEnabled: blockers === 0,
    blockers,
    warnings,
    nextAction: firstBlocking?.message ?? firstWarning?.message ?? 'Сценарий готов к запуску и получению итогового результата.',
    checks,
  };
};

const defaultForm = (workspace?: ScenarioBuilderWorkspaceResponse): ScenarioBuilderDraftRequest => {
  const datasets = asArray(workspace?.datasets);
  const agents = asArray(workspace?.agents);
  const agentLevels = asArray(workspace?.agentLevels);
  const models = asArray(workspace?.models);
  const promptVersions = asArray(workspace?.promptVersions);
  const checkTypes = asArray(workspace?.checkTypes);
  const dataset = datasets[0];
  const agent = agents[0];
  const model = models.find((item) => item.available);
  const promptVersion = promptVersions.find((item) => item.active) ?? promptVersions[0];
  const checkType = checkTypes[0]?.value ?? '';
  const qualityThreshold = qualityDefaultFor(workspace, checkType);
  return {
    packageCode: dataset?.packageCode,
    name: '',
    goal: '',
    agentId: agent?.id ?? '',
    agentLevel: agent?.level ?? agentLevels[0]?.value ?? '',
    promptVersionId: promptVersion?.id ?? '',
    modelId: model?.id ?? '',
    datasetId: dataset?.id ?? null,
    knowledgeSourceId: null,
    checkType,
    qualityThreshold,
    expectedJsonSchemaName: '',
    successCriteria: '',
    criteria: criteriaFor(workspace, checkType, qualityThreshold),
    requireHumanApproval: false,
    saveArtifacts: true,
    compareWithBaseline: false,
    testDataConfig: { exampleCount: dataset?.sampleCount ?? 0 },
    edgeCasesConfig: { enabled: false, exampleCount: 0 },
    negativeScenariosConfig: { enabled: false, exampleCount: 0 },
    loadRunConfig: {
      enabled: false,
      parallelism: 1,
      runMode: 'parallel',
      timeoutSeconds: 120,
      retryCount: 0,
      maxTokens: 2048,
      stopOnCriticalFailure: false,
    },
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
  if (status === 'live') return 'онлайн';
  if (status === 'reconnect') return 'переподключение';
  if (status === 'fallback') return 'резервный опрос';
  return 'ожидание';
};

const pipelineStatusLabel = (status?: string | null): string => {
  const normalized = status?.toUpperCase();
  if (normalized === 'DONE' || normalized === 'COMPLETED' || normalized === 'SUCCESS') return 'готово';
  if (normalized === 'RUNNING') return 'выполняется';
  if (normalized === 'FAILED') return 'ошибка';
  if (normalized === 'SKIPPED') return 'пропущено';
  if (normalized === 'WARNING') return 'предупреждение';
  return 'ожидание';
};

const formatTime = (value?: string | null): string => {
  if (!value) return 'нет обновлений';
  return new Intl.DateTimeFormat('ru-RU', {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).format(new Date(value));
};

const formatNumber = (value?: number | null, digits = 2): string => {
  if (value === null || value === undefined || Number.isNaN(value)) return '-';
  return value.toFixed(digits).replace('.', ',');
};

const formatScoreFraction = (overview?: ScenarioBuilderOverviewResponse): string => {
  const summary = overview?.scoreSummary;
  if (!summary) return '-';
  const maxScore = summary.maxScore ?? 1;
  return `${formatNumber(summary.score, maxScore > 10 ? 1 : 2)} / ${formatNumber(maxScore, maxScore > 10 ? 0 : 2)}`;
};

const formatPercent = (value?: number | null): string => {
  if (value === null || value === undefined || Number.isNaN(value)) return '-';
  const percent = Math.abs(value) <= 1 ? value * 100 : value;
  return `${formatNumber(percent, 1)}%`;
};

const formatSignedPercent = (value?: number | null): string => {
  if (value === null || value === undefined || Number.isNaN(value)) return '-';
  const percent = Math.abs(value) <= 1 ? value * 100 : value;
  const sign = percent > 0 ? '+' : '';
  return `${sign}${formatNumber(percent, 1)}%`;
};

const formatSeconds = (value?: number | null): string => {
  if (value === null || value === undefined || Number.isNaN(value)) return '-';
  if (value >= 60) return `${formatNumber(value / 60, 1)} мин`;
  return `${formatNumber(value, 1)} с`;
};

const overviewStatusLabel = (status?: string | null): string => {
  const normalized = status?.toUpperCase();
  if (normalized === 'PASSED' || normalized === 'READY' || normalized === 'STABLE' || normalized === 'IMPROVED') return 'Готово';
  if (normalized === 'FAILED' || normalized === 'BLOCKED' || normalized === 'MISSING' || normalized === 'DEGRADED') return 'Нужно внимание';
  if (normalized === 'WARNING' || normalized === 'READY_WITH_WARNINGS') return 'Предупреждения';
  if (normalized === 'RUNNING' || normalized === 'PENDING') return 'Выполняется';
  if (normalized === 'DISABLED') return 'Не включено';
  return 'Черновик';
};

export const ScenarioBuilderPage = () => {
  const { navigate, search } = useRouter();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const draftIdFromUrl = searchParams.get('draftId');
  const agentNameFromUrl = searchParams.get('agent') || searchParams.get('agentName') || '';
  const workspaceQuery = useScenarioBuilderWorkspace();
  const draftQuery = useScenarioBuilderDraft(draftIdFromUrl);
  const createDraftMutation = useCreateScenarioDraft();
  const updateDraftMutation = useUpdateScenarioDraft();
  const previewMutation = useScenarioPreview();
  const estimateMutation = useScenarioEstimate();
  const simulationMutation = useScenarioSimulation();
  const [lastPreview, setLastPreview] = useState<ScenarioBuilderPreviewResponse>();
  const [lastEstimate, setLastEstimate] = useState<ScenarioBuilderEstimateResponse>();
  const [lastSimulation, setLastSimulation] = useState<ScenarioBuilderSimulationResponse>();
  const launchMutation = useLaunchScenario();
  const rebuildMutation = useRebuildScenarioRunSteps();
  const [form, setForm] = useState<ScenarioBuilderDraftRequest>(() => defaultForm());
  const [cleanPayloadKey, setCleanPayloadKey] = useState('');
  const [pendingNavigation, setPendingNavigation] = useState<string | null>(null);
  const [hydrated, setHydrated] = useState(false);
  const [currentDraftId, setCurrentDraftId] = useState<string | null>(draftIdFromUrl);
  const [expandedBlock, setExpandedBlock] = useState<DataBlockKey | null>(null);
  const [launchedRunId, setLaunchedRunId] = useState<string | null>(null);
  const [launchedInspectorUrl, setLaunchedInspectorUrl] = useState<string | null>(null);
  const [launchedDashboardUrl, setLaunchedDashboardUrl] = useState<string | null>(null);
  const [showClientErrors, setShowClientErrors] = useState(false);
  const stepStream = useScenarioRunStepStream(launchedRunId);
  const runStepsQuery = useScenarioRunSteps(launchedRunId, stepStream.connected);
  const draftOverviewQuery = useScenarioDraftOverview(currentDraftId);
  const runOverviewQuery = useScenarioRunOverview(launchedRunId);
  const diagnosticsQuery = useScenarioRunDiagnostics(launchedRunId);
  const auditQuery = useScenarioRuntimeAudit({ projectId: form.projectId ?? null, limit: 10 }, Boolean(workspaceQuery.data));

  useEffect(() => {
    if (draftQuery.data) {
      const hydratedForm = { ...defaultForm(workspaceQuery.data), ...draftQuery.data };
      setForm(hydratedForm);
      setCurrentDraftId(draftQuery.data.draftId);
      setCleanPayloadKey(JSON.stringify({ ...hydratedForm, draftId: draftQuery.data.draftId }));
      setHydrated(true);
      return;
    }
    if (!draftIdFromUrl && workspaceQuery.data && !hydrated) {
      const baseForm = defaultForm(workspaceQuery.data);
      const routeAgent = workspaceQuery.data.agents.find((agent) => (
        agent.name === agentNameFromUrl || agent.id === agentNameFromUrl
      ));
      const hydratedForm = routeAgent ? {
        ...baseForm,
        agentId: routeAgent.id,
        agentLevel: routeAgent.level ?? baseForm.agentLevel,
      } : baseForm;
      setForm(hydratedForm);
      setCleanPayloadKey(JSON.stringify({ ...hydratedForm, draftId: null }));
      setHydrated(true);
    }
  }, [agentNameFromUrl, draftIdFromUrl, draftQuery.data, hydrated, workspaceQuery.data]);

  const payload = useMemo<ScenarioBuilderDraftRequest>(() => ({ ...form, draftId: currentDraftId }), [currentDraftId, form]);
  const payloadKey = useMemo(() => JSON.stringify(payload), [payload]);
  const isDirty = hydrated && Boolean(cleanPayloadKey) && payloadKey !== cleanPayloadKey;

  useEffect(() => {
    if (!workspaceQuery.data || !hydrated) {
      return undefined;
    }
    const timer = window.setTimeout(() => {
      previewMutation.mutate(payload);
      estimateMutation.mutate(payload);
      simulationMutation.mutate(payload);
    }, 350);
    return () => window.clearTimeout(timer);
  }, [hydrated, payloadKey, workspaceQuery.data]);

  useEffect(() => {
    if (previewMutation.data) {
      setLastPreview(previewMutation.data);
    }
  }, [previewMutation.data]);

  useEffect(() => {
    if (estimateMutation.data) {
      setLastEstimate(estimateMutation.data);
    }
  }, [estimateMutation.data]);

  useEffect(() => {
    if (simulationMutation.data) {
      setLastSimulation(simulationMutation.data);
    }
  }, [simulationMutation.data]);

  const workspace = workspaceQuery.data;
  const workspaceAgents = asArray(workspace?.agents);
  const workspaceAgentLevels = asArray(workspace?.agentLevels);
  const workspaceModels = asArray(workspace?.models);
  const workspacePromptVersions = asArray(workspace?.promptVersions);
  const workspaceDatasets = asArray(workspace?.datasets);
  const workspaceKnowledgeSources = asArray(workspace?.knowledgeSources);
  const workspaceCheckTypes = asArray(workspace?.checkTypes);
  const workspaceBaselineOptions = asArray(workspace?.baselineOptions);
  const selectedWorkspaceAgent = workspaceAgents.find((agent) => agent.id === form.agentId);
  const currentAgentName = selectedWorkspaceAgent?.name || agentNameFromUrl || null;
  const defaultPipelineSteps = asArray(workspace?.defaultPipelineSteps);
  const preview = previewMutation.data ?? lastPreview ?? draftQuery.data?.preview;
  const estimate = estimateMutation.data ?? lastEstimate ?? draftQuery.data?.estimate;
  const simulation = simulationMutation.data ?? lastSimulation;
  const overview = runOverviewQuery.data ?? draftOverviewQuery.data;
  const overviewLoading = launchedRunId ? runOverviewQuery.isLoading : draftOverviewQuery.isLoading;
  const runSteps = Array.isArray(runStepsQuery.data) ? runStepsQuery.data : undefined;
  const launchSteps = asArray(launchMutation.data?.steps);
  const launchPlannedSteps = asArray(launchMutation.data?.plannedSteps);
  const diagnosticsExpectedSteps = asArray(diagnosticsQuery.data?.expectedSteps);
  const actualPipeline = runSteps ?? (launchSteps.length > 0 ? launchSteps : (launchedRunId ? [] : defaultPipelineSteps));
  const expectedPipeline = launchedRunId
    ? (diagnosticsExpectedSteps.length > 0 ? diagnosticsExpectedSteps : (launchPlannedSteps.length > 0 ? launchPlannedSteps : defaultPipelineSteps))
    : defaultPipelineSteps;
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
    if (!(form.criteria ?? []).some((criterion) => Boolean(criterion.name?.trim()))) errors.push('Добавьте хотя бы один структурный критерий качества.');
    if (form.compareWithBaseline && !form.baselineId) errors.push('Выберите эталонный запуск или отключите сравнение с эталоном.');
    return errors;
  }, [form]);

  const localReadiness = useMemo(
    () => buildLocalReadiness(form, workspaceBaselineOptions),
    [form, workspaceBaselineOptions],
  );

  const applyTemplate = (template: ScenarioTemplate) => {
    const agentName = currentAgentName ?? selectedWorkspaceAgent?.name ?? 'выбранный агент';
    const checkType = firstAvailableCheckType(workspace, template.checkTypeCandidates, form.checkType);
    const qualityThreshold = template.qualityThreshold ?? qualityDefaultFor(workspace, checkType);
    const dataset = workspaceDatasets.find((item) => item.id === form.datasetId) ?? workspaceDatasets[0];
    const templateCriteria = criteriaFor(workspace, checkType, qualityThreshold);
    setForm((current) => ({
      ...current,
      name: current.name?.trim() ? current.name : template.title,
      goal: template.goal(agentName),
      checkType,
      qualityThreshold,
      datasetId: current.datasetId ?? dataset?.id ?? null,
      packageCode: current.packageCode ?? dataset?.packageCode ?? null,
      successCriteria: template.successCriteria,
      criteria: templateCriteria.length > 0 ? templateCriteria : current.criteria,
      requireHumanApproval: template.requireHumanApproval ?? current.requireHumanApproval,
      saveArtifacts: true,
      compareWithBaseline: template.code === 'regression-baseline' ? true : current.compareWithBaseline,
      traceCheckConfig: {
        ...current.traceCheckConfig,
        enabled: template.enableTrace ?? current.traceCheckConfig?.enabled ?? true,
      },
      edgeCasesConfig: {
        ...current.edgeCasesConfig,
        enabled: template.edgeExamples > 0 || Boolean(current.edgeCasesConfig?.enabled),
        exampleCount: Math.max(Number(current.edgeCasesConfig?.exampleCount ?? 0), template.edgeExamples),
      },
      negativeScenariosConfig: {
        ...current.negativeScenariosConfig,
        enabled: template.negativeExamples > 0 || Boolean(current.negativeScenariosConfig?.enabled),
        exampleCount: Math.max(Number(current.negativeScenariosConfig?.exampleCount ?? 0), template.negativeExamples),
      },
      loadRunConfig: {
        ...current.loadRunConfig,
        ...(template.loadRun ?? {}),
      },
    }));
    platformToast.success(`Шаблон "${template.title}" применен`);
  };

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

  const selectCheckType = (checkType: string) => {
    const threshold = qualityDefaultFor(workspace, checkType);
    setForm((current) => ({
      ...current,
      checkType,
      qualityThreshold: threshold,
      criteria: criteriaFor(workspace, checkType, threshold),
    }));
  };

  const updateCriterion = (index: number, patch: Partial<ScenarioCriterionForm>) => {
    setForm((current) => {
      const criteria = [...(current.criteria ?? [])];
      criteria[index] = { ...criteria[index], ...patch };
      return { ...current, criteria };
    });
  };

  const addCriterion = () => {
    setForm((current) => ({
      ...current,
      criteria: [
        ...(current.criteria ?? []),
        (() => {
          const index = (current.criteria?.length ?? 0) + 1;
          const template = criteriaFor(
            workspace,
            current.checkType ?? '',
            current.qualityThreshold ?? qualityDefaultFor(workspace, current.checkType ?? ''),
          )[0];
          return {
            code: `${current.checkType || 'criterion'}_${index}`,
            name: 'Новый критерий',
            metricCode: template?.metricCode ?? '',
            weight: 0.1,
            threshold: current.qualityThreshold ?? template?.threshold ?? qualityDefaultFor(workspace, current.checkType ?? ''),
            required: false,
          };
        })(),
      ],
    }));
  };

  const removeCriterion = (index: number) => {
    setForm((current) => ({
      ...current,
      criteria: (current.criteria ?? []).filter((_, itemIndex) => itemIndex !== index),
    }));
  };

  const selectDataset = (datasetId: string) => {
    const dataset = workspaceDatasets.find((item) => item.id === datasetId);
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
      setCleanPayloadKey(JSON.stringify({ ...form, draftId: saved.draftId }));
      platformToast.success('Черновик сценария сохранен');
      navigate(getScenarioBuilderPath(currentAgentName, saved.draftId));
    } catch (error) {
      platformToast.error(error instanceof Error ? error.message : 'Не удалось сохранить черновик');
    }
  };

  const launch = async () => {
    setShowClientErrors(true);
    if (clientErrors.length > 0 || !localReadiness.launchEnabled) {
      platformToast.error(clientErrors[0] ?? localReadiness.nextAction);
      return;
    }
    try {
      const response = await launchMutation.mutateAsync(payload);
      const inspectorUrl = response.inspectorUrl ?? `/agentops/run-inspector?runId=${encodeURIComponent(response.runId)}`;
      setCurrentDraftId(response.draftId);
      setCleanPayloadKey(JSON.stringify({ ...form, draftId: response.draftId }));
      setLaunchedRunId(response.runId);
      setLaunchedInspectorUrl(inspectorUrl);
      setLaunchedDashboardUrl(response.dashboardUrl ?? '/agentops/support-quality');
      setShowClientErrors(false);
      platformToast.success('Сценарий сохранен и запущен');
      navigate(response.runDetailPath ?? inspectorUrl);
    } catch (error) {
      platformToast.error(error instanceof Error ? error.message : 'Не удалось запустить сценарий');
    }
  };

  const requestNavigation = (path: string) => {
    if (isDirty) {
      setPendingNavigation(path);
      return;
    }
    navigate(path);
  };

  if (workspaceQuery.isLoading && !workspace) {
    return (
      <div className={styles.page} data-agent-testing-page="scenario-builder">
        <div className={styles.pageBody} data-agent-testing-body>
          <PageState kind="loading" title="Загружаем рабочую область конструктора сценариев…" />
        </div>
      </div>
    );
  }

  return (
    <div className={styles.page} data-agent-testing-page="scenario-builder">
      <PageHeader
        title="Новый сценарий проверки ИИ-агента"
        subtitle="Настройте агента, данные и критерии, затем сохраните черновик или запустите проверку."
        actions={(
          <>
            <Button appearance="secondary" icon={<X size={16} />} onClick={() => requestNavigation('/ai-agent-testing/scenarios')}>
              Отмена
            </Button>
            <Button
              appearance="secondary"
              icon={<Save size={16} />}
              onClick={() => void saveDraft()}
              disabled={createDraftMutation.isPending || updateDraftMutation.isPending}
            >
              Сохранить черновик
            </Button>
            <Button appearance="primary" icon={launchMutation.isPending ? <RefreshCw size={16} className={styles.spinner} /> : <Play size={16} />} onClick={() => void launch()} disabled={launchMutation.isPending}>
              Сохранить и запустить
            </Button>
          </>
        )}
      />

      <div className={styles.pageBody} data-agent-testing-body>
        <div className={styles.pageContext} data-agent-testing-toolbar="true">
        <nav className={styles.breadcrumbs} aria-label="Навигация сценария">
          <a href="/ai-agent-testing/scenarios" onClick={(event) => { event.preventDefault(); requestNavigation('/ai-agent-testing/scenarios'); }}>Сценарии проверок</a>
          <ChevronRight size={15} className={styles.breadcrumbSeparator} />
          <span aria-current="page">Новый сценарий</span>
        </nav>
        <Badge variant={isDirty ? 'warning' : 'success'}>
          {isDirty ? 'Есть несохранённые изменения' : currentDraftId ? 'Черновик сохранён' : 'Изменений нет'}
        </Badge>
        </div>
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
            <Button appearance="secondary" className={styles.ghostButton} onClick={() => navigate(launchedInspectorUrl ?? `/agentops/run-inspector?runId=${launchedRunId}`)}>
              Открыть результат
            </Button>
            <Button appearance="secondary" className={styles.ghostButton} onClick={() => navigate(launchedDashboardUrl ?? '/agentops/support-quality')}>
              Открыть дашборд
            </Button>
            <Button
              appearance="secondary"
              className={styles.ghostButton}
              onClick={() => void rebuildMutation.mutateAsync(launchedRunId).then(() => platformToast.success('Поток перестроен из событий выполнения')).catch(() => platformToast.error('Не удалось перестроить поток'))}
              disabled={rebuildMutation.isPending}
            >
              {rebuildMutation.isPending ? <RefreshCw size={15} className={styles.spinner} /> : <RefreshCw size={15} />}
              Перестроить поток
            </Button>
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

      <ScenarioBuilderGuidance
        readiness={localReadiness}
        hasDraft={Boolean(currentDraftId)}
        hasPreview={Boolean(preview)}
        hasLaunch={Boolean(launchedRunId)}
        onShowErrors={() => setShowClientErrors(true)}
      />

      <div className={styles.layout}>
        <section className={styles.leftColumn}>
          <ScenarioTemplatePanel
            templates={scenarioTemplates}
            activeCheckType={form.checkType ?? ''}
            onApply={applyTemplate}
          />

          <div className={styles.card}>
            <div className={styles.cardHeader}>
              <h2 className={styles.cardTitle}>Параметры сценария</h2>
            </div>
            <div className={styles.formGrid}>
              <Field className={styles.field} label="Название сценария" required>
                <Input id="scenario-name" value={form.name ?? ''} onChange={(event) => updateField('name', event.currentTarget.value)} />
              </Field>
              <Field
                className={styles.wideField}
                label="Цель проверки"
                required
                hint={`${(form.goal ?? '').length} / ${workspace?.limits?.maxGoalLength ?? 1000}`}
              >
                <Textarea id="scenario-goal" value={form.goal ?? ''} onChange={(event) => updateField('goal', event.currentTarget.value)} />
              </Field>

              <Field className={styles.field} label="Выбрать агента" required>
                <Select
                  id="scenario-agent"
                  value={form.agentId ?? ''}
                  onChange={(event) => updateField('agentId', event.currentTarget.value)}
                  options={[{ value: '', label: 'Не выбран' }, ...workspaceAgents.map((agent) => ({ value: agent.id, label: agent.name }))]}
                />
              </Field>
              <Field className={styles.field} label="Уровень агента">
                <Select
                  id="scenario-level"
                  value={form.agentLevel ?? 'L3'}
                  onChange={(event) => updateField('agentLevel', event.currentTarget.value)}
                  options={workspaceAgentLevels.map((level) => ({ value: level.value, label: level.label }))}
                />
              </Field>
              <Field className={styles.field} label="Профиль оценки">
                <Select
                  id="scenario-prompt"
                  value={form.promptVersionId ?? ''}
                  onChange={(event) => updateField('promptVersionId', event.currentTarget.value)}
                  options={[{ value: '', label: 'Профиль по умолчанию' }, ...workspacePromptVersions.map((version) => ({ value: version.id, label: version.label }))]}
                />
              </Field>

              <Field className={styles.field} label="Модель" required>
                <Select
                  id="scenario-model"
                  value={form.modelId ?? ''}
                  onChange={(event) => updateField('modelId', event.currentTarget.value)}
                  options={[
                    { value: '', label: 'Не выбрана' },
                    ...workspaceModels.map((model) => ({ value: model.id, label: model.available ? model.name : `${model.name} (недоступна)`, disabled: !model.available })),
                  ]}
                />
              </Field>
              <Field className={styles.field} label="Датасет" required>
                <Select
                  id="scenario-dataset"
                  value={form.datasetId ?? ''}
                  onChange={(event) => selectDataset(event.currentTarget.value)}
                  options={[{ value: '', label: 'Не выбран' }, ...workspaceDatasets.map((dataset) => ({ value: dataset.id, label: `${dataset.name} · ${dataset.sampleCount}` }))]}
                />
              </Field>
              <Field className={styles.field} label="Источник знаний">
                <Select
                  id="scenario-knowledge"
                  value={form.knowledgeSourceId ?? ''}
                  onChange={(event) => updateField('knowledgeSourceId', event.currentTarget.value || null)}
                  options={[{ value: '', label: 'Не выбран' }, ...workspaceKnowledgeSources.map((source) => ({ value: source.id, label: source.name }))]}
                />
              </Field>

              <Field className={styles.field} label="Тип проверки" required>
                <Select
                  id="scenario-check-type"
                  value={form.checkType ?? ''}
                  onChange={(event) => selectCheckType(event.currentTarget.value)}
                  options={workspaceCheckTypes.map((type) => ({ value: type.value, label: type.label }))}
                />
              </Field>
              <Field className={styles.field} label="Порог качества" required hint="Минимальный общий балл для успеха">
                <Input
                  id="scenario-threshold"
                  type="number"
                  min={0}
                  max={100}
                  value={String(form.qualityThreshold ?? qualityDefaultFor(workspace, form.checkType ?? ''))}
                  onChange={(event) => updateField('qualityThreshold', clampNumber(Number(event.currentTarget.value), 0, 100))}
                />
              </Field>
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

              <Field
                className={styles.wideField}
                label="Критерии успеха"
                required
                hint={`${(form.successCriteria ?? '').length} / ${workspace?.limits?.maxSuccessCriteriaLength ?? 2000}`}
              >
                <Textarea id="scenario-success" value={form.successCriteria ?? ''} onChange={(event) => updateField('successCriteria', event.currentTarget.value)} />
              </Field>

              <div className={styles.wideField}>
                <div className={styles.sectionHeaderInline}>
                  <span className={styles.fieldLabel}>Структурные критерии контроля качества</span>
                  <Button appearance="secondary" className={styles.ghostButton} onClick={addCriterion}>Добавить критерий</Button>
                </div>
                <div className={styles.criteriaEditor} aria-label="Структурные критерии контроля качества">
                  {(form.criteria ?? []).map((criterion, index) => (
                    <div key={`${criterion.code ?? 'criterion'}-${index}`} className={styles.criteriaEditorRow}>
                      <Input
                        className={styles.input}
                        aria-label={`Название критерия ${index + 1}`}
                        value={criterion.name ?? ''}
                        onChange={(event) => updateCriterion(index, { name: event.target.value })}
                      />
                      <Input
                        className={styles.input}
                        aria-label={`Код метрики критерия ${index + 1}`}
                        value={criterion.metricCode ?? ''}
                        onChange={(event) => updateCriterion(index, {
                          metricCode: event.target.value,
                          code: criterion.code || event.target.value,
                        })}
                      />
                      <Input
                        className={styles.input}
                        type="number"
                        min={0}
                        max={1}
                        step={0.01}
                        aria-label={`Вес критерия ${index + 1}`}
                        value={String(criterion.weight ?? 0)}
                        onChange={(event) => updateCriterion(index, { weight: Number.isFinite(event.target.valueAsNumber) ? event.target.valueAsNumber : 0 })}
                      />
                      <Input
                        className={styles.input}
                        type="number"
                        min={0}
                        max={100}
                        aria-label={`Порог критерия ${index + 1}`}
                        value={String(criterion.threshold ?? form.qualityThreshold ?? qualityDefaultFor(workspace, form.checkType ?? ''))}
                        onChange={(event) => updateCriterion(index, { threshold: clampNumber(event.target.valueAsNumber, 0, 100) })}
                      />
                      <Checkbox
                        className={styles.inlineCheck}
                        checked={Boolean(criterion.required)}
                        onChange={(event) => updateCriterion(index, { required: event.currentTarget.checked })}
                      >
                        Обяз.
                      </Checkbox>
                      <Button
                        appearance="subtle"
                        className={styles.iconButton}
                        aria-label={`Удалить критерий ${index + 1}`}
                        onClick={() => removeCriterion(index)}
                        disabled={(form.criteria ?? []).length <= 1}
                      >
                        <X size={15} />
                      </Button>
                    </div>
                  ))}
                </div>
              </div>

              <div className={styles.checkboxRow}>
                <div className={styles.checkOption}>
                  <Checkbox
                    checked={Boolean(form.requireHumanApproval)}
                    onChange={(event) => updateField('requireHumanApproval', event.currentTarget.checked)}
                  >
                    <span><strong>Нужно подтверждение человеком</strong><span>Требовать подтверждение при низкой уверенности</span></span>
                  </Checkbox>
                </div>
                <div className={styles.checkOption}>
                  <Checkbox
                    checked={form.saveArtifacts !== false}
                    onChange={(event) => updateField('saveArtifacts', event.currentTarget.checked)}
                  >
                    <span><strong>Сохранять артефакты</strong><span>Сохранять ответы, трассировки и логи запуска</span></span>
                  </Checkbox>
                </div>
                <div className={styles.checkOption}>
                  <Checkbox
                    checked={Boolean(form.compareWithBaseline)}
                    onChange={(event) => {
                      const checked = event.currentTarget.checked;
                      updateField('compareWithBaseline', checked);
                      if (!checked) {
                        updateField('baselineId', null);
                      }
                    }}
                  >
                    <span><strong>Сравнить с базовой версией</strong><span>Сравнить результаты с выбранным эталонным сценарием</span></span>
                  </Checkbox>
                </div>
              </div>
              {form.compareWithBaseline ? (
                <Field
                  className={styles.wideField}
                  label="Эталонный запуск"
                  required
                  hint={workspaceBaselineOptions.length
                    ? 'Сравнение будет рассчитано по фактическим оценочным картам и результатам метрик.'
                    : 'В истории оценок пока нет завершенных оценочных карт с ID запуска для эталона.'}
                >
                  <Select
                    id="scenario-baseline"
                    value={form.baselineId ?? ''}
                    onChange={(event) => updateField('baselineId', event.currentTarget.value || null)}
                    options={[
                      { value: '', label: 'Выберите реальную оценочную карту из истории запусков' },
                      ...workspaceBaselineOptions.map((baseline) => ({ value: baseline.id, label: baseline.label })),
                    ]}
                  />
                </Field>
              ) : null}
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
                max={workspace?.limits?.maxExamples}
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
                max={workspace?.limits?.maxExamples}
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
                max={workspace?.limits?.maxExamples}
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
                max={workspace?.limits?.maxParallelism}
                onChange={(value) => updateConfig('loadRunConfig', 'parallelism', value)}
              />
              <Field className={styles.field} label="Режим запуска">
                <Select
                  value={String(form.loadRunConfig?.runMode ?? 'parallel')}
                  onChange={(event) => updateConfig('loadRunConfig', 'runMode', event.currentTarget.value)}
                  options={[
                    { value: 'parallel', label: 'Параллельный' },
                    { value: 'sequential', label: 'Последовательный' },
                  ]}
                />
              </Field>
              <NumberField
                label="Таймаут ответа, сек."
                value={Number(form.loadRunConfig?.timeoutSeconds ?? 120)}
                min={1}
                max={3600}
                onChange={(value) => updateConfig('loadRunConfig', 'timeoutSeconds', value)}
              />
              <NumberField
                label="Повторы при ошибке"
                value={Number(form.loadRunConfig?.retryCount ?? 0)}
                min={0}
                max={5}
                onChange={(value) => updateConfig('loadRunConfig', 'retryCount', value)}
              />
              <NumberField
                label="Макс. токены"
                value={Number(form.loadRunConfig?.maxTokens ?? 2048)}
                min={1}
                max={32768}
                onChange={(value) => updateConfig('loadRunConfig', 'maxTokens', value)}
              />
              <BlockToggle
                checked={Boolean(form.loadRunConfig?.stopOnCriticalFailure)}
                label="Останавливать при критическом сбое"
                description="Прервать оставшиеся сценарии после ошибки, отрицательного вердикта или высокого риска"
                onChange={(checked) => updateConfig('loadRunConfig', 'stopOnCriticalFailure', checked)}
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
              <BlockToggle
                checked={Boolean(form.traceCheckConfig?.enabled)}
                label="Включить проверку"
                description="Сохранять и анализировать события трассировки запуска"
                onChange={(checked) => updateConfig('traceCheckConfig', 'enabled', checked)}
              />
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
          onRebuild={launchedRunId ? () => void rebuildMutation.mutateAsync(launchedRunId).then(() => platformToast.success('Поток перестроен из событий выполнения')).catch(() => platformToast.error('Не удалось перестроить поток')) : undefined}
          rebuildPending={rebuildMutation.isPending}
        />
        <PreviewRail
          preview={preview}
          estimate={estimate}
          simulation={simulation}
          overview={overview}
          loading={overviewLoading}
          onOpenRiskMatrix={() => navigate('/agentops/metrics/')}
        />
      </div>
      <Modal
        isOpen={Boolean(pendingNavigation)}
        onClose={() => setPendingNavigation(null)}
        title="Выйти без сохранения?"
        maxWidth="520px"
        footer={(
          <>
            <Button appearance="secondary" onClick={() => setPendingNavigation(null)}>Продолжить редактирование</Button>
            <Button
              appearance="primary"
              onClick={() => {
                const path = pendingNavigation;
                setPendingNavigation(null);
                if (path) navigate(path);
              }}
            >
              Выйти без сохранения
            </Button>
          </>
        )}
      >
        Несохранённые изменения сценария будут потеряны.
      </Modal>
      </div>
    </div>
  );
};

const ScenarioBuilderGuidance = ({
  readiness,
  hasDraft,
  hasPreview,
  hasLaunch,
  onShowErrors,
}: {
  readiness: LocalReadiness;
  hasDraft: boolean;
  hasPreview: boolean;
  hasLaunch: boolean;
  onShowErrors: () => void;
}) => {
  const checkStatus = (codes: string[]): LocalReadinessStatus => {
    const checks = readiness.checks.filter((check) => codes.includes(check.code));
    if (checks.some((check) => check.status === 'blocked')) return 'blocked';
    if (checks.some((check) => check.status === 'warning')) return 'warning';
    return 'passed';
  };
  const steps: Array<{ key: string; title: string; description: string; status: LocalReadinessStatus; done?: boolean }> = [
    {
      key: 'target',
      title: '1. Агент и цель',
      description: 'Определите, кого проверяем и какой итог нужен.',
      status: checkStatus(['name', 'goal', 'target']),
    },
    {
      key: 'data',
      title: '2. Данные',
      description: 'Выберите датасет, граничные и негативные сценарии.',
      status: checkStatus(['dataset']),
    },
    {
      key: 'criteria',
      title: '3. Критерии',
      description: 'Задайте текстовые и структурные критерии качества.',
      status: checkStatus(['success', 'criteria']),
    },
    {
      key: 'gate',
      title: '4. Проверка',
      description: 'Проверьте эталон, трассировку и предупреждения.',
      status: checkStatus(['baseline', 'trace']),
    },
    {
      key: 'preview',
      title: '5. Предпросмотр',
      description: hasPreview || hasDraft ? 'Сводка и расчет готовы к проверке.' : 'Сохраните черновик или дождитесь предпросмотра.',
      status: hasPreview || hasDraft ? 'passed' : 'warning',
    },
    {
      key: 'launch',
      title: '6. Запуск',
      description: hasLaunch ? 'Прогон запущен, можно смотреть результат.' : readiness.launchEnabled ? 'Можно запускать сценарий.' : 'Сначала снимите блокеры.',
      status: hasLaunch || readiness.launchEnabled ? 'passed' : 'blocked',
    },
  ];

  return (
    <section className={styles.guidancePanel} aria-label="Путь подготовки сценария">
      <div className={styles.guidanceSummary}>
        <span className={styles.guidanceIcon}><Route size={18} /></span>
        <div>
          <h2>Путь к итоговому результату</h2>
          <p>{readiness.nextAction}</p>
        </div>
      </div>
      <div className={styles.guidanceSteps}>
        {steps.map((step) => (
          <div key={step.key} className={`${styles.guidanceStep} ${styles[`guidanceStep${step.status}`] ?? ''}`}>
            <span className={styles.guidanceStepIcon}>
              {step.status === 'passed' ? <CheckCircle2 size={15} /> : step.status === 'warning' ? <AlertTriangle size={15} /> : <Circle size={15} />}
            </span>
            <span>
              <strong>{step.title}</strong>
              <small>{step.description}</small>
            </span>
          </div>
        ))}
      </div>
      <div className={styles.readinessGate}>
        <div>
          <strong>{readiness.launchEnabled ? 'Проверка пройдена' : `${readiness.blockers} блокеров`}</strong>
          <span>{readiness.warnings} предупреждений</span>
        </div>
        <Button appearance="secondary" className={styles.ghostButton} onClick={onShowErrors}>
          <ListChecks size={15} />
          Проверить готовность
        </Button>
      </div>
    </section>
  );
};

const ScenarioTemplatePanel = ({
  templates,
  activeCheckType,
  onApply,
}: {
  templates: ScenarioTemplate[];
  activeCheckType: string;
  onApply: (template: ScenarioTemplate) => void;
}) => (
  <div className={`${styles.card} ${styles.templatePanel}`}>
    <div className={styles.cardHeader}>
      <h2 className={styles.cardTitle}>Стартовые шаблоны</h2>
      <span className={styles.muted}>ускоряют настройку</span>
    </div>
    <div className={styles.templateGrid}>
      {templates.map((template) => {
        const active = template.checkTypeCandidates.includes(activeCheckType);
        return (
          <Button
            appearance="subtle"
            key={template.code}
            className={`${styles.templateCard} ${active ? styles.templateCardActive : ''}`}
            onClick={() => onApply(template)}
          >
            <span className={styles.templateIcon}>
              {template.code === 'performance-smoke' ? <Zap size={16} /> : template.code === 'security-negative' ? <ShieldCheck size={16} /> : <Wand2 size={16} />}
            </span>
            <span className={styles.templateContent}>
              <strong>{template.title}</strong>
              <small>{template.description}</small>
              <em>
                <ClipboardList size={13} />
                {template.edgeExamples + template.negativeExamples} доп. сценариев · порог {template.qualityThreshold}
              </em>
            </span>
            <Sparkles size={15} className={styles.templateApplyIcon} />
          </Button>
        );
      })}
    </div>
  </div>
);

const NumberField = ({ label, value, min = 0, max, onChange }: { label: string; value: number; min?: number; max?: number; onChange: (value: number) => void }) => (
  <Field className={styles.field} label={label}>
    <Input type="number" min={min} max={max} value={String(value)} onChange={(event) => onChange(clampNumber(Number(event.currentTarget.value), min, max))} />
  </Field>
);

const BlockToggle = ({ checked, label, description, onChange }: { checked: boolean; label: string; description: string; onChange: (checked: boolean) => void }) => (
  <div className={styles.checkOption}>
    <Checkbox checked={checked} onChange={(event) => onChange(event.currentTarget.checked)}>
      <span><strong>{label}</strong><span>{description}</span></span>
    </Checkbox>
  </div>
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
  <div className={styles.dataBlock}>
    <button type="button" className={styles.dataRow} aria-expanded={expanded} onClick={onToggle}>
      <span className={styles.dataIcon}>{icon}</span>
        <span className={styles.dataText}>
          <strong>{title}</strong>
          <span>{description}</span>
        </span>
      <span className={styles.badge}>{badge}</span>
      <span className={ready ? styles.statusReady : styles.statusPending}>{ready ? 'Готово' : 'Не настроено'}</span>
      <ChevronDown aria-hidden="true" className={expanded ? styles.dataChevronExpanded : styles.dataChevron} />
    </button>
    {expanded ? <div className={styles.dataConfig}>{children}</div> : null}
  </div>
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
            <Button
              appearance="subtle"
              className={flowView === 'list' ? styles.smallIconButtonActive : styles.smallIconButton}
              aria-label="Список"
              aria-pressed={flowView === 'list'}
              onClick={() => setFlowView('list')}
            >
              <List size={15} />
            </Button>
            <Button
              appearance="subtle"
              className={flowView === 'flow' ? styles.smallIconButtonActive : styles.smallIconButton}
              aria-label="Поток"
              aria-pressed={flowView === 'flow'}
              onClick={() => setFlowView('flow')}
            >
              <Workflow size={15} />
            </Button>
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
              <span className={styles.compareLabel}>Фактическое выполнение</span>
              <strong>{displaySteps.length} шагов</strong>
              <div className={styles.compareStepGrid}>
                {displaySteps.length > 0 ? displaySteps.map((step) => (
                  <span key={step.stepKey} className={styles.compareStep}>
                    {step.order}. {step.title} · {pipelineStatusLabel(step.status)}
                  </span>
                )) : <span className={styles.compareStepMuted}>Шаги выполнения еще не сохранены</span>}
              </div>
            </div>
          </div>
        ) : null}
        <div className={styles.flowBody}>
          {emptyRuntime ? (
            <div className={styles.emptyState}>
              Для этого запуска еще нет сохраненных шагов выполнения. Проверьте трассировку запуска или журнал ошибок.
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
            {displaySteps.length} шагов в потоке{compareWithBaseline ? '' : ', эталон пропускается'} · {liveConnected ? 'онлайн' : streamStatusLabel(streamStatus)}
            {reconnectAttempt > 0 ? ` · переподключение ${reconnectAttempt}` : ''} · обновлено: {formatTime(lastUpdatedAt)}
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
        <h2 className={styles.cardTitle}>Диагностика данных выполнения</h2>
        <span className={gateClass(gate?.status)}>{loading && !diagnostics ? 'Загрузка' : gateLabel(gate?.status)}</span>
      </div>
      <div className={styles.diagnosticsMetrics}>
        <div className={styles.diagnosticsMetric}>
          <span>Полнота трассировки</span>
          <strong>{percentLabel(completeness?.traceCompletenessPercent)}</strong>
        </div>
        <div className={styles.diagnosticsMetric}>
          <span>События выполнения</span>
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
      <p className={styles.diagnosticsMessage}>{gate?.message ?? 'Диагностика появится после получения данных выполнения запуска.'}</p>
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
                  <Button
                    appearance="transparent"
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
                  </Button>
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
        <h2 className={styles.cardTitle}>Аудит целостности выполнения</h2>
        <Checkbox
          className={styles.auditToggle}
          checked={failedOnly}
          onChange={(event) => setFailedOnly(event.currentTarget.checked)}
        >
          Только с ошибками
        </Checkbox>
      </div>
      <div className={styles.auditSummary}>
        <span>Всего: <strong>{audit?.runCount ?? 0}</strong></span>
        <span>Пройдено: <strong>{audit?.passedCount ?? 0}</strong></span>
        <span>Предупреждения: <strong>{audit?.warningCount ?? 0}</strong></span>
        <span>Ошибки: <strong>{audit?.failedCount ?? 0}</strong></span>
      </div>
      <div className={styles.auditTrend} aria-label="Тренд полноты данных выполнения">
        {trend.length > 0 ? trend.map((run) => (
          <span
            key={run.runId}
            title={`${run.runId}: ${percentLabel(run.completeness?.traceCompletenessPercent)}`}
            className={cspClassName({ height: `${Math.max(8, Math.round(run.completeness?.traceCompletenessPercent ?? 0))}%` })}
          />
        )) : <small>{loading ? 'Загрузка аудита...' : 'Нет запусков для аудита'}</small>}
      </div>
      <div className={styles.auditRuns}>
        {runs.slice(0, 5).map((run) => (
          <Button key={run.runId} appearance="subtle" className={styles.auditRun} onClick={() => onNavigate(`/agentops/run-inspector?runId=${run.runId}`)}>
            <span>{run.runId.slice(0, 8)}</span>
            <strong>{gateLabel(run.qualityGate?.status)}</strong>
            <em>{percentLabel(run.completeness?.traceCompletenessPercent)}</em>
          </Button>
        ))}
      </div>
    </div>
  );
};

const PreviewRail = ({
  preview,
  estimate,
  simulation,
  overview,
  loading,
  onOpenRiskMatrix,
}: {
  preview?: ScenarioBuilderPreviewResponse;
  estimate?: ScenarioBuilderEstimateResponse;
  simulation?: ScenarioBuilderSimulationResponse;
  overview?: ScenarioBuilderOverviewResponse;
  loading: boolean;
  onOpenRiskMatrix: () => void;
}) => {
  const summary = overview?.scoreSummary;
  const usage = overview?.usage;
  const timing = overview?.timing;
  const baseline = overview?.baselineComparison;
  const criteria = overview?.criteria ?? [];
  const readiness = overview?.readiness;
  const qualityGate = overview?.qualityGate;
  const runHistory = overview?.runHistory ?? [];
  const overviewRisks = overview?.risks ?? [];
  const risks = overviewRisks.length > 0 ? overviewRisks : estimate?.risks ?? [];
  const thresholdLabel = summary?.thresholdPercent !== undefined && summary?.thresholdPercent !== null
    ? formatPercent(summary.thresholdPercent)
    : preview?.qualityThresholdLabel ?? '-';
  const passLabel = summary?.totalCount ? `${summary.passedCount ?? 0} / ${summary.totalCount}` : '-';
  const failedLabel = summary?.failedCount !== undefined && summary?.failedCount !== null ? `${summary.failedCount}` : '-';

  return (
    <aside className={styles.rightColumn}>
      <div className={`${styles.card} ${styles.railCard}`}>
        <div className={styles.railHeader}>
          <div>
            <h2>Предпросмотр сценария</h2>
            <span className={styles.railSubline}>{loading ? 'Обновляем сводку...' : overviewStatusLabel(readiness?.status ?? summary?.status)}</span>
          </div>
          <Bot size={17} />
        </div>
        <div className={styles.overviewGrid}>
          <div className={styles.overviewKpiLarge}>
            <span>Общий балл</span>
            <strong>{formatScoreFraction(overview)}</strong>
            <em>Порог {thresholdLabel}</em>
          </div>
          <div className={styles.overviewKpi}>
            <span>Пройдено</span>
            <strong>{passLabel}</strong>
            <em>{formatPercent(summary?.passRate)}</em>
          </div>
          <div className={styles.overviewKpi}>
            <span>Провалено</span>
            <strong>{failedLabel}</strong>
            <em>{summary?.status ? overviewStatusLabel(summary.status) : '-'}</em>
          </div>
          <div className={styles.overviewKpi}>
            <span>Средняя длит.</span>
            <strong>{formatSeconds(timing?.averageDurationSeconds)}</strong>
            <em>{estimate ? `план ~ ${estimate.totalDurationMinutes} мин` : '-'}</em>
          </div>
          <div className={styles.overviewKpi}>
            <span>Токены</span>
            <strong>{formatCompact(usage?.totalTokens ?? estimate?.inputTokens)}</strong>
            <em>всего</em>
          </div>
          <div className={styles.overviewKpi}>
            <span>Стоимость</span>
            <strong>{formatMoney(usage?.costUsd ?? estimate?.estimatedCostUsd)}</strong>
            <em>{usage ? 'факт/оценка' : 'оценка'}</em>
          </div>
        </div>
      </div>

      <ScenarioBuilderQualityGateCard
        qualityGate={qualityGate}
        statusLabel={overviewStatusLabel}
        attention={summary?.status === 'failed' || qualityGate?.status === 'blocked'}
      />
      <ScenarioBuilderSimulationCard simulation={simulation} />

      <div className={`${styles.card} ${styles.railCard}`}>
        <div className={styles.railHeader}>
          <h2>Параметры</h2>
          <span className={styles.muted}>{preview?.datasetSampleCount ?? 0} примеров</span>
        </div>
        <div className={styles.previewRows}>
          <PreviewRow label="Агент" value={preview?.agentName ?? '-'} />
          <PreviewRow label="Модель" value={preview?.modelName ?? '-'} />
          <PreviewRow label="Датасет" value={preview?.datasetName ?? '-'} />
          <PreviewRow label="Тип проверки" value={preview?.checkTypeLabel ?? '-'} />
          <PreviewRow label="JSON-ответ" value={preview?.expectedJsonSchemaName ?? '-'} />
        </div>
      </div>

      <ScenarioBuilderRunHistoryCard
        history={runHistory}
        formatNumber={formatNumber}
        statusLabel={overviewStatusLabel}
      />

      <div className={`${styles.card} ${styles.railCard}`}>
        <div className={styles.railHeader}>
          <h2>Сравнение с эталоном</h2>
          <strong className={styles.metricValue}>{formatSignedPercent(baseline?.deltaPercent)}</strong>
        </div>
        <div className={styles.previewRows}>
          <PreviewRow label="Текущий балл" value={formatNumber(baseline?.currentScore ?? summary?.score)} />
          <PreviewRow label="Эталон" value={baseline?.baselineFound ? formatNumber(baseline?.baselineScore) : (preview?.baselineLabel ?? 'не выбран')} />
          <PreviewRow label="Статус" value={baseline?.enabled ? overviewStatusLabel(baseline.status) : 'не включено'} />
        </div>
        {baseline?.series?.length ? (
          <div className={styles.sparkline} aria-label="Динамика сравнения с эталоном">
            {baseline.series.slice(-8).map((point) => {
              const currentHeight = Math.max(8, Math.min(100, Math.round(((point.current ?? 0) <= 1 ? (point.current ?? 0) * 100 : (point.current ?? 0)))));
              const baselineHeight = Math.max(8, Math.min(100, Math.round(((point.baseline ?? 0) <= 1 ? (point.baseline ?? 0) * 100 : (point.baseline ?? 0)))));
              return (
                <span key={point.label} title={`${point.label}: ${formatNumber(point.current)} / ${formatNumber(point.baseline)}`}>
                  <i className={cspClassName({ height: `${baselineHeight}%` })} />
                  <b className={cspClassName({ height: `${currentHeight}%` })} />
                </span>
              );
            })}
          </div>
        ) : null}
      </div>

      <div className={`${styles.card} ${styles.railCard}`}>
        <div className={styles.railHeader}>
          <h2>Оценка по критериям</h2>
          <span className={styles.muted}>{criteria.length || 0}</span>
        </div>
        {criteria.length > 0 ? (
          <div className={styles.criteriaTable}>
            {criteria.slice(0, 5).map((item) => {
              const status = item.status?.toUpperCase();
              return (
                <div key={`${item.code}-${item.metricCode ?? ''}`} className={styles.criteriaRow} title={item.explanation ?? undefined}>
                  <span>
                    {item.name}
                    {item.metricCode ? <small>{item.metricCode}</small> : null}
                  </span>
                  <em>{formatNumber(item.weight, 2)}</em>
                  <strong>{formatNumber(item.score, 2)} / {formatNumber(item.threshold, 2)}</strong>
                  <i className={status === 'FAILED' ? styles.gateFailed : status === 'WARNING' ? styles.gateWarning : styles.gatePassed}>
                    {overviewStatusLabel(item.status)}
                  </i>
                </div>
              );
            })}
          </div>
        ) : (
          <p className={styles.emptyRailText}>Критерии появятся после сохранения сценария или запуска.</p>
        )}
      </div>

      <div className={`${styles.card} ${styles.railCard}`}>
        <div className={styles.railHeader}>
          <h2>Риски и предупреждения</h2>
          <span className={styles.muted}>{risks.length} обнаружено</span>
        </div>
        <div className={styles.riskList}>
          {risks.slice(0, 3).map((risk) => (
            <div key={risk.code} className={styles.riskItem}>
              <span className={styles.riskDot} />
              <span>{risk.title}</span>
              <span className={severityClass(risk.severity)}>{severityLabel(risk.severity)}</span>
            </div>
          ))}
          {risks.length === 0 ? <p className={styles.emptyRailText}>Критичных предупреждений нет.</p> : null}
        </div>
        <Button appearance="secondary" className={`${styles.ghostButton} ${styles.riskMatrixButton}`} onClick={onOpenRiskMatrix}>
          Открыть матрицу рисков
        </Button>
      </div>

      <div className={`${styles.card} ${styles.railCard}`}>
        <div className={styles.railHeader}>
          <h2>Готовность к запуску</h2>
          <span className={readiness?.launchEnabled ? styles.statusReady : styles.statusPending}>
            {readiness?.launchEnabled ? 'Можно запускать' : 'Проверить'}
          </span>
        </div>
        <div className={styles.readinessList}>
          {(readiness?.checks ?? []).slice(0, 6).map((check) => (
            <div
              key={check.code}
              className={`${styles.readinessItem} ${check.status?.toUpperCase() === 'PASSED' ? styles.readinessPassed : styles.readinessAttention}`}
            >
              {check.status?.toUpperCase() === 'PASSED' ? <CheckCircle2 size={15} /> : <AlertTriangle size={15} />}
              <span>
                <strong>{check.label}</strong>
                <small>{check.message}</small>
              </span>
            </div>
          ))}
          {!readiness?.checks?.length ? <p className={styles.emptyRailText}>Сводка готовности появится после черновика.</p> : null}
        </div>
      </div>
    </aside>
  );
};

const PreviewRow = ({ label, value }: { label: string; value: string }) => (
  <div className={styles.previewRow}>
    <span>{label}</span>
    <strong>{value}</strong>
  </div>
);
