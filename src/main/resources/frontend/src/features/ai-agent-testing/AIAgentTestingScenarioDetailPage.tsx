import React, { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import {
  ArrowLeft,
  Activity,
  BarChart3,
  ChevronDown,
  CheckCircle2,
  Clock3,
  Copy,
  Database,
  ExternalLink,
  FileJson,
  FileText,
  GitCompare,
  Link2,
  MoreHorizontal,
  Pencil,
  Play,
  RefreshCw,
  ShieldCheck,
  Star,
  Tag,
  Trash2,
  TriangleAlert,
  XCircle,
} from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import {
  getAIAgentTestingScenarioDetail,
  launchAIAgentTestingScenario,
  updateAIAgentTestingScenarioChecklistItem,
} from './api';
import {
  AIAgentTestingScenarioDetail,
  ScenarioActionDto,
  ScenarioApprovalChecklistDto,
  ScenarioArtifactPreviewDto,
  ScenarioAssertionDto,
  ScenarioExpectedResultDto,
  ScenarioLatestRunDto,
  ScenarioLiveRunDto,
  ScenarioReviewReadinessDto,
  ScenarioVersionDiffDto,
  ScenarioVersionHistoryDto,
  ScoreTrendPointDto,
} from './types';
import styles from './AIAgentTestingScenarioDetailPage.module.css';

type Props = {
  scenarioId: string;
};

const tabs = ['Сценарий', 'Оценка', 'Прогоны', 'Покрытие', 'Аудит'];

const statusClass = (value?: string | null): string => {
  const normalized = (value || '').toUpperCase();
  if (normalized === 'ACTIVE' || normalized === 'PASS' || normalized === 'COMPLETED') return styles.statusSuccess;
  if (normalized === 'DRAFT' || normalized === 'WARN' || normalized === 'WARNING' || normalized === 'QUEUED' || normalized === 'RUNNING') return styles.statusWarning;
  if (normalized === 'FAIL' || normalized === 'FAILED') return styles.statusDanger;
  return styles.statusMuted;
};

const formatScore = (value?: number | null): string => value == null ? '-' : value.toFixed(2);

const formatPercentScore = (value?: number | null): string => {
  if (value == null || Number.isNaN(value)) return '-';
  return value <= 1 ? `${Math.round(value * 100)}%` : `${Math.round(value)}%`;
};

const statusLabel = (value?: string | null): string => {
  const normalized = (value || '').toUpperCase();
  if (normalized === 'PASSED' || normalized === 'PASS') return 'Пройдено';
  if (normalized === 'COMPLETED') return 'Завершено';
  if (normalized === 'RUNNING' || normalized === 'IN_PROGRESS') return 'Выполняется';
  if (normalized === 'QUEUED' || normalized === 'PENDING') return 'В очереди';
  if (normalized === 'WARNING' || normalized === 'WARN') return 'Предупреждение';
  if (normalized === 'FAILED' || normalized === 'FAIL' || normalized === 'ERROR') return 'Ошибка';
  return value || '-';
};

const readinessLabel = (value?: string | null): string => {
  const normalized = (value || '').toLowerCase();
  if (normalized === 'ready') return 'Готово к утверждению';
  if (normalized === 'review') return 'Нужен разбор';
  if (normalized === 'blocked') return 'Есть блокеры';
  return value || 'Не рассчитано';
};

const changeLabel = (value?: string | null): string => {
  const normalized = (value || '').toLowerCase();
  if (normalized === 'added') return 'добавлено';
  if (normalized === 'removed') return 'удалено';
  if (normalized === 'changed') return 'изменено';
  if (normalized === 'created') return 'создано';
  return 'без изменений';
};

const formatDateTime = (value?: string | null): string => {
  if (!value) return '-';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
};

const knownRussianLabels: Record<string, string> = {
  'Quality Engineering': 'Инженерия качества',
  'Test Case Draft Generator': 'Генератор черновиков тест-кейсов',
  'TestCase Draft Agent': 'Агент черновиков тест-кейсов',
  'JSON Schema Draft-07': 'JSON-схема Draft-07',
  'Baseline v1.2': 'Эталон v1.2',
  'Scorecard': 'Оценочная карта',
  'Scorecard прогона': 'Оценочная карта прогона',
  'Расчет scorecard': 'Расчет оценочной карты',
  'Изменение влияет на baseline': 'Изменение влияет на эталон',
  'Baseline доступен': 'Эталон доступен',
  'Назначьте baseline': 'Назначьте эталон',
  'Staging': 'Тестовая среда',
  'Medium': 'Средний',
  'High': 'Высокий',
  'Low': 'Низкий',
  'quality-report': 'Отчет о качестве',
  'dataset': 'Набор данных',
  'knowledge': 'Источник знаний',
  'prompt': 'Промпт',
  'agent': 'Агент',
  'baseline': 'Эталон',
  'authentication': 'авторизация',
  'draft': 'черновик',
};

const toRussianLabel = (value?: string | null): string => {
  if (!value) return '-';
  const trimmed = value.trim();
  return knownRussianLabels[trimmed] || trimmed;
};

const formatDuration = (value?: number | null): string => {
  if (value == null) return '-';
  if (value < 1000) return `${value} мс`;
  return `${(value / 1000).toFixed(2)} с`;
};

const toJson = (value: unknown): string => JSON.stringify(value ?? {}, null, 2);

const ScoreSparkline: React.FC<{ points: ScoreTrendPointDto[] }> = ({ points }) => {
  const visible = points.slice(-20);
  const width = 300;
  const height = 120;
  const padding = 12;
  const coordinates = visible.map((point, index) => {
    const x = visible.length <= 1
      ? width / 2
      : padding + index * ((width - padding * 2) / (visible.length - 1));
    const score = Math.max(0, Math.min(1, point.score ?? 0));
    const y = height - padding - score * (height - padding * 2);
    return { x, y, point };
  });
  const path = coordinates.map(({ x, y }) => `${x},${y}`).join(' ');
  const threshold = visible.find((point) => point.threshold != null)?.threshold ?? 0.8;
  const thresholdY = height - padding - threshold * (height - padding * 2);

  if (visible.length === 0) {
    return <div className={styles.emptyMini}>Истории оценок пока нет</div>;
  }

  return (
    <svg className={styles.sparkline} viewBox={`0 0 ${width} ${height}`} role="img" aria-label="История оценки">
      <line x1={padding} x2={width - padding} y1={thresholdY} y2={thresholdY} className={styles.thresholdLine} />
      <polyline points={path} className={styles.scoreLine} />
      {coordinates.map(({ x, y, point }) => (
        <circle key={point.runId || `${x}-${y}`} cx={x} cy={y} r="3.5" className={styles.scorePoint}>
          <title>{`${point.label}: ${formatScore(point.score)}`}</title>
        </circle>
      ))}
    </svg>
  );
};

const JsonPanel: React.FC<{
  title: string;
  value: Record<string, unknown>;
  emptyText: string;
}> = ({ title, value, emptyText }) => {
  const json = toJson(value);
  const lines = json.split('\n');
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(json);
      toast.success('JSON скопирован');
    } catch {
      toast.error('Не удалось скопировать JSON');
    }
  };

  return (
    <section className={styles.panel}>
      <div className={styles.panelHeader}>
        <h2>{title}</h2>
        <div className={styles.panelTools}>
          <span className={styles.selectLike}>JSON</span>
          <button type="button" className={styles.iconButton} onClick={copy} aria-label={`Скопировать ${title}`}>
            <Copy size={15} />
          </button>
          <button type="button" className={styles.iconButton} aria-label={`Редактировать ${title}`}>
            <Pencil size={15} />
          </button>
        </div>
      </div>
      <div className={styles.panelBody}>
        {Object.keys(value || {}).length === 0 ? (
          <div className={styles.emptyBlock}>{emptyText}</div>
        ) : (
          <pre className={styles.codeBlock}>
            {lines.map((line, index) => (
              <span key={`${index}-${line}`} className={styles.codeLine}>
                <span className={styles.lineNumber}>{index + 1}</span>
                <code>{line}</code>
              </span>
            ))}
          </pre>
        )}
      </div>
    </section>
  );
};

