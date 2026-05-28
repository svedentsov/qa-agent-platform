import React, { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  Activity,
  ArrowRight,
  BarChart3,
  BookOpen,
  Bot,
  CheckCircle2,
  ClipboardCheck,
  Clock3,
  ExternalLink,
  Loader2,
  Play,
  RefreshCw,
  Search,
  ShieldCheck,
  Sparkles,
  Target,
  TriangleAlert,
  XCircle,
} from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import { getAIAgentTestingOverview } from './api';
import {
  AIAgentTestingAgent,
  AIAgentTestingAnalytics,
  AIAgentTestingRun,
  AIAgentTestingTrendPoint,
} from './types';
import {
  getRunDetailPath,
  getRunDiagnosticsPath,
  getScenarioBuilderPath,
  getScenariosPath,
} from './testingNavigation';
import styles from './AIAgentTestingPage.module.css';

const SELECTED_AGENT_STORAGE_KEY = 'ai-agent-testing.selected-agent';

const fallbackAnalytics: AIAgentTestingAnalytics = {
  agentsCount: 0,
  totalRuns: 0,
  passedRuns: 0,
  failedRuns: 0,
  runningRuns: 0,
  testbenchRuns: 0,
  successRate: 0,
  successRateDelta: 0,
  avgResponseTimeSeconds: 0,
  avgResponseTimeDeltaSeconds: 0,
};

const relatedRouteLinks = [
  { label: 'Библиотека сценариев', path: '/ai-agent-testing/scenario-library', icon: <BookOpen size={15} /> },
  { label: 'Матрица покрытия', path: '/ai-agent-testing/scenario-coverage-matrix', icon: <Target size={15} /> },
  { label: 'Качество поддержки', path: '/agentops/support-quality', icon: <ClipboardCheck size={15} /> },
  { label: 'RAG-оценка', path: '/agentops/rag-evaluation', icon: <BarChart3 size={15} /> },
];

function getStoredAgentName(): string {
  if (typeof window === 'undefined') {
    return '';
  }
  return window.localStorage.getItem(SELECTED_AGENT_STORAGE_KEY) ?? '';
}

function formatPercent(value?: number | null): string {
  if (value == null || Number.isNaN(value)) {
    return 'нет данных';
  }
  return `${value.toFixed(1)}%`;
}

function formatDelta(value: number, suffix = '%'): string {
  if (!Number.isFinite(value) || value === 0) {
    return `0${suffix}`;
  }
  return `${value > 0 ? '+' : ''}${value.toFixed(suffix === '%' ? 1 : 2)}${suffix}`;
}

function formatRelativeTime(value?: string | null): string {
  if (!value) {
    return 'запусков нет';
  }
  const timestamp = new Date(value).getTime();
  if (!Number.isFinite(timestamp)) {
    return 'недавно';
  }
  const diffMs = Date.now() - timestamp;
  const minutes = Math.max(1, Math.round(diffMs / 60000));
  if (minutes < 60) {
    return `${minutes} мин назад`;
  }
  const hours = Math.round(minutes / 60);
  if (hours < 24) {
    return `${hours} ч назад`;
  }
  return `${Math.round(hours / 24)} дн назад`;
}

function formatDuration(ms?: number | null): string {
  if (ms == null || Number.isNaN(ms)) {
    return '-';
  }
  if (ms < 1000) {
    return `${ms} мс`;
  }
  return `${(ms / 1000).toFixed(2)} с`;
}

function statusLabel(status?: string | null): string {
  const normalized = (status || '').toUpperCase();
  if (['PASSED', 'PASS', 'SUCCESS'].includes(normalized)) {
    return 'Пройден';
  }
  if (['FAILED', 'FAIL', 'FAILURE', 'CANCELLED'].includes(normalized)) {
    return 'Провален';
  }
  if (['RUNNING', 'QUEUED', 'IN_PROGRESS'].includes(normalized)) {
    return 'В работе';
  }
  if (normalized === 'READY') {
    return 'Готов';
  }
  if (normalized === 'COMPLETED') {
    return 'Завершён';
  }
  return status || 'Нет данных';
}

