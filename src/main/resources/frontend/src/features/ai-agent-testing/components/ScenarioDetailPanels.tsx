import React from 'react';
import { Button } from '../../../components';
import { platformToast as toast } from '../../../components/toast';
import { Copy, FileText, GitCompare, Pencil, TriangleAlert } from 'lucide-react';
import type {
  AIAgentTestingScenarioDetail,
  ScenarioArtifactPreviewDto,
  ScenarioExpectedResultDto,
  ScenarioVersionDiffDto,
  ScenarioVersionHistoryDto,
  ScoreTrendPointDto,
} from '../types';
import styles from '../AIAgentTestingScenarioDetailPage.module.css';
import {
  changeLabel,
  formatScore,
  readinessLabel,
  statusClass,
  toJson,
  toRussianLabel,
} from './scenarioDetailFormatters';

export const ScoreSparkline: React.FC<{ points: ScoreTrendPointDto[] }> = ({ points }) => {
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

export const JsonPanel: React.FC<{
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
          <Button type="button" className={styles.iconButton} onClick={copy} aria-label={`Скопировать ${title}`}>
            <Copy size={15} />
          </Button>
          <Button type="button" className={styles.iconButton} aria-label={`Редактировать ${title}`}>
            <Pencil size={15} />
          </Button>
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

export const BulletPanel: React.FC<{ title: string; items: string[] }> = ({ title, items }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>{title}</h2>
      <Button type="button" className={styles.iconButton} aria-label={`Редактировать ${title}`}>
        <Pencil size={15} />
      </Button>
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

export const DescriptionPanel: React.FC<{ detail: AIAgentTestingScenarioDetail }> = ({ detail }) => (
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

export const ScoreHistoryPanel: React.FC<{ points: ScoreTrendPointDto[] }> = ({ points }) => (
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

export const ExpectedResultPanel: React.FC<{ expected: ScenarioExpectedResultDto }> = ({ expected }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <div>
        <h2>Ожидаемый результат (JSON-схема)</h2>
        <div className={styles.schemaMeta}>
          Схема: {expected.schemaUri || 'не задана'}
          {expected.schemaLabel && <span>{toRussianLabel(expected.schemaLabel)}</span>}
        </div>
      </div>
      <Button type="button" className={styles.iconButton} aria-label="Редактировать ожидаемый результат">
        <Pencil size={15} />
      </Button>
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

export const ArtifactPreviewPanel: React.FC<{ previews: ScenarioArtifactPreviewDto[] }> = ({ previews }) => (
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

export const VersionHistoryPanel: React.FC<{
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

export const SkeletonPage = () => (
  <div className={styles.page}>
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
  </div>
);