const BulletPanel: React.FC<{ title: string; items: string[] }> = ({ title, items }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>{title}</h2>
      <button type="button" className={styles.iconButton} aria-label={`Редактировать ${title}`}>
        <Pencil size={15} />
      </button>
    </div>
    <div className={styles.panelBody}>
      {items.length === 0 ? (
        <div className={styles.emptyBlock}>Данные не заданы</div>
      ) : (
        <ul className={styles.bulletList}>
          {items.map((item) => <li key={item}>{item}</li>)}
        </ul>
      )}
    </div>
  </section>
);

const DescriptionPanel: React.FC<{ detail: AIAgentTestingScenarioDetail }> = ({ detail }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Готовность к запуску</h2>
      <span className={`${styles.badge} ${statusClass(detail.reviewReadiness.status)}`}>
        {readinessLabel(detail.reviewReadiness.status)}
      </span>
    </div>
    <div className={styles.panelBody}>
      <div className={styles.readinessGrid}>
        <div>
          <span>Оракул и ожидаемый результат</span>
          <strong>{detail.expectedResult.successCriteria.length > 0 ? 'Заданы' : 'Нужно заполнить'}</strong>
        </div>
        <div>
          <span>Эталон</span>
          <strong>{detail.meta.baseline?.runId ? 'Есть' : 'Первый эталон не выбран'}</strong>
        </div>
        <div>
          <span>Блокеры</span>
          <strong>{detail.reviewReadiness.blockerCount}</strong>
        </div>
        <div>
          <span>Предупреждения</span>
          <strong>{detail.reviewReadiness.warningCount}</strong>
        </div>
      </div>
      <p className={styles.descriptionText}>
        {detail.description.text || 'Описание сценария не задано. Проверьте входные данные, ожидаемый результат и критерии успешности перед запуском.'}
      </p>
      {detail.reviewReadiness.recommendations.length > 0 ? (
        <ul className={styles.bulletList}>
          {detail.reviewReadiness.recommendations.map((recommendation) => <li key={recommendation}>{recommendation}</li>)}
        </ul>
      ) : null}
    </div>
  </section>
);