function statusClass(status?: string | null): string {
  const normalized = (status || '').toUpperCase();
  if (['PASSED', 'PASS', 'SUCCESS', 'READY', 'COMPLETED'].includes(normalized)) {
    return styles.statusPassed;
  }
  if (['FAILED', 'FAIL', 'FAILURE', 'CANCELLED'].includes(normalized)) {
    return styles.statusFailed;
  }
  if (['RUNNING', 'QUEUED', 'IN_PROGRESS'].includes(normalized)) {
    return styles.statusRunning;
  }
  return styles.statusNeutral;
}

function isRunActive(run?: AIAgentTestingRun | null): boolean {
  const normalized = (run?.status || '').toUpperCase();
  return ['RUNNING', 'QUEUED', 'IN_PROGRESS'].includes(normalized);
}

function isRunFailed(run?: AIAgentTestingRun | null): boolean {
  const normalizedStatus = (run?.status || '').toUpperCase();
  const normalizedVerdict = (run?.verdict || '').toUpperCase();
  return ['FAILED', 'FAIL', 'FAILURE', 'CANCELLED'].includes(normalizedStatus)
    || ['FAIL', 'FAILED', 'FAILURE'].includes(normalizedVerdict);
}

function isRunSuccessful(run?: AIAgentTestingRun | null): boolean {
  const normalizedStatus = (run?.status || '').toUpperCase();
  const normalizedVerdict = (run?.verdict || '').toUpperCase();
  return ['PASSED', 'SUCCESS', 'COMPLETED'].includes(normalizedStatus)
    || ['PASS', 'PASSED', 'SUCCESS'].includes(normalizedVerdict);
}

function categoryTone(category?: string | null): string {
  const normalized = (category || '').toUpperCase();
  if (normalized.includes('SECURITY') || normalized.includes('COMPLIANCE')) {
    return styles.toneRed;
  }
  if (normalized.includes('TEST') || normalized.includes('TMS') || normalized.includes('QUALITY')) {
    return styles.toneGreen;
  }
  if (normalized.includes('DATA') || normalized.includes('KNOWLEDGE')) {
    return styles.toneCyan;
  }
  if (normalized.includes('CODE') || normalized.includes('ARCHITECTURE')) {
    return styles.toneAmber;
  }
  return styles.toneBlue;
}

const MiniTrend: React.FC<{
  points: AIAgentTestingTrendPoint[];
  label: string;
}> = ({ points, label }) => {
  const values = points.length > 0 ? points.slice(-10) : [
    { label: '1', value: 68 },
    { label: '2', value: 76 },
    { label: '3', value: 72 },
    { label: '4', value: 84 },
    { label: '5', value: 81 },
    { label: '6', value: 90 },
  ];
  const width = 128;
  const height = 42;
  const path = values
    .map((point, index) => {
      const x = values.length === 1 ? width : (index / (values.length - 1)) * width;
      const y = height - (Math.max(0, Math.min(100, point.value)) / 100) * height;
      return `${index === 0 ? 'M' : 'L'}${x.toFixed(1)},${y.toFixed(1)}`;
    })
    .join(' ');

  return (
    <svg className={styles.miniTrend} viewBox={`0 0 ${width} ${height}`} role="img" aria-label={label}>
      <path d={path} />
    </svg>
  );
};

const StatusIcon: React.FC<{ run?: AIAgentTestingRun | null }> = ({ run }) => {
  if (isRunActive(run)) {
    return <Loader2 size={15} className={styles.spinIcon} />;
  }
  if (isRunFailed(run)) {
    return <XCircle size={15} />;
  }
  if (isRunSuccessful(run)) {
    return <CheckCircle2 size={15} />;
  }
  return <Clock3 size={15} />;
};

