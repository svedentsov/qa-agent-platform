import React, { useMemo } from 'react';
import { Button } from '../../../components';
import {
  Activity,
  ArrowRight,
  BarChart3,
  BookOpen,
  ClipboardCheck,
  ExternalLink,
  ShieldCheck,
  Sparkles,
  Target,
} from 'lucide-react';
import type {
  AIAgentTestingAgent,
  AIAgentTestingRun,
} from '../types';
import styles from '../AIAgentTestingPage.module.css';
import {
  formatDuration,
  isRunActive,
  isRunFailed,
  statusLabel,
} from './overviewPageState';
import { RunStatusBadge } from './RunStatusBadge';
import {
  AgentTestingDataTable,
  type AgentTestingDataTableColumn,
} from './AgentTestingDataTable';

const relatedRouteLinks = [
  { label: 'Библиотека сценариев', path: '/ai-agent-testing/scenario-library', icon: <BookOpen size={15} /> },
  { label: 'Матрица покрытия', path: '/ai-agent-testing/scenario-coverage-matrix', icon: <Target size={15} /> },
  { label: 'Качество поддержки', path: '/agentops/support-quality', icon: <ClipboardCheck size={15} /> },
  { label: 'RAG-оценка', path: '/agentops/rag-evaluation', icon: <BarChart3 size={15} /> },
];

export const DecisionRail: React.FC<{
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
          <Button appearance="primary" icon={<Target size={16} />} onClick={onOpenScenarios} disabled={!hasAgent}>
            Открыть сценарии
          </Button>
        ) : (
          <Button appearance="primary" icon={<ClipboardCheck size={16} />} onClick={onOpenResult}>
            Разобрать результат
          </Button>
        )}
        <Button appearance="secondary" icon={<Activity size={16} />} onClick={onOpenDiagnostics} disabled={!hasRun}>
          Диагностика
        </Button>
        <Button appearance="secondary" icon={<ShieldCheck size={16} />} onClick={onOpenCompare} disabled={!hasRun}>
          Эталон
        </Button>
      </div>
      <div className={styles.linkPanel}>
        <span>Библиотека и доменные оценки</span>
        {relatedRouteLinks.map((link) => (
          <a
            key={link.path}
            href={link.path}
            onClick={(event) => {
              if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
              event.preventDefault();
              onNavigatePath(link.path);
            }}
          >
            {link.icon}
            <span>{link.label}</span>
            <ArrowRight size={13} />
          </a>
        ))}
      </div>
    </aside>
  );
};

export const RecentRunsPanel: React.FC<{
  runs: AIAgentTestingRun[];
  selectedAgentName: string;
  onOpenRun: (run: AIAgentTestingRun) => void;
  onOpenHistory: () => void;
}> = ({ runs, selectedAgentName, onOpenRun, onOpenHistory }) => {
  const visibleRuns = selectedAgentName
    ? runs.filter((run) => run.agentName === selectedAgentName)
    : runs;
  const rows = visibleRuns.length > 0 ? visibleRuns : runs;
  const columns = useMemo<AgentTestingDataTableColumn<AIAgentTestingRun>[]>(() => [
    {
      columnId: 'scenario',
      label: 'Сценарий',
      minWidth: 240,
      renderCell: (run) => (
        <Button appearance="transparent" className={styles.runLink} onClick={() => onOpenRun(run)}>
          {run.title || run.id}
        </Button>
      ),
    },
    { columnId: 'agent', label: 'Агент', minWidth: 180, renderCell: (run) => <span>{run.agentName}</span> },
    {
      columnId: 'status',
      label: 'Статус',
      minWidth: 130,
      renderCell: (run) => <RunStatusBadge status={run.status} label={statusLabel(run.status)} />,
    },
    { columnId: 'verdict', label: 'Вердикт', minWidth: 130, renderCell: (run) => statusLabel(run.verdict) },
    { columnId: 'duration', label: 'Длительность', minWidth: 130, renderCell: (run) => formatDuration(run.durationMs) },
    {
      columnId: 'action',
      label: 'Действия',
      minWidth: 82,
      renderCell: (run) => (
        <Button appearance="subtle" iconOnly icon={<ArrowRight size={15} />} aria-label={`Открыть результат ${run.title || run.id}`} onClick={() => onOpenRun(run)} />
      ),
    },
  ], [onOpenRun]);

  return (
    <section className={styles.resultsPanel}>
      <div className={styles.panelHeader}>
        <div>
          <span className={styles.panelKicker}>Итоги</span>
          <h2>Последние результаты</h2>
        </div>
        <Button appearance="subtle" icon={<ExternalLink size={15} />} onClick={onOpenHistory}>
          История
        </Button>
      </div>
      <div className={styles.recentRunsGrid} data-agent-testing-table>
        <AgentTestingDataTable
          items={rows}
          columns={columns}
          getRowId={(run) => `${run.source}-${run.id}`}
          ariaLabel="Последние результаты тестирования"
          getRowLabel={(run) => run.title || run.id}
          onRowClick={onOpenRun}
          pageSize={8}
          responsiveCards
          emptyTitle="Результатов пока нет"
          emptyDescription="Запустите первый сценарий для выбранного агента."
        />
      </div>
    </section>
  );
};