const ScoreHistoryPanel: React.FC<{ points: ScoreTrendPointDto[] }> = ({ points }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>История запусков</h2>
      <span className={styles.selectLike}>Последние {Math.min(20, points.length || 0)}</span>
    </div>
    <div className={styles.panelBody}>
      <ScoreSparkline points={points} />
    </div>
  </section>
);

const ExpectedResultPanel: React.FC<{ expected: ScenarioExpectedResultDto }> = ({ expected }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <div>
        <h2>Ожидаемый результат (JSON-схема)</h2>
        <div className={styles.schemaMeta}>
          Схема: {expected.schemaUri || 'не задана'}
          {expected.schemaLabel && <span>{toRussianLabel(expected.schemaLabel)}</span>}
        </div>
      </div>
      <button type="button" className={styles.iconButton} aria-label="Редактировать ожидаемый результат">
        <Pencil size={15} />
      </button>
    </div>
    <div className={styles.panelBody}>
      <div className={styles.statGrid}>
        {expected.stats.map((stat) => (
          <div key={stat.label} className={styles.statPill}>
            <span>{stat.label}</span>
            <strong>{stat.value}</strong>
          </div>
        ))}
      </div>
      {expected.validationIssues.length > 0 && (
        <div className={styles.issueList}>
          {expected.validationIssues.map((issue) => (
            <div key={issue.code} className={styles.issueRow}>
              <TriangleAlert size={14} />
              <span>{issue.message}</span>
            </div>
          ))}
        </div>
      )}
      <pre className={styles.codeBlock}>{toJson(expected.schema)}</pre>
    </div>
  </section>
);

const LatestRunCard: React.FC<{ latestRun?: ScenarioLatestRunDto | null; onOpenRun: (runId: string) => void }> = ({
  latestRun,
  onOpenRun,
}) => {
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
          <div><dt>Запуск</dt><dd><button type="button" className={styles.linkButton} onClick={() => onOpenRun(latestRun.runId)}>#{latestRun.runId.slice(0, 12)}</button></dd></div>
          <div><dt>Инициатор</dt><dd>{latestRun.initiatedBy || '-'}</dd></div>
          <div><dt>Версия агента</dt><dd>{latestRun.agentVersion || '-'}</dd></div>
          <div><dt>Версия промпта</dt><dd>{latestRun.promptVersion || '-'}</dd></div>
          <div><dt>Модель</dt><dd>{latestRun.model || '-'}</dd></div>
        </dl>
        <div className={styles.scoreDonut} style={{ '--score-angle': angle } as React.CSSProperties}>
          <strong>{formatScore(latestRun.score)}</strong>
          <span>/ 1.00</span>
        </div>
      </div>
      <div className={styles.scoreCaption}>Порог: {formatScore(latestRun.threshold)}</div>
    </aside>
  );
};