const KpiStrip: React.FC<{
  analytics: AIAgentTestingAnalytics;
  trend: AIAgentTestingTrendPoint[];
}> = ({ analytics, trend }) => (
  <section className={styles.kpiStrip} aria-label="Сводка тестирования">
    <div className={styles.kpiCell}>
      <span><Bot size={15} /> Агенты</span>
      <strong>{analytics.agentsCount.toLocaleString('ru-RU')}</strong>
      <small>{analytics.testbenchRuns.toLocaleString('ru-RU')} прогонов на стенде</small>
    </div>
    <div className={styles.kpiCell}>
      <span><Activity size={15} /> Запуски</span>
      <strong>{analytics.totalRuns.toLocaleString('ru-RU')}</strong>
      <small>{analytics.runningRuns.toLocaleString('ru-RU')} сейчас в работе</small>
    </div>
    <div className={styles.kpiCell}>
      <span><CheckCircle2 size={15} /> Успешность</span>
      <strong>{formatPercent(analytics.successRate)}</strong>
      <small className={analytics.successRateDelta < 0 ? styles.deltaNegative : styles.deltaPositive}>
        {formatDelta(analytics.successRateDelta)}
      </small>
    </div>
    <div className={styles.kpiCell}>
      <span><Clock3 size={15} /> Время ответа</span>
      <strong>{analytics.avgResponseTimeSeconds.toFixed(2)} с</strong>
      <small className={analytics.avgResponseTimeDeltaSeconds > 0 ? styles.deltaNegative : styles.deltaPositive}>
        {formatDelta(analytics.avgResponseTimeDeltaSeconds, ' с')}
      </small>
    </div>
    <div className={styles.kpiTrend}>
      <span>Тренд качества</span>
      <MiniTrend points={trend} label="Тренд успешности прогонов" />
    </div>
  </section>
);

const AgentSelector: React.FC<{
  agents: AIAgentTestingAgent[];
  selectedAgentName: string;
  isLoading: boolean;
  onSelect: (agentName: string) => void;
  onOpenCatalog: () => void;
}> = ({ agents, selectedAgentName, isLoading, onSelect, onOpenCatalog }) => {
  const [query, setQuery] = useState('');
  const filteredAgents = useMemo(() => {
    const normalized = query.trim().toLowerCase();
    if (!normalized) {
      return agents;
    }
    return agents.filter((agent) => (
      agent.name.toLowerCase().includes(normalized)
      || agent.title.toLowerCase().includes(normalized)
      || (agent.categoryLabel || agent.category || '').toLowerCase().includes(normalized)
    ));
  }, [agents, query]);

  return (
    <section className={styles.panel}>
      <div className={styles.panelHeader}>
        <div>
          <span className={styles.panelKicker}>Шаг 1</span>
          <h2>Агент</h2>
        </div>
        <button type="button" className={styles.ghostButton} onClick={onOpenCatalog}>
          <ExternalLink size={15} />
          Каталог
        </button>
      </div>
      <label className={styles.searchBox}>
        <Search size={15} />
        <input
          value={query}
          onChange={(event) => setQuery(event.target.value)}
          placeholder="Найти агента"
        />
      </label>
      <div className={styles.agentList}>
        {isLoading && Array.from({ length: 5 }).map((_, index) => (
          <div key={index} className={styles.skeletonRow} />
        ))}
        {!isLoading && filteredAgents.slice(0, 8).map((agent) => (
          <button
            key={agent.name}
            type="button"
            className={`${styles.agentRow} ${selectedAgentName === agent.name ? styles.agentRowSelected : ''}`}
            onClick={() => onSelect(agent.name)}
          >
            <span className={`${styles.agentAvatar} ${categoryTone(agent.category)}`}>
              <Bot size={15} />
            </span>
            <span className={styles.agentText}>
              <strong>{agent.title || agent.name}</strong>
              <small>{agent.name} · {agent.categoryLabel || agent.category || 'Без категории'}</small>
            </span>
            <span className={styles.agentStats}>
              <strong>{agent.level}</strong>
              <small>{formatPercent(agent.successRate)}</small>
            </span>
          </button>
        ))}
        {!isLoading && filteredAgents.length === 0 && (
          <div className={styles.emptyState}>Агенты не найдены</div>
        )}
      </div>
    </section>
  );
};

