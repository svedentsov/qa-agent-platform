import { useEffect, useState } from 'react';
import { Filter, RotateCcw } from 'lucide-react';
import type { AuditEventType } from '../api/auditApiTypes';
import type { AuditUrlState, AuditView } from '../utils/auditFilterQuery';
import { auditFilterValidators, EMPTY_AUDIT_URL_STATE } from '../utils/auditFilterQuery';
import { CATEGORY_LABELS, OUTCOME_LABELS, SEVERITY_LABELS, eventTypeLabel } from '../utils/auditPresentation';
import styles from '../pages/AuditPage.module.css';

const VIEW_OPTIONS: Array<{ value: AuditView; label: string }> = [
  { value: 'all', label: 'Все' },
  { value: 'users', label: 'Пользователи' },
  { value: 'agents', label: 'Агенты' },
  { value: 'system', label: 'Система' },
  { value: 'security', label: 'Безопасность' },
];

const toLocalInput = (value?: string): string => {
  if (!value) return '';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '';
  const offset = date.getTimezoneOffset() * 60_000;
  return new Date(date.getTime() - offset).toISOString().slice(0, 16);
};

const toUtc = (value: string): string | undefined => {
  if (!value) return undefined;
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? undefined : date.toISOString();
};

const first = (values: string[]) => values[0] || '';