const LiveRunCard: React.FC<{ liveRun?: ScenarioLiveRunDto | null; onOpenRun: (runId: string) => void }> = ({
  liveRun,
  onOpenRun,
}) => {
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
          <span style={{ width: `${Math.max(0, Math.min(100, liveRun.progress ?? 0))}%` }} />
        </div>
        <strong>{liveRun.progress ?? 0}%</strong>
      </div>
      <button type="button" className={styles.linkButton} onClick={() => onOpenRun(liveRun.runId)}>
        Открыть прогон #{liveRun.runId.slice(0, 12)}
      </button>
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

const SmartReviewCard: React.FC<{ readiness: ScenarioReviewReadinessDto }> = ({ readiness }) => (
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

const AssertionsCard: React.FC<{ assertions: ScenarioAssertionDto[] }> = ({ assertions }) => (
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

const ChecklistCard: React.FC<{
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
        <span style={{ width: `${checklist.progressPercent}%` }} />
      </div>
      <span>{checklist.progressPercent}%</span>
    </div>
    <div className={styles.checklist}>
      {checklist.items.map((item) => (
        <label key={item.code} className={styles.checkItem}>
          <input
            type="checkbox"
            checked={item.checked}
            disabled={pendingCode === item.code}
            onChange={(event) => onToggle(item.code, event.target.checked)}
          />
          <span>{item.label}</span>
        </label>
      ))}
    </div>
    <button type="button" className={styles.approveButton} disabled={!checklist.canApprove}>
      Утвердить сценарий
    </button>
  </aside>
);

const ArtifactsCard: React.FC<{ detail: AIAgentTestingScenarioDetail }> = ({ detail }) => (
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

const ArtifactPreviewPanel: React.FC<{ previews: ScenarioArtifactPreviewDto[] }> = ({ previews }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <div>
        <h2>Превью артефактов</h2>
        <div className={styles.schemaMeta}>Оценочная карта, промпт, трасса, вывод и доказательства без ухода со страницы</div>
      </div>
      <span className={styles.countBadge}>{previews.length}</span>
    </div>
    <div className={styles.panelBody}>
      {previews.length === 0 ? (
        <div className={styles.emptyBlock}>Артефакты появятся после запуска сценария</div>
      ) : (
        <div className={styles.previewGrid}>
          {previews.map((preview) => (
            <article key={preview.id} className={styles.previewTile}>
              <div className={styles.previewHeader}>
                <FileText size={16} />
                <strong>{toRussianLabel(preview.title)}</strong>
                <span>{toRussianLabel(preview.artifactType)}</span>
              </div>
              {Object.keys(preview.payload || {}).length > 0 && (
                <pre className={styles.previewCode}>{toJson(preview.payload)}</pre>
              )}
              {preview.lines.length > 0 && (
                <ul className={styles.previewLines}>
                  {preview.lines.slice(0, 6).map((line, index) => <li key={`${preview.id}-${index}`}>{line}</li>)}
                </ul>
              )}
            </article>
          ))}
        </div>
      )}
    </div>
  </section>
);

const VersionHistoryPanel: React.FC<{
  versions: ScenarioVersionHistoryDto[];
  diff?: ScenarioVersionDiffDto | null;
}> = ({ versions, diff }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <div>
        <h2>История версий и различия</h2>
        <div className={styles.schemaMeta}>
          {diff?.leftVersion ? `${diff.leftVersion} → ${diff.rightVersion}` : diff?.rightVersion || 'Версии не найдены'}
        </div>
      </div>
      <GitCompare size={17} />
    </div>
    <div className={styles.panelBody}>
      <div className={styles.versionGrid}>
        <div className={styles.versionList}>
          {versions.length === 0 ? (
            <div className={styles.emptyBlock}>История версий пока недоступна</div>
          ) : versions.map((version) => (
            <article key={version.versionId} className={version.active ? styles.activeVersionRow : styles.versionRow}>
              <div>
                <strong>{version.version}</strong>
                <span>{version.model || '-'} · промпт {version.promptVersion || '-'}</span>
              </div>
              <small>{version.criteriaCount} критериев · отпечаток данных {version.payloadFingerprint}</small>
            </article>
          ))}
        </div>
        <div className={styles.diffList}>
          {(diff?.items || []).map((item) => (
            <article key={`${item.section}-${item.label}`} className={styles.diffRow}>
              <div>
                <strong>{item.label}</strong>
                <span>{changeLabel(item.changeType)}</span>
              </div>
              <p>{item.leftValue} → {item.rightValue}</p>
              <small>{toRussianLabel(item.impact)}</small>
            </article>
          ))}
        </div>
      </div>
    </div>
  </section>
);

const ActionsCard: React.FC<{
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
          <button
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
          </button>
        ))}
      </div>
    </aside>
  );
};

