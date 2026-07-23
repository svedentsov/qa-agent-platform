import React, { useMemo, useState } from 'react';
import { Button, Field, ProgressBar, SearchBox } from '@fluentui/react-components';
import {
  Activity,
  Bot,
  CheckCircle2,
  ClipboardCheck,
  Clock3,
  ExternalLink,
  Loader2,
  Play,
  Sparkles,
  Target,
  XCircle,
} from 'lucide-react';
import type {
  AIAgentTestingAgent,
  AIAgentTestingAnalytics,
  AIAgentTestingRun,
  AIAgentTestingTrendPoint,
} from '../types';
import styles from '../AIAgentTestingPage.module.css';
import {
  formatDelta,
  formatDuration,
  formatPercent,
  formatRelativeTime,
  isRunActive,
  isRunFailed,
  isRunSuccessful,
  statusLabel,
} from './overviewPageState';
import { categoryTone, statusClass } from './overviewPageUi';
import { RunStatusBadge } from './RunStatusBadge';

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

export const KpiStrip: React.FC<{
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

export const AgentSelector: React.FC<{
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
        <Button appearance="subtle" icon={<ExternalLink size={15} />} onClick={onOpenCatalog}>
          Каталог
        </Button>
      </div>
      <Field className={styles.searchField} label="Поиск агента">
        <SearchBox
          value={query}
          onChange={(_, data) => setQuery(data.value)}
          placeholder="Название, категория или код"
        />
      </Field>
      <div className={styles.agentList} role="listbox" aria-label="Доступные агенты">
        {isLoading && Array.from({ length: 5 }).map((_, index) => (
          <div key={index} className={styles.skeletonRow} />
        ))}
        {!isLoading && filteredAgents.slice(0, 8).map((agent) => (
          <Button
            key={agent.name}
            type="button"
            role="option"
            aria-selected={selectedAgentName === agent.name}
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
          </Button>
        ))}
        {!isLoading && filteredAgents.length === 0 && (
          <div className={styles.emptyState}>Агенты не найдены</div>
        )}
      </div>
    </section>
  );
};

export const WorkflowPanel: React.FC<{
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
        <Button appearance="subtle" icon={<Target size={15} />} onClick={onOpenScenarios} disabled={!hasAgent}>
          Сценарии агента
        </Button>
      </div>
      <ol className={styles.workflowSteps} aria-label="Этапы тестирования агента">
        {steps.map((step, index) => (
          <li key={step.title} className={`${styles.workflowStep} ${styles[`step_${step.state}`]}`}>
            <span className={styles.stepIndex}>{index + 1}</span>
            <span className={styles.stepIcon}>{step.state === 'running' ? <Loader2 size={16} className={styles.spinIcon} /> : step.icon}</span>
            <span className={styles.stepText}>
              <strong>{step.title}</strong>
              <small>{step.meta}</small>
            </span>
          </li>
        ))}
      </ol>
      <div className={styles.workflowProgress}>
        <span>Выполнено этапов: {steps.filter((step) => step.state === 'complete').length} из {steps.length}</span>
        <ProgressBar
          aria-label="Прогресс этапов тестирования агента"
          aria-valuetext={`${steps.filter((step) => step.state === 'complete').length} из ${steps.length}`}
          value={steps.filter((step) => step.state === 'complete').length / steps.length}
        />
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
            <RunStatusBadge status={latestRun?.status} label={statusLabel(latestRun?.status)} />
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
        <Button appearance="primary" icon={hasRun ? <ClipboardCheck size={16} /> : <Target size={16} />} onClick={hasRun ? onOpenResult : onOpenScenarios} disabled={!hasAgent}>
          {hasRun ? 'Открыть результат' : 'Выбрать сценарий'}
        </Button>
        <Button appearance="secondary" icon={<Sparkles size={16} />} onClick={onCreateScenario} disabled={!hasAgent}>
          Новый сценарий
        </Button>
      </div>
    </section>
  );
};