const WorkflowPanel: React.FC<{
  agent?: AIAgentTestingAgent | null;
  latestRun?: AIAgentTestingRun | null;
  onOpenScenarios: () => void;
  onCreateScenario: () => void;
  onOpenResult: () => void;
}> = ({
  agent,
  latestRun,
  onOpenScenarios,
  onCreateScenario,
  onOpenResult,
}) => {
  const hasAgent = Boolean(agent);
  const hasRun = Boolean(latestRun);
  const runActive = isRunActive(latestRun);
  const runFailed = isRunFailed(latestRun);
  const runSuccessful = isRunSuccessful(latestRun);
  const steps = [
    {
      icon: <Bot size={16} />,
      title: 'Выбран агент',
      meta: agent?.name || 'ожидает выбора',
      state: hasAgent ? 'complete' : 'active',
    },
    {
      icon: <Target size={16} />,
      title: 'Подобран сценарий',
      meta: hasRun ? latestRun?.title || 'последний прогон' : 'каталог сценариев',
      state: !hasAgent ? 'idle' : hasRun ? 'complete' : 'active',
    },
    {
      icon: <Play size={16} />,
      title: 'Выполнен прогон',
      meta: latestRun ? statusLabel(latestRun.status) : 'нет прогона',
      state: !hasRun ? 'idle' : runActive ? 'running' : runFailed ? 'blocked' : 'complete',
    },
    {
      icon: <ClipboardCheck size={16} />,
      title: 'Получен итог',
      meta: latestRun ? statusLabel(latestRun.verdict || latestRun.status) : 'ожидает прогона',
      state: runSuccessful ? 'complete' : runFailed ? 'blocked' : hasRun ? 'active' : 'idle',
    },
  ];

  return (
    <section className={styles.panel}>
      <div className={styles.panelHeader}>
        <div>
          <span className={styles.panelKicker}>Маршрут</span>
          <h2>Путь к результату</h2>
        </div>
        <button type="button" className={styles.ghostButton} onClick={onOpenScenarios} disabled={!hasAgent}>
          <Target size={15} />
          Сценарии агента
        </button>
      </div>
      <div className={styles.workflowSteps}>
        {steps.map((step, index) => (
          <div key={step.title} className={`${styles.workflowStep} ${styles[`step_${step.state}`]}`}>
            <span className={styles.stepIndex}>{index + 1}</span>
            <span className={styles.stepIcon}>{step.state === 'running' ? <Loader2 size={16} className={styles.spinIcon} /> : step.icon}</span>
            <span className={styles.stepText}>
              <strong>{step.title}</strong>
              <small>{step.meta}</small>
            </span>
          </div>
        ))}
      </div>
      <div className={styles.runSummary}>
        <div className={styles.runSummaryMain}>
          <span className={`${styles.runStatusIcon} ${latestRun ? statusClass(latestRun.status) : styles.statusNeutral}`}>
            <StatusIcon run={latestRun} />
          </span>
          <div>
            <h3>{latestRun?.title || 'Сценарий ещё не запускался'}</h3>
            <p>{agent?.title || 'Выберите агента, чтобы начать маршрут'}</p>
          </div>
        </div>
        <div className={styles.runFacts}>
          <span>
            <small>Статус</small>
            <strong>{statusLabel(latestRun?.status)}</strong>
          </span>
          <span>
            <small>Длительность</small>
            <strong>{formatDuration(latestRun?.durationMs)}</strong>
          </span>
          <span>
            <small>Запуск</small>
            <strong>{formatRelativeTime(latestRun?.startedAt)}</strong>
          </span>
        </div>
      </div>
      <div className={styles.inlineActions}>
        <button type="button" className={styles.primaryButton} onClick={hasRun ? onOpenResult : onOpenScenarios} disabled={!hasAgent}>
          {hasRun ? <ClipboardCheck size={16} /> : <Target size={16} />}
          {hasRun ? 'Открыть результат' : 'Выбрать сценарий'}
        </button>
        <button type="button" className={styles.secondaryButton} onClick={onCreateScenario} disabled={!hasAgent}>
          <Sparkles size={16} />
          Новый сценарий
        </button>
      </div>
    </section>
  );
};

