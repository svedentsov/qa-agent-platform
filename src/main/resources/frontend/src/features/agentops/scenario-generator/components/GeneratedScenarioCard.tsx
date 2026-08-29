import {
  Archive,
  CheckCircle2,
  ChevronRight,
  Clock3,
  CopyCheck,
  Droplets,
  MoreVertical,
  Play,
  ShieldCheck,
  Star,
} from 'lucide-react';
import { Checkbox } from '../../../../components';
import { GeneratedScenarioCard as Scenario, ScenarioColumnSettings } from '../types';
import styles from '../styles/ScenarioGeneratorPage.module.css';

interface GeneratedScenarioCardProps {
  scenario: Scenario;
  index: number;
  selected: boolean;
  compact?: boolean;
  onSelect: (scenarioId: string, selected: boolean) => void;
  onStatus: (scenarioId: string, lifecycleStatus: string, manualApprovalStatus?: string, comment?: string) => void;
  onPublish: (scenarioId: string) => void;
  onDetails: (scenarioId: string, focusSection?: 'similarity') => void;
  columns: ScenarioColumnSettings;
}

export function GeneratedScenarioCard({
  scenario,
  index,
  selected,
  compact,
  onSelect,
  onStatus,
  onPublish,
  onDetails,
  columns,
}: GeneratedScenarioCardProps) {
  const inputText = textValue(scenario.inputPayload.userMessage) ?? textValue(scenario.inputPayload.query) ?? 'Входные данные не указаны';
  const expectedSummary = textValue(scenario.expectedOutcome.summary) ?? 'Ожидаемый результат не указан';
  const mustMention = listValue(scenario.expectedOutcome.mustMention);
  const forbidden = listValue(scenario.expectedOutcome.forbidden);
  const confidenceLevel = confidenceClass(scenario.confidenceScore);

  return (
    <article className={`${styles.scenarioCard} ${compact ? styles.gridCard : ''}`}>
      <aside className={styles.cardMetricsRail}>
        <span className={styles.cardIndex}>{index}</span>
        <Checkbox
          className={styles.selectScenario}
          checked={selected}
          onChange={(event) => onSelect(scenario.id, event.currentTarget.checked)}
          aria-label={`Выбрать сценарий ${scenario.title}`}
        />
        {columns.confidence && <div>
          <span>Уверенность</span>
          <strong className={styles[confidenceLevel]}>{formatNumber(scenario.confidenceScore)}</strong>
          <small>{scenario.confidenceLabel ?? 'Оценка'}</small>
        </div>}
        {columns.duplicates && <div>
          <CopyCheck size={18} />
          <span>Дубликаты</span>
          <strong>{scenario.duplicateCount > 0 ? `${Math.round((scenario.duplicateScore ?? 0) * 100)}%` : 'нет'}</strong>
        </div>}
        {columns.coverage && <div>
          <Droplets size={18} />
          <span>Покрытие</span>
          <strong className={positiveClass(scenario.coverageDeltaPercent ?? 0)}>
            {formatSigned(scenario.coverageDeltaPercent ?? 0)}%
          </strong>
        </div>}
        {columns.estimate && <div>
          <Clock3 size={18} />
          <span>Оценка</span>
          <strong>{formatCurrency(scenario.estimatedCostUsd ?? 0)}</strong>
          <small>≈ {formatSeconds(scenario.estimatedDurationSeconds ?? 0)}</small>
        </div>}
      </aside>

      <div className={styles.cardBody}>
        <header className={styles.cardHeader}>
          <div>
            <div className={styles.cardTitleLine}>
              <h3>{scenario.title}</h3>
              {scenario.duplicateCount > 0 && (
                <button className={styles.similarityPill} type="button" onClick={() => onDetails(scenario.id, 'similarity')}>
                  Похож на {scenario.duplicateCount} сценария
                </button>
              )}
            </div>
            <p>{scenario.description}</p>
          </div>
          <div className={styles.cardActions}>
            <button
              type="button"
              title="В избранное"
              onClick={() => onStatus(scenario.id, 'favorite')}
            >
              <Star size={17} />
            </button>
            <button
              type="button"
              title="В архив"
              onClick={() => onStatus(scenario.id, 'archived')}
            >
              <Archive size={17} />
            </button>
            <button
              type="button"
              title="Утвердить"
              onClick={() => onStatus(scenario.id, 'approved', 'approved')}
            >
              <CheckCircle2 size={17} />
            </button>
            <button
              type="button"
              title="Опубликовать"
              onClick={() => onPublish(scenario.id)}
            >
              <Play size={17} />
            </button>
            <button type="button" title="Дополнительно">
              <MoreVertical size={17} />
            </button>
          </div>
        </header>

        <div className={styles.scenarioColumns}>
          {columns.input && <section>
            <h4>Входные данные</h4>
            <p>{inputText}</p>
            <dl>
              <div>
                <dt>Канал</dt>
                <dd>{textValue(scenario.inputPayload.channel) ?? 'web'}</dd>
              </div>
              <div>
                <dt>Домен</dt>
                <dd>{textValue(scenario.inputPayload.domain) ?? 'support'}</dd>
              </div>
            </dl>
          </section>}

          {columns.expected && <section>
            <h4>Ожидаемый результат</h4>
            <p>{expectedSummary}</p>
            {mustMention.length > 0 && (
              <ul>
                {mustMention.slice(0, 3).map((item) => <li key={item}>{item}</li>)}
              </ul>
            )}
          </section>}

          {columns.metrics && <section>
            <h4>Проверяемые метрики</h4>
            <ul>
              {scenario.checkedMetrics.slice(0, 4).map((metric) => (
                <li key={metric.code ?? metric.label}>{metric.label ?? metric.code}</li>
              ))}
            </ul>
          </section>}

          {columns.criteria && <section>
            <h4>Критерии прохождения</h4>
            <ul>
              {scenario.passCriteria.slice(0, 4).map((criterion) => (
                <li key={criterion.label}>{criterion.label}</li>
              ))}
              {forbidden.slice(0, 1).map((item) => <li key={item}>Без: {item}</li>)}
            </ul>
          </section>}
        </div>

        <footer className={styles.cardFooter}>
          <div className={styles.footerMeta}>
            <span>Негативные варианты {scenario.negativeVariantsCount}</span>
            <span>Граничные случаи {scenario.edgeCasesCount}</span>
            <span>{scenario.requiresHumanApproval ? 'Требует ручного утверждения' : 'Ручная проверка не требуется'}</span>
          </div>
          {columns.tags && <div className={styles.badgeRow}>
            <span className={`${styles.priorityBadge} ${styles[scenario.priority] ?? ''}`}>
              {priorityLabel(scenario.priority)}
            </span>
            <span className={styles.typeBadge}>{typeLabel(scenario.scenarioType)}</span>
            {scenario.tags.slice(0, 4).map((tag) => <span key={tag}>{tag}</span>)}
          </div>}
          <button className={styles.detailsButton} type="button" onClick={() => onDetails(scenario.id)}>
            Подробнее
            <ChevronRight size={15} />
          </button>
        </footer>

        {scenario.lifecycleStatus === 'published' && (
          <div className={styles.publishedNotice}>
            <ShieldCheck size={15} />
            Сценарий опубликован в пакете оценок
          </div>
        )}

        {columns.trace && <details className={styles.explainabilityPanel}>
          <summary>Объяснимость и ревью</summary>
          <div className={styles.explainabilityGrid}>
            <section>
              <h4>Контроль качества</h4>
              <p>
                {qualityStatusLabel(scenario.review?.qualityStatus)}
                {typeof scenario.review?.qualityScore === 'number' ? ` · ${scenario.review.qualityScore.toFixed(2)}` : ''}
              </p>
              <ul>
                {(scenario.review?.blockingIssues?.length ? scenario.review.blockingIssues : scenario.review?.warnings ?? [])
                  .slice(0, 4)
                  .map((item) => <li key={item}>{item}</li>)}
                {scenario.review?.readyToPublish && <li>Готов к публикации после утверждения</li>}
              </ul>
            </section>
            <section>
              <h4>Доказательства</h4>
              <ul>
                {(scenario.generationTrace?.evidenceLabels?.length ? scenario.generationTrace.evidenceLabels : scenario.sourceRefs.map((source) => source.label ?? source.id ?? source.type ?? 'источник'))
                  .slice(0, 5)
                  .map((item) => <li key={item}>{item}</li>)}
              </ul>
            </section>
            <section>
              <h4>Версии</h4>
              <dl>
                <div>
                  <dt>Промпт</dt>
                  <dd>{scenario.generationTrace?.promptTemplateVersion ?? 'нет данных'}</dd>
                </div>
                <div>
                  <dt>Конфигурация</dt>
                  <dd>{scenario.generationTrace?.generationConfigVersion ?? 'нет данных'}</dd>
                </div>
              </dl>
            </section>
            <section>
              <h4>Похожесть</h4>
              <ul>
                {scenario.similarities.length === 0 && <li>Сильных дублей не найдено</li>}
                {scenario.similarities.slice(0, 3).map((item) => (
                  <li key={`${item.scenarioId ?? item.packageScenarioId}-${item.score}`}>
                    {Math.round((item.score ?? 0) * 100)}% · {item.reason ?? 'похожий сценарий'}
                  </li>
                ))}
              </ul>
            </section>
          </div>
        </details>}
      </div>
    </article>
  );
}

function textValue(value: unknown): string | null {
  return typeof value === 'string' && value.trim() ? value.trim() : null;
}

function listValue(value: unknown): string[] {
  if (Array.isArray(value)) {
    return value.map((item) => String(item)).filter(Boolean);
  }
  if (typeof value === 'string' && value.trim()) {
    return [value.trim()];
  }
  return [];
}

function formatNumber(value: number) {
  return Number(value ?? 0).toFixed(2);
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

function confidenceClass(value: number) {
  if (value >= 0.85) {
    return 'confidenceHigh';
  }
  if (value >= 0.7) {
    return 'confidenceMedium';
  }
  return 'confidenceLow';
}

function positiveClass(value: number) {
  return value >= 0 ? styles.positiveValue : styles.negativeValue;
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
