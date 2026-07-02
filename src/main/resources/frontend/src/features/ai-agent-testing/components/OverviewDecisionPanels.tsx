import React from 'react';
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
import { statusClass } from './overviewPageUi';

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