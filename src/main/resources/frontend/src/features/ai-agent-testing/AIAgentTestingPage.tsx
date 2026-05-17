import React, { useEffect, useMemo, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  Activity,
  BarChart3,
  BookOpen,
  Bot,
  Box,
  Check,
  ClipboardCheck,
  Clock3,
  ExternalLink,
  GitBranch,
  Loader2,
  Play,
  RefreshCw,
  Sparkles,
  TriangleAlert,
} from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import { getAIAgentTestingOverview } from './api';
import {
  AIAgentTestingAgent,
  AIAgentTestingAnalytics,
  AIAgentTestingRun,
  AIAgentTestingTrendPoint,
} from './types';
import styles from './AIAgentTestingPage.module.css';

const SELECTED_AGENT_STORAGE_KEY = 'ai-agent-testing.selected-agent';
const DEFAULT_TESTBENCH_AGENT = 'test-case-draft-generator';

const benefitItems = [
  'Сквозная проверка',
  'Реалистичные сценарии',
  'Детальная аналитика',
  'Повторяемо и надежно',
];

const agentOpsLinks = [
  { label: 'Инспектор запусков', path: '/agentops/run-inspector', icon: <Activity size={16} /> },
  { label: 'Трассируемость запусков', path: '/agentops/run-lineage', icon: <GitBranch size={16} /> },
  { label: 'Качество поддержки', path: '/agentops/support-quality', icon: <ClipboardCheck size={16} /> },
  { label: 'Наблюдаемость', path: '/agentops/observability', icon: <BarChart3 size={16} /> },
];

const runnerSteps = [
  { label: 'Загрузка сценария', status: 'done', duration: '00:01' },
  { label: 'Подготовка промпта', status: 'done', duration: '00:02' },
  { label: 'Запуск агента', status: 'running', duration: 'В работе' },
  { label: 'Проверки качества', status: 'pending', duration: 'Ожидает' },
  { label: 'Сохранение трассы', status: 'pending', duration: 'Ожидает' },
];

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

function getStoredAgentName(): string {
  if (typeof window === 'undefined') {
    return '';
  }
  return window.localStorage.getItem(SELECTED_AGENT_STORAGE_KEY) ?? '';
}

function getTestbenchPath(agentName?: string | null): string {
  return `/agents/${encodeURIComponent(agentName || DEFAULT_TESTBENCH_AGENT)}/testbench`;
}

function formatPercent(value?: number | null): string {
  if (value == null || Number.isNaN(value)) {
    return '-';
  }
  return `${value.toFixed(1)}%`;
}

