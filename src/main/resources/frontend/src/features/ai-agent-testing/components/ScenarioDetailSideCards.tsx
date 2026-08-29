import React from 'react';
import { Button, Checkbox } from '../../../components';
import { cspClassName } from '../../../security/cspDynamicStyles';
import {
  Activity,
  BarChart3,
  CheckCircle2,
  Clock3,
  Copy,
  ExternalLink,
  FileJson,
  Pencil,
  Play,
  RefreshCw,
  ShieldCheck,
  Tag,
  Trash2,
  TriangleAlert,
  XCircle,
} from 'lucide-react';
import type {
  AIAgentTestingScenarioDetail,
  ScenarioActionDto,
  ScenarioApprovalChecklistDto,
  ScenarioAssertionDto,
  ScenarioLatestRunDto,
  ScenarioLiveRunDto,
  ScenarioReviewReadinessDto,
  ScoreTrendPointDto,
} from '../types';
import styles from '../AIAgentTestingScenarioDetailPage.module.css';
import { ScoreSparkline } from './ScenarioDetailPanels';
import {
  formatDateTime,
  formatDuration,
  formatPercentScore,
  formatScore,
  readinessLabel,
  statusClass,
  statusLabel,
  toRussianLabel,
} from './scenarioDetailFormatters';

export const LatestRunCard: React.FC<{
  latestRun?: ScenarioLatestRunDto | null;
  onOpenRun: (runId: string) => void;
}> = ({ latestRun, onOpenRun }) => {
  if (!latestRun) {
    return (
      <aside className={styles.sideCard}>
        <h2>Последний прогон</h2>
        <div className={styles.emptyMini}>Сценарий еще не запускался</div>
      </aside>
    );
  }
  const angle = `${Math.max(0, Math.min(1, latestRun.score ?? 0)) * 360}deg`;
  return (
    <aside className={styles.sideCard}>
      <div className={styles.sideHeader}>
        <h2>Последний прогон</h2>
        <span className={`${styles.badge} ${statusClass(latestRun.status)}`}>{latestRun.statusLabel}</span>
      </div>
      <div className={styles.latestRunGrid}>
        <dl>
          <div><dt>Время запуска</dt><dd>{formatDateTime(latestRun.startedAt)}</dd></div>
          <div><dt>Длительность</dt><dd>{formatDuration(latestRun.durationMs)}</dd></div>
          <div><dt>Среда</dt><dd>{toRussianLabel(latestRun.environment)}</dd></div>
          <div><dt>Запуск</dt><dd><Button type="button" className={styles.linkButton} onClick={() => onOpenRun(latestRun.runId)}>#{latestRun.runId.slice(0, 12)}</Button></dd></div>
          <div><dt>Инициатор</dt><dd>{latestRun.initiatedBy || '-'}</dd></div>
          <div><dt>Версия агента</dt><dd>{latestRun.agentVersion || '-'}</dd></div>
          <div><dt>Версия промпта</dt><dd>{latestRun.promptVersion || '-'}</dd></div>
          <div><dt>Модель</dt><dd>{latestRun.model || '-'}</dd></div>
        </dl>
        <div className={cspClassName({ '--score-angle': angle }, styles.scoreDonut)}>
          <strong>{formatScore(latestRun.score)}</strong>
          <span>/ 1.00</span>
        </div>
      </div>
      <div className={styles.scoreCaption}>Порог: {formatScore(latestRun.threshold)}</div>
    </aside>
  );
};