const TagsCard: React.FC<{ tags: string[] }> = ({ tags }) => (
  <aside className={styles.sideCard}>
    <h2>Теги</h2>
    <div className={styles.tagList}>
      {tags.map((tag) => <span key={tag} className={styles.tagPill}>{toRussianLabel(tag)}</span>)}
      <button type="button" className={styles.addTag}><Tag size={13} /> Добавить тег</button>
    </div>
  </aside>
);

const AdditionalCard: React.FC<{ detail: AIAgentTestingScenarioDetail }> = ({ detail }) => (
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

const SkeletonPage = () => (
  <main className={styles.page}>
    <div className={styles.content}>
      <div className={`${styles.skeleton} ${styles.skeletonTitle}`} />
      <div className={`${styles.skeleton} ${styles.skeletonMeta}`} />
      <div className={styles.detailGrid}>
        <div>
          <div className={`${styles.skeleton} ${styles.skeletonPanel}`} />
          <div className={`${styles.skeleton} ${styles.skeletonPanel}`} />
        </div>
        <div className={styles.sideRail}>
          <div className={`${styles.skeleton} ${styles.skeletonSide}`} />
          <div className={`${styles.skeleton} ${styles.skeletonSide}`} />
        </div>
      </div>
    </div>
  </main>
);

export const AIAgentTestingScenarioDetailPage: React.FC<Props> = ({ scenarioId }) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const [activeTab, setActiveTab] = useState('Сценарий');
  const [pendingChecklistCode, setPendingChecklistCode] = useState<string | null>(null);

  const detailQuery = useQuery({
    queryKey: ['ai-agent-testing', 'scenario-detail', scenarioId],
    queryFn: () => getAIAgentTestingScenarioDetail(scenarioId),
    refetchInterval: (query) => query.state.data?.liveRun?.running ? 2500 : false,
  });

  const launchMutation = useMutation({
    mutationFn: () => launchAIAgentTestingScenario(scenarioId),
    onSuccess: (run) => {
      toast.success('Сценарий поставлен в очередь');
      queryClient.invalidateQueries({ queryKey: ['ai-agent-testing'] });
      queryClient.invalidateQueries({ queryKey: ['ai-agent-testing', 'scenario-detail', scenarioId] });
      queryClient.invalidateQueries({ queryKey: ['ai-agent-testing', 'run-detail', run.runId] });
      navigate(run.runDetailPath || `/ai-agent-testing/runs/${encodeURIComponent(run.runId)}`);
    },
    onError: () => toast.error('Не удалось запустить сценарий'),
  });

  const checklistMutation = useMutation({
    mutationFn: ({ itemCode, checked }: { itemCode: string; checked: boolean }) => (
      updateAIAgentTestingScenarioChecklistItem(scenarioId, itemCode, checked)
    ),
    onMutate: ({ itemCode }) => setPendingChecklistCode(itemCode),
    onSuccess: (checklist) => {
      queryClient.setQueryData<AIAgentTestingScenarioDetail>(
        ['ai-agent-testing', 'scenario-detail', scenarioId],
        (current) => current ? { ...current, approvalChecklist: checklist } : current
      );
    },
    onError: () => toast.error('Не удалось обновить чек-лист'),
    onSettled: () => setPendingChecklistCode(null),
  });

  const detail = detailQuery.data;
  const baselineRunId = detail?.meta.baseline?.runId;
  const latestRunId = detail?.latestRun?.runId;
  const comparePath = baselineRunId && latestRunId
    ? `/ai-agent-testing/compare?leftRunId=${baselineRunId}&rightRunId=${latestRunId}`
    : null;

  const activeActions = useMemo(() => {
    if (!detail) return [];
    return detail.actions.map((action) => action.code === 'compare' && comparePath
      ? { ...action, enabled: true, path: comparePath }
      : action);
  }, [comparePath, detail]);

  const mainTabContent = useMemo(() => {
    if (!detail) return null;
    if (activeTab === 'Оценка') {
      return (
        <>
          <ExpectedResultPanel expected={detail.expectedResult} />
          <BulletPanel title="Критерии успешности" items={detail.expectedResult.successCriteria} />
          <BulletPanel title="Проверки, требующие внимания" items={detail.failedAssertions.map((assertion) => `${assertion.title}: ${assertion.message || assertion.code}`)} />
        </>
      );
    }
    if (activeTab === 'Прогоны') {
      return (
        <>
          <ScoreHistoryPanel points={detail.scoreTrend} />
          <VersionHistoryPanel versions={detail.versions} diff={detail.versionDiff} />
        </>
      );
    }
    if (activeTab === 'Покрытие') {
      return (
        <>
          <BulletPanel title="Негативные кейсы" items={detail.expectedResult.negativeCases} />
          <BulletPanel title="Пограничные случаи" items={detail.expectedResult.boundaryCases} />
          <BulletPanel title="Требования к трассировке" items={detail.expectedResult.traceabilityRequirements} />
        </>
      );
    }
    if (activeTab === 'Аудит') {
      return (
        <>
          <ArtifactPreviewPanel previews={detail.artifactPreviews} />
          <VersionHistoryPanel versions={detail.versions} diff={detail.versionDiff} />
        </>
      );
    }
    return (
      <>
        <DescriptionPanel detail={detail} />
        <JsonPanel title="Входные данные сценария" value={detail.payload.value} emptyText="Входные данные не заданы" />
        <ExpectedResultPanel expected={detail.expectedResult} />
      </>
    );
  }, [activeTab, detail]);

  if (detailQuery.isLoading) {
    return <SkeletonPage />;
  }

  if (detailQuery.isError || !detail) {
    return (
      <main className={styles.page}>
        <div className={styles.content}>
          <section className={styles.errorState}>
            <TriangleAlert size={24} />
            <h1>Сценарий недоступен</h1>
            <p>Повторите запрос или вернитесь к списку сценариев.</p>
            <div className={styles.errorActions}>
              <button type="button" className={styles.secondaryButton} onClick={() => detailQuery.refetch()}>Повторить</button>
              <button type="button" className={styles.primaryButton} onClick={() => navigate('/ai-agent-testing/scenarios')}>К списку сценариев</button>
            </div>
          </section>
        </div>
      </main>
    );
  }

  return (
    <main className={styles.page}>
      <div className={styles.content}>
        <nav className={styles.breadcrumbs}>
          <button type="button" onClick={() => navigate('/ai-agent-testing')}>Тестирование ИИ-агентов</button>
          <span>/</span>
          <button type="button" onClick={() => navigate('/ai-agent-testing/scenarios')}>Сценарии</button>
          <span>/</span>
          <strong>{detail.header.title}</strong>
        </nav>

        <header className={styles.header}>
          <div className={styles.titleBlock}>
            <button type="button" className={styles.backButton} onClick={() => navigate('/ai-agent-testing/scenarios')}>
              <ArrowLeft size={16} />
              Сценарии
            </button>
            <div className={styles.titleRow}>
              <h1>Сценарий: {detail.header.title}</h1>
              <button type="button" className={styles.favoriteButton} aria-label="Добавить в избранное">
                <Star size={17} />
              </button>
            </div>
          </div>
          <div className={styles.headerActions}>
            <button type="button" className={styles.iconButtonLarge} aria-label="Дополнительные действия">
              <MoreHorizontal size={17} />
            </button>
            <button
              type="button"
              className={styles.secondaryButton}
              disabled={!comparePath}
              onClick={() => comparePath && navigate(comparePath)}
            >
              <BarChart3 size={16} />
              Сравнить с базовым
            </button>
            <button
              type="button"
              className={styles.primaryButton}
              disabled={launchMutation.isPending}
              onClick={() => launchMutation.mutate()}
            >
              {launchMutation.isPending ? <RefreshCw size={16} className={styles.spinIcon} /> : <Play size={16} />}
              {launchMutation.isPending ? 'Запускаем...' : 'Запустить сценарий'}
            </button>
            <button type="button" className={styles.primarySplit} aria-label="Профили запуска">
              <ChevronDown size={16} />
            </button>
          </div>
        </header>

        <section className={styles.metaStrip}>
          <div className={styles.metaTop}>
            <div className={styles.metaCell}>
              <span>Статус</span>
              <strong className={`${styles.badge} ${statusClass(detail.header.status)}`}>{detail.header.statusLabel}</strong>
              <small>ID: {detail.header.code}</small>
            </div>
            <div className={styles.metaCell}>
              <span>Владелец</span>
              <strong>{detail.header.ownerName || '-'}</strong>
              <small>{toRussianLabel(detail.header.ownerRole)}</small>
            </div>
            <div className={styles.metaCell}>
              <span>Версия</span>
              <strong>{detail.header.version || '-'}</strong>
              <button type="button">История версий</button>
            </div>
            <div className={styles.metaCell}>
              <span>Агент</span>
              <strong>{toRussianLabel(detail.header.agentTitle)}</strong>
              <small>{detail.header.agentVersion || detail.header.agentName}</small>
            </div>
            <div className={styles.metaCell}>
              <span>Версия промпта</span>
              <strong>{detail.header.promptVersion || '-'}</strong>
              <button type="button">Сравнить</button>
            </div>
            <div className={styles.metaCell}>
              <span>Модель</span>
              <strong>{detail.header.model || '-'}</strong>
              <small>Температура: {detail.header.temperature ?? '-'}</small>
            </div>
          </div>
          <div className={styles.metaBottom}>
            <div className={styles.metaCell}>
              <span>Набор данных</span>
              <strong><Database size={15} /> {detail.meta.dataset?.title || '-'}</strong>
              <small>{detail.meta.dataset?.recordCount ?? 0} записей</small>
            </div>
            <div className={styles.metaCell}>
              <span>Источник знаний</span>
              <strong><Link2 size={15} /> {detail.meta.knowledgeSource?.title || '-'}</strong>
              <small>Обновлено {formatDateTime(detail.meta.knowledgeSource?.updatedAt)}</small>
            </div>
            <div className={styles.metaCell}>
              <span>Базовый результат</span>
              <strong>{detail.meta.baseline?.version ? toRussianLabel(detail.meta.baseline.version) : 'Эталон не задан'}</strong>
              <small>{detail.meta.baseline?.metricName || 'Композитная оценка'}</small>
            </div>
          </div>
        </section>

        <div className={styles.tabs} role="tablist" aria-label="Разделы сценария">
          {tabs.map((tab) => (
            <button
              key={tab}
              type="button"
              className={tab === activeTab ? styles.activeTab : ''}
              onClick={() => setActiveTab(tab)}
            >
              {tab}
            </button>
          ))}
        </div>

        <div className={styles.detailGrid}>
          <section className={styles.mainColumn}>
            {mainTabContent}
          </section>

          <section className={styles.sideRail}>
            <LiveRunCard liveRun={detail.liveRun} onOpenRun={(runId) => navigate(`/ai-agent-testing/runs/${runId}`)} />
            <SmartReviewCard readiness={detail.reviewReadiness} />
            <aside className={styles.sideCard}>
              <div className={styles.sideHeader}>
                <h2>История оценки</h2>
                <span className={styles.selectLike}>Последние 20 прогонов</span>
              </div>
              <ScoreSparkline points={detail.scoreTrend} />
            </aside>
            <LatestRunCard latestRun={detail.latestRun} onOpenRun={(runId) => navigate(`/ai-agent-testing/runs/${runId}`)} />
            <AssertionsCard assertions={detail.failedAssertions} />
            <ArtifactsCard detail={detail} />
            <ChecklistCard
              checklist={detail.approvalChecklist}
              pendingCode={pendingChecklistCode}
              onToggle={(itemCode, checked) => checklistMutation.mutate({ itemCode, checked })}
            />
            <ActionsCard
              actions={activeActions}
              running={launchMutation.isPending}
              onRun={() => launchMutation.mutate()}
              onNavigate={navigate}
            />
            <TagsCard tags={detail.tags} />
            <AdditionalCard detail={detail} />
          </section>
        </div>
      </div>
    </main>
  );
};