function formatDelta(value: number, suffix = '%'): string {
  if (!Number.isFinite(value) || value === 0) {
    return `0${suffix}`;
  }
  const sign = value > 0 ? '+' : '';
  return `${sign}${value.toFixed(suffix === '%' ? 1 : 2)}${suffix}`;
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

function statusLabel(status: string): string {
  const normalized = status.toUpperCase();
  if (normalized === 'PASSED' || normalized === 'PASS' || normalized === 'SUCCESS') {
    return 'Пройден';
  }
  if (normalized === 'FAILED' || normalized === 'FAIL' || normalized === 'FAILURE') {
    return 'Провален';
  }
  if (normalized === 'RUNNING' || normalized === 'QUEUED') {
    return 'Выполняется';
  }
  if (normalized === 'READY') {
    return 'Готов';
  }
  return status || 'Неизвестно';
}

function statusClass(status: string): string {
  const normalized = status.toUpperCase();
  if (normalized === 'PASSED' || normalized === 'PASS' || normalized === 'SUCCESS' || normalized === 'READY') {
    return styles.statusPassed;
  }
  if (normalized === 'FAILED' || normalized === 'FAIL' || normalized === 'FAILURE') {
    return styles.statusFailed;
  }
  if (normalized === 'RUNNING' || normalized === 'QUEUED') {
    return styles.statusRunning;
  }
  return styles.statusNeutral;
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
  return styles.toneViolet;
}

const MiniSparkline: React.FC<{
  points: AIAgentTestingTrendPoint[];
  variant?: 'line' | 'bars';
  label: string;
}> = ({ points, variant = 'line', label }) => {
  const normalizedPoints = points.length > 0 ? points : [
    { label: '1', value: 72 },
    { label: '2', value: 84 },
    { label: '3', value: 78 },
    { label: '4', value: 91 },
    { label: '5', value: 88 },
    { label: '6', value: 96 },
  ];

  if (variant === 'bars') {
    return (
      <div className={styles.sparkBars} role="img" aria-label={label}>
        {normalizedPoints.slice(-12).map((point, index) => (
          <span
            key={`${point.label}-${index}`}
            style={{ height: `${Math.max(18, Math.min(100, point.value))}%` }}
          />
        ))}
      </div>
    );
  }

  const width = 120;
  const height = 42;
  const values = normalizedPoints.slice(-10);
  const path = values
    .map((point, index) => {
      const x = values.length === 1 ? width : (index / (values.length - 1)) * width;
      const y = height - (Math.max(0, Math.min(100, point.value)) / 100) * height;
      return `${index === 0 ? 'M' : 'L'}${x.toFixed(1)},${y.toFixed(1)}`;
    })
    .join(' ');

  return (
    <svg className={styles.sparkLine} viewBox={`0 0 ${width} ${height}`} role="img" aria-label={label}>
      <path d={path} />
    </svg>
  );
};

const SkeletonRows: React.FC<{ count: number }> = ({ count }) => (
  <>
    {Array.from({ length: count }).map((_, index) => (
      <div key={index} className={styles.skeletonRow}>
        <span />
        <span />
        <span />
      </div>
    ))}
  </>
);

const AgentCatalogPreview: React.FC<{
  agents: AIAgentTestingAgent[];
  selectedAgentName: string;
  isLoading: boolean;
  onSelect: (agent: AIAgentTestingAgent) => void;
}> = ({ agents, selectedAgentName, isLoading, onSelect }) => {
  if (isLoading) {
    return <SkeletonRows count={4} />;
  }

  if (agents.length === 0) {
    return (
      <div className={styles.emptyPreview}>
        <Bot size={18} />
        <span>Агенты не зарегистрированы</span>
      </div>
    );
  }

  return (
    <div className={styles.agentRows}>
      {agents.slice(0, 4).map((agent) => (
        <button
          key={agent.name}
          type="button"
          className={`${styles.agentRow} ${selectedAgentName === agent.name ? styles.agentRowSelected : ''}`}
          onClick={() => onSelect(agent)}
        >
          <span className={`${styles.agentAvatar} ${categoryTone(agent.category)}`}>
            <Bot size={15} />
          </span>
          <span className={styles.agentMeta}>
            <span className={styles.agentTitle}>{agent.title || agent.name}</span>
            <span className={styles.agentSubtitle}>{agent.categoryLabel || agent.category || 'Общие'}</span>
          </span>
          <span className={styles.versionPill}>{agent.level}</span>
        </button>
      ))}
    </div>
  );
};

const RunnerPreview: React.FC<{ selectedAgent?: AIAgentTestingAgent | null; isLoading: boolean }> = ({ selectedAgent, isLoading }) => (
  <div className={styles.runnerPreview}>
    <div className={styles.runnerHeader}>
      <span>{selectedAgent?.title || 'Выберите агента'}</span>
      <span className={styles.runningPill}>Готов</span>
    </div>
    <div className={styles.runnerSteps}>
      {isLoading ? (
        <SkeletonRows count={5} />
      ) : (
        runnerSteps.map((step) => (
          <div key={step.label} className={styles.runnerStep}>
            <span className={`${styles.stepIcon} ${styles[`step${step.status}`]}`}>
              {step.status === 'done' ? <Check size={12} /> : step.status === 'running' ? <Loader2 size={12} /> : null}
            </span>
            <span>{step.label}</span>
            <span>{step.duration}</span>
          </div>
        ))
      )}
    </div>
  </div>
);

const HistoryPreview: React.FC<{
  runs: AIAgentTestingRun[];
  isLoading: boolean;
  onOpenHistory: () => void;
  onOpenRun: (run: AIAgentTestingRun) => void;
}> = ({
  runs,
  isLoading,
  onOpenHistory,
  onOpenRun,
}) => {
  if (isLoading) {
    return <SkeletonRows count={4} />;
  }

  if (runs.length === 0) {
    return (
      <button type="button" className={styles.emptyPreviewButton} onClick={onOpenHistory}>
        <Clock3 size={18} />
        <span>Запусков пока нет</span>
      </button>
    );
  }

  return (
    <div className={styles.historyRows}>
      {runs.slice(0, 4).map((run) => (
        <button key={`${run.source}-${run.id}`} type="button" className={styles.historyRow} onClick={() => onOpenRun(run)}>
          <span className={styles.historyMain}>
            <span>{run.title || run.agentName}</span>
            <span>{run.agentName}</span>
          </span>
          <span className={styles.historySide}>
            <span className={`${styles.statusPill} ${statusClass(run.status)}`}>{statusLabel(run.status)}</span>
            <span>{formatRelativeTime(run.startedAt)}</span>
          </span>
        </button>
      ))}
    </div>
  );
};

const AnalyticsPreview: React.FC<{
  analytics: AIAgentTestingAnalytics;
  trend: AIAgentTestingTrendPoint[];
  isLoading: boolean;
}> = ({ analytics, trend, isLoading }) => {
  if (isLoading) {
    return <SkeletonRows count={4} />;
  }

  return (
    <div className={styles.analyticsPreview}>
      <div className={styles.metricRow}>
        <span className={styles.metricLabel}>Успешность</span>
        <span className={styles.metricValue}>{formatPercent(analytics.successRate)}</span>
        <span className={`${styles.metricDelta} ${analytics.successRateDelta < 0 ? styles.deltaNegative : styles.deltaPositive}`}>
          {formatDelta(analytics.successRateDelta)}
        </span>
        <MiniSparkline points={trend} label="Тренд успешности" />
      </div>
      <div className={styles.metricRow}>
        <span className={styles.metricLabel}>Запусков</span>
        <span className={styles.metricValue}>{analytics.totalRuns.toLocaleString('ru-RU')}</span>
        <span className={styles.metricDelta}>{analytics.runningRuns} в работе</span>
        <MiniSparkline points={trend} variant="bars" label="Тренд количества запусков" />
      </div>
      <div className={styles.metricRow}>
        <span className={styles.metricLabel}>Среднее время ответа</span>
        <span className={styles.metricValue}>{analytics.avgResponseTimeSeconds.toFixed(2)}с</span>
        <span className={`${styles.metricDelta} ${analytics.avgResponseTimeDeltaSeconds > 0 ? styles.deltaNegative : styles.deltaPositive}`}>
          {formatDelta(analytics.avgResponseTimeDeltaSeconds, 'с')}
        </span>
        <MiniSparkline points={trend.slice().reverse()} label="Тренд задержки" />
      </div>
    </div>
  );
};

interface FeatureCardProps {
  icon: React.ReactNode;
  title: string;
  body: string;
  actionLabel: string;
  onAction: () => void;
  children: React.ReactNode;
  cardRef?: React.RefObject<HTMLElement>;
}

const FeatureCard: React.FC<FeatureCardProps> = ({ icon, title, body, actionLabel, onAction, children, cardRef }) => (
  <section ref={cardRef} className={styles.featureCard} tabIndex={cardRef ? -1 : undefined}>
    <div className={styles.cardHeader}>
      <span className={styles.cardIcon}>{icon}</span>
      <h2>{title}</h2>
    </div>
    <div className={styles.previewFrame}>{children}</div>
    <p>{body}</p>
    <button type="button" className={styles.cardAction} onClick={onAction}>
      <span>{actionLabel}</span>
      <ExternalLink size={14} />
    </button>
  </section>
);

export const AIAgentTestingPage: React.FC = () => {
  const { navigate } = useRouter();
  const catalogRef = useRef<HTMLElement>(null);
  const [selectedAgentName, setSelectedAgentName] = useState(getStoredAgentName);

  const overviewQuery = useQuery({
    queryKey: ['ai-agent-testing-overview'],
    queryFn: () => getAIAgentTestingOverview(16),
  });

  const agents = overviewQuery.data?.agents ?? [];
  const recentRuns = overviewQuery.data?.recentRuns ?? [];
  const analytics = overviewQuery.data?.analytics ?? fallbackAnalytics;
  const trend = overviewQuery.data?.successTrend ?? [];

  const selectedAgent = useMemo(
    () => agents.find((agent) => agent.name === selectedAgentName) ?? null,
    [agents, selectedAgentName]
  );

  const runnableAgent = selectedAgent ?? agents[0] ?? null;
  const isLoading = overviewQuery.isLoading;
  const isError = overviewQuery.isError;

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

  useEffect(() => {
    if (selectedAgentName && agents.length > 0 && !agents.some((agent) => agent.name === selectedAgentName)) {
      setSelectedAgentName('');
    }
  }, [agents, selectedAgentName]);

  const focusCatalog = () => {
    catalogRef.current?.scrollIntoView({ behavior: 'smooth', block: 'center' });
    requestAnimationFrame(() => catalogRef.current?.focus({ preventScroll: true }));
  };

  const runTest = () => {
    navigate(getTestbenchPath(runnableAgent?.name));
  };

  const openDocumentation = () => navigate('/docs');
  const openAgents = () => navigate('/agents');
  const openHistory = () => navigate('/agent-history');
  const openAnalytics = () => navigate('/agentops/metrics-hub');
  const openScenarios = () => navigate('/ai-agent-testing/scenarios');
  const openRun = (run: AIAgentTestingRun) => {
    if (run.source === 'testbench' && run.id) {
      navigate(`/ai-agent-testing/runs/${run.id}`);
      return;
    }
    openHistory();
  };

  return (
    <div className={styles.page}>
      <div className={styles.dots} aria-hidden="true" />
      <div className={styles.content}>
        <header className={styles.topRow}>
          <h1>Тестирование AI-агентов</h1>
          <button type="button" className={styles.documentationButton} onClick={openDocumentation}>
            <BookOpen size={17} />
            <span>Документация</span>
          </button>
        </header>

        <section className={styles.hero}>
          <span className={styles.newBadge}>НОВОЕ</span>
          <h2>Тестируйте AI-агентов уверенно</h2>
          <p>Проверяйте поведение агентов, отслеживайте качество и надежность в реалистичных сценариях.</p>
          <div className={styles.ctaRow}>
            <button type="button" className={styles.primaryCta} onClick={focusCatalog}>
              <Sparkles size={18} />
              <span>{selectedAgent ? 'Сменить агента' : 'Выбрать агента'}</span>
            </button>
            <button type="button" className={styles.secondaryCta} onClick={runTest} disabled={!runnableAgent && !isLoading}>
              <Play size={18} />
              <span>{selectedAgent ? 'Запустить тест' : 'Запустить первый тест'}</span>
            </button>
          </div>
          {selectedAgent && (
            <div className={styles.selectedPill}>
              <Bot size={15} />
              <span>{selectedAgent.name}</span>
              <span>{selectedAgent.level}</span>
              <span>{selectedAgent.categoryLabel || selectedAgent.category || 'Общие'}</span>
            </div>
          )}
          <div className={styles.benefitRow}>
            {benefitItems.map((item) => (
              <span key={item} className={styles.benefitItem}>
                <span><Check size={13} /></span>
                {item}
              </span>
            ))}
          </div>
          <div className={styles.agentOpsLinks} aria-label="Навигация AgentOps">
            {agentOpsLinks.map((link) => (
              <button key={link.path} type="button" onClick={() => navigate(link.path)}>
                {link.icon}
                <span>{link.label}</span>
              </button>
            ))}
          </div>
        </section>

        {isError && (
          <div className={styles.errorBanner}>
            <TriangleAlert size={18} />
            <span>Данные обзора временно недоступны.</span>
            <button type="button" onClick={() => overviewQuery.refetch()}>
              <RefreshCw size={14} />
              Повторить
            </button>
          </div>
        )}

        <section className={styles.cardsGrid} aria-label="Рабочая область тестирования AI-агентов">
          <FeatureCard
            cardRef={catalogRef}
            icon={<Box size={18} />}
            title="Каталог агентов"
            body="Просматривайте и выбирайте AI-агентов вашей организации."
            actionLabel="Открыть каталог"
            onAction={openAgents}
          >
            <AgentCatalogPreview
              agents={agents}
              selectedAgentName={selectedAgentName}
              isLoading={isLoading}
              onSelect={(agent) => setSelectedAgentName(agent.name)}
            />
          </FeatureCard>

          <FeatureCard
            icon={<Play size={18} />}
            title="Запуск тестов"
            body="Запускайте комплексные проверки, имитирующие реальные взаимодействия пользователей."
            actionLabel="Открыть сценарии"
            onAction={openScenarios}
          >
            <RunnerPreview selectedAgent={runnableAgent} isLoading={isLoading} />
          </FeatureCard>

          <FeatureCard
            icon={<Clock3 size={18} />}
            title="История запусков"
            body="Просматривайте прошлые проверки и результаты для непрерывного контроля качества."
            actionLabel="Открыть историю"
            onAction={openHistory}
          >
            <HistoryPreview runs={recentRuns} isLoading={isLoading} onOpenHistory={openHistory} onOpenRun={openRun} />
          </FeatureCard>

          <FeatureCard
            icon={<BarChart3 size={18} />}
            title="Аналитика"
            body="Отслеживайте производительность, надежность и тренды во времени."
            actionLabel="Открыть аналитику"
            onAction={openAnalytics}
          >
            <AnalyticsPreview analytics={analytics} trend={trend} isLoading={isLoading} />
          </FeatureCard>
        </section>
      </div>
    </div>
  );
};