export const LiveRunCard: React.FC<{
  liveRun?: ScenarioLiveRunDto | null;
  onOpenRun: (runId: string) => void;
}> = ({ liveRun, onOpenRun }) => {
  if (!liveRun) {
    return (
      <aside className={styles.sideCard}>
        <h2>Live-прогон</h2>
        <div className={styles.emptyMini}>Запустите сценарий, чтобы увидеть этапы и логи выполнения</div>
      </aside>
    );
  }

  return (
    <aside className={styles.sideCard}>
      <div className={styles.sideHeader}>
        <h2>Live-прогон</h2>
        <span className={`${styles.badge} ${statusClass(liveRun.status)}`}>
          {liveRun.running ? <RefreshCw size={13} className={styles.spinIcon} /> : <Activity size={13} />}
          {liveRun.statusLabel}
        </span>
      </div>
      <div className={styles.liveProgress}>
        <div className={styles.progressTrack}>
          <span className={cspClassName({ width: `${Math.max(0, Math.min(100, liveRun.progress ?? 0))}%` })} />
        </div>
        <strong>{liveRun.progress ?? 0}%</strong>
      </div>
      <Button type="button" className={styles.linkButton} onClick={() => onOpenRun(liveRun.runId)}>
        Открыть прогон #{liveRun.runId.slice(0, 12)}
      </Button>
      <div className={styles.stageList}>
        {liveRun.stages.map((stage) => (
          <div key={`${stage.code}-${stage.timestamp || stage.label}`} className={styles.stageRow}>
            {['COMPLETED', 'PASS'].includes((stage.status || '').toUpperCase())
              ? <CheckCircle2 size={15} />
              : ['FAILED', 'FAIL', 'ERROR'].includes((stage.status || '').toUpperCase())
                ? <XCircle size={15} />
                : stage.status?.toUpperCase() === 'RUNNING'
                  ? <RefreshCw size={15} className={styles.spinIcon} />
                  : <Clock3 size={15} />}
            <div>
              <strong>{toRussianLabel(stage.label)}</strong>
              <span>{stage.message || statusLabel(stage.status)}</span>
            </div>
          </div>
        ))}
      </div>
      <div className={styles.liveScore}>
        <span>Оценочная карта</span>
        <strong>{formatPercentScore(liveRun.scorecard.totalScore)}</strong>
        <small>{liveRun.scorecard.verdictLabel || statusLabel(liveRun.scorecard.verdict)}</small>
      </div>
      <div className={styles.logList}>
        {liveRun.logs.slice(0, 4).map((log, index) => (
          <div key={`${log.source}-${index}`} className={styles.logRow}>
            <span className={styles[log.level === 'error' ? 'logError' : log.level === 'warn' ? 'logWarn' : 'logInfo']} />
            <div>
              <strong>{toRussianLabel(log.source)}</strong>
              <span>{log.message}</span>
            </div>
          </div>
        ))}
      </div>
    </aside>
  );
};

export const SmartReviewCard: React.FC<{ readiness: ScenarioReviewReadinessDto }> = ({ readiness }) => (
  <aside className={styles.sideCard}>
    <div className={styles.sideHeader}>
      <h2>Умное ревью</h2>
      <span className={`${styles.badge} ${readiness.status === 'ready' ? styles.statusSuccess : readiness.status === 'blocked' ? styles.statusDanger : styles.statusWarning}`}>
        <ShieldCheck size={13} />
        {readinessLabel(readiness.status)}
      </span>
    </div>
    <div className={styles.reviewSummary}>
      <div><span>Блокеры</span><strong>{readiness.blockerCount}</strong></div>
      <div><span>Предупреждения</span><strong>{readiness.warningCount}</strong></div>
    </div>
    <div className={styles.reviewCheckList}>
      {readiness.checks.map((check) => (
        <div key={check.code} className={styles.reviewCheckRow}>
          {check.status === 'passed' ? <CheckCircle2 size={15} /> : <TriangleAlert size={15} />}
          <div>
            <strong>{toRussianLabel(check.label)}</strong>
            <span>{toRussianLabel(check.message)}</span>
          </div>
        </div>
      ))}
    </div>
  </aside>
);

export const AssertionsCard: React.FC<{ assertions: ScenarioAssertionDto[] }> = ({ assertions }) => (
  <aside className={styles.sideCard}>
    <div className={styles.sideHeader}>
      <h2>Неуспешные проверки</h2>
      <span className={styles.countBadge}>{assertions.length}</span>
    </div>
    {assertions.length === 0 ? (
      <div className={styles.emptyMini}>Неуспешных проверок нет</div>
    ) : (
      <div className={styles.assertionList}>
        {assertions.slice(0, 5).map((assertion) => (
          <div key={`${assertion.source}-${assertion.code}`} className={styles.assertionRow}>
            <span className={styles.redDot} />
            <div>
              <strong>{assertion.code}</strong>
              <span>{assertion.message || assertion.title}</span>
            </div>
          </div>
        ))}
      </div>
    )}
  </aside>
);

export const ChecklistCard: React.FC<{
  checklist: ScenarioApprovalChecklistDto;
  pendingCode?: string | null;
  onToggle: (itemCode: string, checked: boolean) => void;
}> = ({ checklist, pendingCode, onToggle }) => (
  <aside className={styles.sideCard}>
    <div className={styles.sideHeader}>
      <h2>Чек-лист утверждения</h2>
      <span className={styles.progressText}>{checklist.completed} / {checklist.total}</span>
    </div>
    <div className={styles.progressRow}>
      <div className={styles.progressTrack}>
        <span className={cspClassName({ width: `${checklist.progressPercent}%` })} />
      </div>
      <span>{checklist.progressPercent}%</span>
    </div>
    <div className={styles.checklist}>
      {checklist.items.map((item) => (
        <Checkbox
          key={item.code}
          className={styles.checkItem}
          checked={item.checked}
          disabled={pendingCode === item.code}
          onChange={(event) => onToggle(item.code, event.target.checked)}
        >
          {item.label}
        </Checkbox>
      ))}
    </div>
    <Button type="button" className={styles.approveButton} disabled={!checklist.canApprove}>
      Утвердить сценарий
    </Button>
  </aside>
);