const DecisionRail: React.FC<{
  agent?: AIAgentTestingAgent | null;
  latestRun?: AIAgentTestingRun | null;
  onOpenScenarios: () => void;
  onOpenResult: () => void;
  onOpenDiagnostics: () => void;
  onOpenCompare: () => void;
  onNavigatePath: (path: string) => void;
}> = ({
  agent,
  latestRun,
  onOpenScenarios,
  onOpenResult,
  onOpenDiagnostics,
  onOpenCompare,
  onNavigatePath,
}) => {
  const hasAgent = Boolean(agent);
  const hasRun = Boolean(latestRun);
  const title = !hasAgent
    ? 'Выберите агента'
    : !hasRun
      ? 'Нужен сценарий'
      : isRunActive(latestRun)
        ? 'Прогон выполняется'
        : isRunFailed(latestRun)
          ? 'Есть отклонения'
          : 'Результат готов';
  const message = !hasAgent
    ? 'Маршрут начнётся после выбора агента из каталога.'
    : !hasRun
      ? 'Откройте сценарии агента и запустите проверку с оракулом.'
      : isRunActive(latestRun)
        ? 'Откройте страницу прогона, чтобы видеть этапы и логи.'
        : isRunFailed(latestRun)
          ? 'Разберите оценочную карту, блокирующие проверки и трассу выполнения.'
          : 'Проверьте итог, сравните с эталоном и утвердите новый эталон при необходимости.';

  return (
    <aside className={styles.decisionRail}>
      <div className={styles.decisionHeader}>
        <span><Sparkles size={16} /> Следующее действие</span>
        <strong>{title}</strong>
        <p>{message}</p>
      </div>
      <div className={styles.decisionActions}>
        {!hasRun ? (
          <button type="button" className={styles.primaryButton} onClick={onOpenScenarios} disabled={!hasAgent}>
            <Target size={16} />
            Открыть сценарии
          </button>
        ) : (
          <button type="button" className={styles.primaryButton} onClick={onOpenResult}>
            <ClipboardCheck size={16} />
            Разобрать результат
          </button>
        )}
        <button type="button" className={styles.secondaryButton} onClick={onOpenDiagnostics} disabled={!hasRun}>
          <Activity size={16} />
          Диагностика
        </button>
        <button type="button" className={styles.secondaryButton} onClick={onOpenCompare} disabled={!hasRun}>
          <ShieldCheck size={16} />
          Эталон
        </button>
      </div>
      <div className={styles.linkPanel}>
        <span>Библиотека и доменные оценки</span>
        {relatedRouteLinks.map((link) => (
          <button key={link.path} type="button" onClick={() => onNavigatePath(link.path)}>
            {link.icon}
            <span>{link.label}</span>
            <ArrowRight size={13} />
          </button>
        ))}
      </div>
    </aside>
  );
};

const RecentRunsPanel: React.FC<{
  runs: AIAgentTestingRun[];
  selectedAgentName: string;
  onOpenRun: (run: AIAgentTestingRun) => void;
  onOpenHistory: () => void;
}> = ({ runs, selectedAgentName, onOpenRun, onOpenHistory }) => {
  const visibleRuns = selectedAgentName
    ? runs.filter((run) => run.agentName === selectedAgentName)
    : runs;
  const rows = visibleRuns.length > 0 ? visibleRuns : runs;

  return (
    <section className={styles.resultsPanel}>
      <div className={styles.panelHeader}>
        <div>
          <span className={styles.panelKicker}>Итоги</span>
          <h2>Последние результаты</h2>
        </div>
        <button type="button" className={styles.ghostButton} onClick={onOpenHistory}>
          <ExternalLink size={15} />
          История
        </button>
      </div>
      {rows.length === 0 ? (
        <div className={styles.emptyState}>Результатов пока нет</div>
      ) : (
        <div className={styles.runTable}>
          <div className={styles.runTableHeader}>
            <span>Сценарий</span>
            <span>Агент</span>
            <span>Статус</span>
            <span>Вердикт</span>
            <span>Время</span>
            <span />
          </div>
          {rows.slice(0, 8).map((run) => (
            <button
              key={`${run.source}-${run.id}`}
              type="button"
              className={styles.runTableRow}
              onClick={() => onOpenRun(run)}
            >
              <span className={styles.runTitle}>{run.title || run.id}</span>
              <span>{run.agentName}</span>
              <span className={`${styles.statusPill} ${statusClass(run.status)}`}>{statusLabel(run.status)}</span>
              <span>{statusLabel(run.verdict)}</span>
              <span>{formatDuration(run.durationMs)}</span>
              <span><ArrowRight size={15} /></span>
            </button>
          ))}
        </div>
      )}
    </section>
  );
};