export const AuditFiltersBar = ({
  value,
  eventTypes,
  maxRangeDays,
  onApply,
}: {
  value: AuditUrlState;
  eventTypes: AuditEventType[];
  maxRangeDays: number;
  onApply: (next: AuditUrlState) => void;
}) => {
  const [draft, setDraft] = useState(value);
  const [fromLocal, setFromLocal] = useState(toLocalInput(value.from));
  const [toLocal, setToLocal] = useState(toLocalInput(value.to));
  const [error, setError] = useState('');

  useEffect(() => {
    setDraft(value);
    setFromLocal(toLocalInput(value.from));
    setToLocal(toLocalInput(value.to));
    setError('');
  }, [value]);

  const apply = () => {
    const from = toUtc(fromLocal);
    const to = toUtc(toLocal);
    if ((fromLocal && !from) || (toLocal && !to)) {
      setError('Проверьте начало и конец периода.');
      return;
    }
    if (from && to) {
      const range = Date.parse(to) - Date.parse(from);
      if (range <= 0 || range > maxRangeDays * 86_400_000) {
        setError(`Период должен быть положительным и не длиннее ${maxRangeDays} дней.`);
        return;
      }
    }
    const exactFields: Array<[keyof AuditUrlState, RegExp, string]> = [
      ['projectId', auditFilterValidators.uuid, 'ID проекта должен быть UUID.'],
      ['runId', auditFilterValidators.uuid, 'ID запуска должен быть UUID.'],
      ['requestId', auditFilterValidators.requestId, 'Request ID имеет недопустимый формат.'],
      ['correlationId', auditFilterValidators.requestId, 'Correlation ID имеет недопустимый формат.'],
      ['traceId', auditFilterValidators.traceId, 'Trace ID должен содержать 32 шестнадцатеричных символа.'],
    ];
    for (const [key, pattern, message] of exactFields) {
      const candidate = draft[key];
      if (typeof candidate === 'string' && candidate && !pattern.test(candidate)) {
        setError(message);
        return;
      }
    }
    setError('');
    onApply({ ...draft, from, to, eventId: undefined });
  };

  const setPreset = (milliseconds: number) => {
    const to = new Date();
    const from = new Date(to.getTime() - milliseconds);
    onApply({ ...draft, from: from.toISOString(), to: to.toISOString(), eventId: undefined });
  };

  const setView = (view: AuditView) => {
    onApply({
      ...draft,
      view,
      categories: [],
      eventTypes: [],
      outcomes: [],
      severities: [],
      eventId: undefined,
    });
  };

  const applyPrimaryFilter = (
    key: 'categories' | 'eventTypes' | 'outcomes' | 'severities',
    selected: string,
  ) => {
    const next: AuditUrlState = {
      ...draft,
      [key]: selected ? [selected] : [],
      eventId: undefined,
    };
    if (key === 'categories') next.view = 'all';
    setDraft(next);
    setError('');
    onApply(next);
  };

  const reset = () => {
    const empty = { ...EMPTY_AUDIT_URL_STATE };
    setDraft(empty);
    setFromLocal('');
    setToLocal('');
    setError('');
    onApply(empty);
  };

  return (
    <section className={styles.filters} aria-label="Фильтры аудита">
      <div className={styles.quickViews} role="group" aria-label="Быстрые представления">
        {VIEW_OPTIONS.map((option) => (
          <button
            key={option.value}
            type="button"
            className={draft.view === option.value ? styles.quickViewActive : styles.quickView}
            aria-pressed={draft.view === option.value}
            onClick={() => setView(option.value)}
          >
            {option.label}
          </button>
        ))}
      </div>

      <div className={styles.periodPresets} role="group" aria-label="Период">
        <span className={styles.groupLabel}>Период:</span>
        <button type="button" onClick={() => setPreset(15 * 60_000)}>15 минут</button>
        <button type="button" onClick={() => setPreset(60 * 60_000)}>1 час</button>
        <button type="button" onClick={() => setPreset(24 * 60 * 60_000)}>24 часа</button>
        <button type="button" onClick={() => setPreset(7 * 24 * 60 * 60_000)}>7 дней</button>
      </div>

      <div className={styles.primaryFilters}>
        <label>
          <span>Категория</span>
          <select
            value={first(draft.categories)}
            onChange={(event) => applyPrimaryFilter('categories', event.target.value)}
          >
            <option value="">Все категории</option>
            {Object.entries(CATEGORY_LABELS).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </select>
        </label>
        <label>
          <span>Тип события</span>
          <select
            value={first(draft.eventTypes)}
            onChange={(event) => applyPrimaryFilter('eventTypes', event.target.value)}
          >
            <option value="">Все типы</option>
            {eventTypes.map((item) => (
              <option key={item.eventType} value={item.eventType}>{eventTypeLabel(item.eventType)}</option>
            ))}
          </select>
        </label>
        <label>
          <span>Результат</span>
          <select
            value={first(draft.outcomes)}
            onChange={(event) => applyPrimaryFilter('outcomes', event.target.value)}
          >
            <option value="">Все результаты</option>
            {Object.entries(OUTCOME_LABELS).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </select>
        </label>
        <label>
          <span>Важность</span>
          <select
            value={first(draft.severities)}
            onChange={(event) => applyPrimaryFilter('severities', event.target.value)}
          >
            <option value="">Любая</option>
            {Object.entries(SEVERITY_LABELS).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </select>
        </label>
      </div>

      <details className={styles.moreFilters}>
        <summary><Filter size={15} aria-hidden="true" /> Точные фильтры и период</summary>
        <div className={styles.advancedFilters}>
          <label><span>От (локальное время)</span><input type="datetime-local" value={fromLocal} onInput={(event) => setFromLocal(event.currentTarget.value)} /></label>
          <label><span>До (локальное время)</span><input type="datetime-local" value={toLocal} onInput={(event) => setToLocal(event.currentTarget.value)} /></label>
          <label><span>ID проекта</span><input value={draft.projectId || ''} onChange={(event) => setDraft({ ...draft, projectId: event.target.value.trim() || undefined })} autoComplete="off" /></label>
          <label><span>ID запуска</span><input value={draft.runId || ''} onChange={(event) => setDraft({ ...draft, runId: event.target.value.trim() || undefined })} autoComplete="off" /></label>
          <label><span>Request ID</span><input value={draft.requestId || ''} onChange={(event) => setDraft({ ...draft, requestId: event.target.value.trim() || undefined })} autoComplete="off" /></label>
          <label><span>Correlation ID</span><input value={draft.correlationId || ''} onChange={(event) => setDraft({ ...draft, correlationId: event.target.value.trim() || undefined })} autoComplete="off" /></label>
          <label><span>Trace ID</span><input value={draft.traceId || ''} onChange={(event) => setDraft({ ...draft, traceId: event.target.value.trim() || undefined })} autoComplete="off" spellCheck={false} /></label>
        </div>
      </details>

      {error && <p className={styles.filterError} role="alert">{error}</p>}
      <div className={styles.filterActions}>
        <button type="button" className={styles.primaryButton} onClick={apply}>Применить фильтры</button>
        <button type="button" className={styles.secondaryButton} onClick={reset}>
          <RotateCcw size={15} aria-hidden="true" /> Сбросить
        </button>
      </div>
    </section>
  );
};