export const ArtifactsCard: React.FC<{ detail: AIAgentTestingScenarioDetail }> = ({ detail }) => (
  <aside className={styles.sideCard}>
    <div className={styles.sideHeader}>
      <h2>Связанные артефакты</h2>
      <span className={styles.countBadge}>{detail.artifacts.length}</span>
    </div>
    {detail.artifacts.length === 0 ? (
      <div className={styles.emptyMini}>Связанные артефакты появятся после запуска</div>
    ) : (
      <div className={styles.artifactList}>
        {detail.artifacts.map((artifact) => (
          <div key={artifact.id} className={styles.artifactRow}>
            <FileJson size={15} />
            <span>{toRussianLabel(artifact.title)}</span>
            <small>{toRussianLabel(artifact.artifactType)}</small>
          </div>
        ))}
      </div>
    )}
  </aside>
);

export const ScoreHistoryCard: React.FC<{ points: ScoreTrendPointDto[] }> = ({ points }) => (
  <aside className={styles.sideCard}>
    <div className={styles.sideHeader}>
      <h2>История оценки</h2>
      <span className={styles.selectLike}>Последние 20 прогонов</span>
    </div>
    <ScoreSparkline points={points} />
  </aside>
);

export const ActionsCard: React.FC<{
  actions: ScenarioActionDto[];
  onRun: () => void;
  onNavigate: (path: string) => void;
  running: boolean;
}> = ({ actions, onRun, onNavigate, running }) => {
  const iconFor = (code: string) => {
    if (code === 'run' || code === 'run-config') return <Play size={15} />;
    if (code === 'clone') return <Copy size={15} />;
    if (code === 'edit') return <Pencil size={15} />;
    if (code === 'compare') return <BarChart3 size={15} />;
    if (code === 'delete') return <Trash2 size={15} />;
    return <ExternalLink size={15} />;
  };
  return (
    <aside className={styles.sideCard}>
      <h2>Действия</h2>
      <div className={styles.actionsList}>
        {actions.map((action) => (
          <Button
            key={action.code}
            type="button"
            className={`${styles.actionRow} ${action.tone === 'danger' ? styles.dangerAction : ''}`}
            disabled={!action.enabled || (action.code === 'run' && running)}
            onClick={() => {
              if (action.code === 'run') {
                onRun();
                return;
              }
              if (action.path) {
                onNavigate(action.path);
              }
            }}
          >
            {action.code === 'run' && running ? <RefreshCw size={15} className={styles.spinIcon} /> : iconFor(action.code)}
            <span>{action.code === 'run' && running ? 'Запускаем...' : action.label}</span>
          </Button>
        ))}
      </div>
    </aside>
  );
};

export const TagsCard: React.FC<{ tags: string[] }> = ({ tags }) => (
  <aside className={styles.sideCard}>
    <h2>Теги</h2>
    <div className={styles.tagList}>
      {tags.map((tag) => <span key={tag} className={styles.tagPill}>{toRussianLabel(tag)}</span>)}
      <Button type="button" className={styles.addTag}><Tag size={13} /> Добавить тег</Button>
    </div>
  </aside>
);

export const AdditionalCard: React.FC<{ detail: AIAgentTestingScenarioDetail }> = ({ detail }) => (
  <aside className={styles.sideCard}>
    <h2>Дополнительно</h2>
    <dl className={styles.additionalList}>
      <div><dt>Создан</dt><dd>{formatDateTime(detail.additional.createdAt)}</dd></div>
      <div><dt>Обновлен</dt><dd>{formatDateTime(detail.additional.updatedAt)}</dd></div>
      <div><dt>Проект</dt><dd>{detail.additional.packageTitle || '-'}</dd></div>
      <div><dt>Окружение</dt><dd>{toRussianLabel(detail.additional.environment)}</dd></div>
      <div><dt>Приоритет</dt><dd>{toRussianLabel(detail.additional.priority)}</dd></div>
    </dl>
  </aside>
);
