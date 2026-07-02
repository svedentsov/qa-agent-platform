import { useEffect, useRef, useState } from 'react';
import {
  Archive,
  CheckCircle2,
  CopyCheck,
  FileText,
  Play,
  RefreshCw,
  ShieldCheck,
  X,
} from 'lucide-react';
import { GeneratedScenarioDetails, GeneratedScenarioSimilarity } from '../types';
import styles from '../styles/ScenarioGeneratorPage.module.css';

interface ScenarioDetailsDrawerProps {
  open: boolean;
  details?: GeneratedScenarioDetails;
  loading?: boolean;
  error?: boolean;
  onClose: () => void;
  onRetry: () => void;
  onStatus: (scenarioId: string, lifecycleStatus: string, manualApprovalStatus?: string, comment?: string) => void;
  onPublish: (scenarioId: string) => void;
  onRun: (scenarioId: string) => void;
  onDismissDuplicate: (scenarioId: string, duplicateId: string) => void;
  onArchiveCurrentDuplicate: (scenarioId: string, duplicateId: string) => void;
  onArchiveDuplicate: (scenarioId: string, duplicateId: string) => void;
}

export function ScenarioDetailsDrawer({
  open,
  details,
  loading,
  error,
  onClose,
  onRetry,
  onStatus,
  onPublish,
  onRun,
  onDismissDuplicate,
  onArchiveCurrentDuplicate,
  onArchiveDuplicate,
}: ScenarioDetailsDrawerProps) {
  const closeRef = useRef<HTMLButtonElement | null>(null);
  const [reviewComment, setReviewComment] = useState('');
  const scenario = details?.scenario;

  useEffect(() => {
    if (!open) {
      return undefined;
    }
    const timer = window.setTimeout(() => closeRef.current?.focus(), 0);
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        onClose();
      }
    };
    document.addEventListener('keydown', handleKeyDown);
    document.body.style.overflow = 'hidden';
    return () => {
      window.clearTimeout(timer);
      document.removeEventListener('keydown', handleKeyDown);
      document.body.style.overflow = '';
    };
  }, [onClose, open]);

  useEffect(() => {
    setReviewComment('');
  }, [scenario?.id]);

  if (!open) {
    return null;
  }

  return (
    <div className={styles.drawerLayer} role="presentation">
      <button className={styles.drawerOverlay} type="button" aria-label="Закрыть детали сценария" onClick={onClose} />
      <aside className={styles.detailsDrawer} role="dialog" aria-modal="true" aria-label="Детали сценария">
        <header className={styles.drawerHeader}>
          <div>
            <span className={styles.drawerBreadcrumb}>Тестирование ИИ-агентов / Сценарии</span>
            <h2>{scenario?.title ?? 'Детали сценария'}</h2>
            {scenario && (
              <div className={styles.drawerBadgeRow}>
                <span className={`${styles.priorityBadge} ${styles[scenario.priority] ?? ''}`}>{priorityLabel(scenario.priority)}</span>
                <span>{typeLabel(scenario.scenarioType)}</span>
                <span>{statusLabel(scenario.lifecycleStatus)}</span>
              </div>
            )}
          </div>
          <button ref={closeRef} className={styles.iconButton} type="button" title="Закрыть" onClick={onClose}>
            <X size={18} />
          </button>
        </header>

        {loading && <DrawerSkeleton />}

        {error && !loading && (
          <div className={styles.drawerState}>
            <FileText size={26} />
            <h3>Не удалось загрузить детали</h3>
            <button className={styles.iconTextButton} type="button" onClick={onRetry}>
              <RefreshCw size={15} />
              Повторить
            </button>
          </div>
        )}

        {scenario && !loading && !error && (
          <>
            <div className={styles.drawerBody}>
              <section className={styles.drawerSummaryGrid}>
                <Metric label="Уверенность" value={formatScore(scenario.confidenceScore)} />
                <Metric label="Покрытие" value={`${formatSigned(scenario.coverageDeltaPercent ?? 0)}%`} />
                <Metric label="Стоимость" value={formatCurrency(scenario.estimatedCostUsd ?? 0)} />
                <Metric label="Время" value={`≈ ${formatSeconds(scenario.estimatedDurationSeconds ?? 0)}`} />
                <Metric label="Дубли" value={scenario.duplicateCount > 0 ? `${Math.round((scenario.duplicateScore ?? 0) * 100)}%` : 'нет'} />
              </section>

              <section className={styles.drawerSection}>
                <h3>Входные данные</h3>
                <JsonBlock value={scenario.inputPayload} />
              </section>

              <section className={styles.drawerSection}>
                <h3>Ожидаемый результат</h3>
                <JsonBlock value={scenario.expectedOutcome} />
              </section>

              <section className={styles.drawerTwoColumns}>
                <section className={styles.drawerSection}>
                  <h3>Проверяемые метрики</h3>
                  <ul>
                    {scenario.checkedMetrics.map((metric) => (
                      <li key={metric.code ?? metric.label}>{metric.label ?? metric.code}</li>
                    ))}
                  </ul>
                </section>
                <section className={styles.drawerSection}>
                  <h3>Критерии прохождения</h3>
                  <ul>
                    {scenario.passCriteria.map((criterion) => (
                      <li key={criterion.label}>{criterion.label}</li>
                    ))}
                  </ul>
                </section>
              </section>

              <section className={styles.drawerSection}>
                <h3>Контроль качества</h3>
                <div className={styles.qualityGateBox}>
                  <ShieldCheck size={18} />
                  <div>
                    <strong>{qualityStatusLabel(scenario.review?.qualityStatus)} {formatNullableScore(scenario.review?.qualityScore)}</strong>
                    <p>{scenario.review?.readyToPublish ? 'Готов к публикации после утверждения.' : 'Требует ревью перед публикацией.'}</p>
                  </div>
                </div>
                <IssueList title="Блокеры" items={scenario.review?.blockingIssues ?? []} />
                <IssueList title="Предупреждения" items={scenario.review?.warnings ?? []} />
                <IssueList title="Рекомендации" items={[...(scenario.review?.recommendations ?? []), ...(details?.recommendations ?? [])]} />
                <ReviewHistory items={scenario.review?.history ?? []} />
              </section>

              <section className={styles.drawerSection}>
                <h3>Похожие сценарии</h3>
                {scenario.similarities.length === 0 && <p className={styles.mutedText}>Сильных дублей не найдено.</p>}
                {scenario.similarities.map((item) => (
                  <SimilarityRow
                    key={`${item.scenarioId ?? item.packageScenarioId}-${item.score}`}
                    item={item}
                    scenarioId={scenario.id}
                    onDismissDuplicate={onDismissDuplicate}
                    onArchiveCurrentDuplicate={onArchiveCurrentDuplicate}
                    onArchiveDuplicate={onArchiveDuplicate}
                  />
                ))}
              </section>

              <section className={styles.drawerTwoColumns}>
                <section className={styles.drawerSection}>
                  <h3>Трассировка генерации</h3>
                  <dl className={styles.drawerDefinitionList}>
                    <div>
                      <dt>Промпт</dt>
                      <dd>{scenario.generationTrace?.promptTemplateVersion ?? 'нет данных'}</dd>
                    </div>
                    <div>
                      <dt>Конфигурация</dt>
                      <dd>{scenario.generationTrace?.generationConfigVersion ?? 'нет данных'}</dd>
                    </div>
                    <div>
                      <dt>Контроль качества</dt>
                      <dd>{qualityGateModeLabel(scenario.generationTrace?.qualityGateMode)}</dd>
                    </div>
                  </dl>
                </section>
                <section className={styles.drawerSection}>
                  <h3>Источники</h3>
                  <ul>
                    {scenario.sourceRefs.map((source) => (
                      <li key={`${source.type}-${source.id}`}>{source.label ?? source.id ?? source.type}</li>
                    ))}
                  </ul>
                </section>
              </section>
            </div>

            <footer className={styles.drawerFooter}>
              <label className={styles.reviewCommentField}>
                Комментарий ревью
                <textarea
                  value={reviewComment}
                  placeholder="Например: утверждено после проверки PII и источников"
                  onChange={(event) => setReviewComment(event.target.value)}
                />
              </label>
              <button type="button" onClick={() => onStatus(scenario.id, 'approved', 'approved', reviewComment.trim() || undefined)}>
                <CheckCircle2 size={15} />
                Утвердить
              </button>
              <button type="button" onClick={() => onStatus(scenario.id, 'draft', 'pending', reviewComment.trim() || undefined)}>В черновик</button>
              <button type="button" onClick={() => onStatus(scenario.id, 'archived', undefined, reviewComment.trim() || undefined)}>
                <Archive size={15} />
                В архив
              </button>
              <button type="button" onClick={() => onPublish(scenario.id)}>Опубликовать</button>
              <button className={styles.primaryButton} type="button" onClick={() => onRun(scenario.id)}>
                <Play size={15} />
                Запустить
              </button>
            </footer>
          </>
        )}
      </aside>
    </div>
  );
}