export const AIAgentTestingPage: React.FC = () => {
  const { navigate } = useRouter();
  const [selectedAgentName, setSelectedAgentName] = useState(getStoredAgentName);

  const overviewQuery = useQuery({
    queryKey: ['ai-agent-testing-overview'],
    queryFn: () => getAIAgentTestingOverview(20),
  });

  const agents = overviewQuery.data?.agents ?? [];
  const recentRuns = overviewQuery.data?.recentRuns ?? [];
  const analytics = overviewQuery.data?.analytics ?? fallbackAnalytics;
  const trend = overviewQuery.data?.successTrend ?? [];
  const isLoading = overviewQuery.isLoading;

  useEffect(() => {
    if (!selectedAgentName && agents.length > 0) {
      setSelectedAgentName(agents[0].name);
      return;
    }
    if (selectedAgentName && agents.length > 0 && !agents.some((agent) => agent.name === selectedAgentName)) {
      setSelectedAgentName(agents[0]?.name ?? '');
    }
  }, [agents, selectedAgentName]);

  useEffect(() => {
    if (typeof window === 'undefined') {
      return;
    }
    if (selectedAgentName) {
      window.localStorage.setItem(SELECTED_AGENT_STORAGE_KEY, selectedAgentName);
    } else {
      window.localStorage.removeItem(SELECTED_AGENT_STORAGE_KEY);
    }
  }, [selectedAgentName]);

  const selectedAgent = useMemo(
    () => agents.find((agent) => agent.name === selectedAgentName) ?? null,
    [agents, selectedAgentName]
  );

  const latestRun = useMemo(() => (
    selectedAgent ? recentRuns.find((run) => run.agentName === selectedAgent.name) ?? null : null
  ), [recentRuns, selectedAgent]);

  const openAgentCatalog = () => navigate('/agents');
  const openDocumentation = () => navigate('/docs');
  const openHistory = () => navigate('/agent-history');
  const openScenarios = () => navigate(getScenariosPath(selectedAgent?.name));
  const openCreateScenario = () => navigate(getScenarioBuilderPath(selectedAgent?.name));
  const openRun = (run: AIAgentTestingRun) => {
    if (run.id) {
      navigate(getRunDetailPath(run.id));
      return;
    }
    openHistory();
  };
  const openLatestRun = () => {
    if (latestRun) {
      openRun(latestRun);
    }
  };
  const openDiagnostics = () => {
    if (latestRun?.id) {
      navigate(getRunDiagnosticsPath(latestRun.id));
    }
  };
  const openBaseline = () => {
    if (latestRun?.id) {
      navigate(getRunDetailPath(latestRun.id));
      return;
    }
    navigate('/agentops/metrics-hub');
  };

  return (
    <main className={styles.page}>
      <div className={styles.content}>
        <header className={styles.header}>
          <div className={styles.titleBlock}>
            <span className={styles.eyebrow}>Тестирование ИИ-агентов</span>
            <h1>Тестирование ИИ-агентов</h1>
            <p>Единый маршрут от выбора агента до результата прогона и решения по эталону.</p>
          </div>
          <div className={styles.headerActions}>
            <button type="button" className={styles.secondaryButton} onClick={() => overviewQuery.refetch()} disabled={overviewQuery.isFetching}>
              <RefreshCw size={16} className={overviewQuery.isFetching ? styles.spinIcon : undefined} />
              Обновить
            </button>
            <button type="button" className={styles.secondaryButton} onClick={openDocumentation}>
              <BookOpen size={16} />
              Документация
            </button>
          </div>
        </header>

        {overviewQuery.isError && (
          <div className={styles.errorBanner}>
            <TriangleAlert size={18} />
            <span>Данные раздела временно недоступны.</span>
            <button type="button" onClick={() => overviewQuery.refetch()}>
              Повторить
            </button>
          </div>
        )}

        <KpiStrip analytics={analytics} trend={trend} />

        <section className={styles.workspace}>
          <div className={styles.leftColumn}>
            <AgentSelector
              agents={agents}
              selectedAgentName={selectedAgentName}
              isLoading={isLoading}
              onSelect={setSelectedAgentName}
              onOpenCatalog={openAgentCatalog}
            />
          </div>
          <div className={styles.centerColumn}>
            <WorkflowPanel
              agent={selectedAgent}
              latestRun={latestRun}
              onOpenScenarios={openScenarios}
              onCreateScenario={openCreateScenario}
              onOpenResult={openLatestRun}
            />
          </div>
          <DecisionRail
            agent={selectedAgent}
            latestRun={latestRun}
            onOpenScenarios={openScenarios}
            onOpenResult={openLatestRun}
            onOpenDiagnostics={openDiagnostics}
            onOpenCompare={openBaseline}
            onNavigatePath={navigate}
          />
        </section>

        <RecentRunsPanel
          runs={recentRuns}
          selectedAgentName={selectedAgentName}
          onOpenRun={openRun}
          onOpenHistory={openHistory}
        />
      </div>
    </main>
  );
};