function ReviewHistory({
  items,
}: {
  items: NonNullable<NonNullable<GeneratedScenarioDetails['scenario']['review']>['history']>;
}) {
  if (!items.length) {
    return null;
  }
  return (
    <div className={styles.issueList}>
      <strong>История ревью</strong>
      <ul>
        {items.map((item, index) => (
          <li key={`${item.reviewedAt}-${index}`}>
            {statusLabel(item.status ?? '')}: {item.comment ?? 'без комментария'} · {item.reviewerId ?? 'unknown'}
          </li>
        ))}
      </ul>
    </div>
  );
}

function SimilarityRow({
  item,
  scenarioId,
  onDismissDuplicate,
  onArchiveCurrentDuplicate,
  onArchiveDuplicate,
}: {
  item: GeneratedScenarioSimilarity;
  scenarioId: string;
  onDismissDuplicate: (scenarioId: string, duplicateId: string) => void;
  onArchiveCurrentDuplicate: (scenarioId: string, duplicateId: string) => void;
  onArchiveDuplicate: (scenarioId: string, duplicateId: string) => void;
}) {
  const duplicateId = item.scenarioId ?? item.packageScenarioId;
  const score = Math.round((item.score ?? 0) * 100);
  return (
    <article className={styles.similarityRow}>
      <CopyCheck size={17} />
      <div>
        <strong>{score}% похожести</strong>
        <p>{item.reason ?? 'Похожий сценарий'}</p>
        <span>{item.scenarioId ? `Сгенерированный: ${item.scenarioId}` : `Пакетный: ${item.packageScenarioId}`}</span>
      </div>
      {duplicateId && (
        <div className={styles.similarityActions}>
          <button type="button" onClick={() => onDismissDuplicate(scenarioId, duplicateId)}>Оставить оба</button>
          <button type="button" onClick={() => onArchiveCurrentDuplicate(scenarioId, duplicateId)}>Архивировать текущий</button>
          {item.scenarioId && (
            <button type="button" onClick={() => onArchiveDuplicate(scenarioId, duplicateId)}>Архивировать дубль</button>
          )}
        </div>
      )}
    </article>
  );
}

function DrawerSkeleton() {
  return (
    <div className={styles.drawerSkeleton}>
      {Array.from({ length: 7 }).map((_, index) => <div key={index} />)}
    </div>
  );
}

function Metric({ label, value }: { label: string; value: string }) {
  return (
    <div>
      <span>{label}</span>
      <strong>{value}</strong>
    </div>
  );
}

function IssueList({ title, items }: { title: string; items: string[] }) {
  if (items.length === 0) {
    return null;
  }
  return (
    <div className={styles.issueList}>
      <strong>{title}</strong>
      <ul>{items.map((item) => <li key={item}>{item}</li>)}</ul>
    </div>
  );
}

function JsonBlock({ value }: { value: unknown }) {
  return <pre className={styles.jsonBlock}>{JSON.stringify(value ?? {}, null, 2)}</pre>;
}

function formatScore(value: number) {
  return Number(value ?? 0).toFixed(2);
}

function formatNullableScore(value?: number | null) {
  return typeof value === 'number' ? `· ${value.toFixed(2)}` : '';
}

function formatSigned(value: number) {
  return `${value >= 0 ? '+' : ''}${value.toFixed(1)}`;
}

function formatCurrency(value: number) {
  return `$${value.toFixed(3)}`;
}

function formatSeconds(value: number) {
  return `${value.toFixed(1)} сек.`;
}

function priorityLabel(value: string) {
  const labels: Record<string, string> = {
    low: 'Низкий',
    medium: 'Средний',
    high: 'Высокий',
    critical: 'Критичный',
  };
  return labels[value] ?? value;
}

function typeLabel(value: string) {
  const labels: Record<string, string> = {
    functional: 'Функциональный',
    regression: 'Регрессия',
    security: 'Безопасность',
    performance: 'Производительность',
    rag: 'RAG',
    contract: 'Контракт',
  };
  return labels[value] ?? value;
}

function statusLabel(value: string) {
  const labels: Record<string, string> = {
    generated: 'Сгенерирован',
    draft: 'Черновик',
    favorite: 'Избранное',
    archived: 'Архив',
    approved: 'Утвержден',
    published: 'Опубликован',
  };
  return labels[value] ?? value;
}

function qualityStatusLabel(value?: string | null) {
  const labels: Record<string, string> = {
    passed: 'Пройден',
    review: 'Нужно ревью',
    blocked: 'Есть блокеры',
    disabled: 'Отключен',
    not_reviewed: 'Без проверки',
  };
  return labels[value ?? 'not_reviewed'] ?? 'Нет данных';
}

function qualityGateModeLabel(value?: string | null) {
  const labels: Record<string, string> = {
    strict: 'Строгий',
    advisory: 'Рекомендательный',
    disabled: 'Отключен',
    not_configured: 'Без проверки',
  };
  return labels[value ?? 'not_configured'] ?? value ?? 'Без проверки';
}
