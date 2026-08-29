import { useEffect, useState, type FormEvent } from 'react';
import { RotateCcw } from 'lucide-react';
import { Button, Field, Input, Select } from '../../../components';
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

const PERIOD_OPTIONS = [
  { value: '15m', label: '15 минут', milliseconds: 15 * 60_000 },
  { value: '1h', label: '1 час', milliseconds: 60 * 60_000 },
  { value: '24h', label: '24 часа', milliseconds: 24 * 60 * 60_000 },
  { value: '7d', label: '7 дней', milliseconds: 7 * 24 * 60 * 60_000 },
] as const;

type PeriodPreset = (typeof PERIOD_OPTIONS)[number]['value'];
type ExactFilterKey = 'projectId' | 'runId' | 'requestId' | 'correlationId' | 'traceId';
type FilterErrorField = ExactFilterKey | 'period';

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

const selectedPeriod = (value: AuditUrlState): PeriodPreset | 'custom' => {
  if (!value.from && !value.to) return '24h';
  if (!value.from || !value.to) return 'custom';
  const duration = Date.parse(value.to) - Date.parse(value.from);
  return PERIOD_OPTIONS.find((option) => option.milliseconds === duration)?.value ?? 'custom';
};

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
  const [errorField, setErrorField] = useState<FilterErrorField>();

  const clearError = () => {
    setError('');
    setErrorField(undefined);
  };

  useEffect(() => {
    setDraft(value);
    setFromLocal(toLocalInput(value.from));
    setToLocal(toLocalInput(value.to));
    clearError();
  }, [value]);

  const apply = () => {
    const from = toUtc(fromLocal);
    const to = toUtc(toLocal);
    if ((fromLocal && !from) || (toLocal && !to)) {
      setError('Проверьте начало и конец периода.');
      setErrorField('period');
      return;
    }
    if (from && to) {
      const range = Date.parse(to) - Date.parse(from);
      if (range <= 0 || range > maxRangeDays * 86_400_000) {
        setError(`Период должен быть положительным и не длиннее ${maxRangeDays} дней.`);
        setErrorField('period');
        return;
      }
    }
    const exactFields: Array<[ExactFilterKey, RegExp, string]> = [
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
        setErrorField(key);
        return;
      }
    }
    clearError();
    onApply({ ...draft, from, to, eventId: undefined });
  };

  const setPreset = (preset: PeriodPreset) => {
    const milliseconds = PERIOD_OPTIONS.find((option) => option.value === preset)?.milliseconds;
    if (!milliseconds) return;
    const to = new Date();
    const from = new Date(to.getTime() - milliseconds);
    const next = { ...draft, from: from.toISOString(), to: to.toISOString(), eventId: undefined };
    setDraft(next);
    setFromLocal(toLocalInput(next.from));
    setToLocal(toLocalInput(next.to));
    clearError();
    onApply(next);
  };

  const setView = (view: AuditView) => {
    const next = {
      ...draft,
      view,
      categories: [],
      eventTypes: [],
      outcomes: [],
      severities: [],
      eventId: undefined,
    };
    setDraft(next);
    clearError();
    onApply(next);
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
    clearError();
    onApply(next);
  };

  const reset = () => {
    const empty = { ...EMPTY_AUDIT_URL_STATE };
    setDraft(empty);
    setFromLocal('');
    setToLocal('');
    clearError();
    onApply(empty);
  };

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    apply();
  };

  const periodOptions = [
    ...(selectedPeriod(draft) === 'custom' ? [{ value: 'custom', label: 'Произвольный' }] : []),
    ...PERIOD_OPTIONS.map(({ value: optionValue, label }) => ({ value: optionValue, label })),
  ];

  return (
    <form className={styles.filters} aria-label="Фильтры аудита" onSubmit={submit} noValidate>
      <fieldset className={`${styles.filterGroup} ${styles.quickFilters}`}>
        <legend className={styles.srOnly}>Быстрые фильтры</legend>
        <Field label="Представление">
          <Select
            options={VIEW_OPTIONS}
            value={draft.view}
            onChange={(event) => setView(event.target.value as AuditView)}
          />
        </Field>
        <Field label="Период">
          <Select
            options={periodOptions}
            value={selectedPeriod(draft)}
            onChange={(event) => setPreset(event.target.value as PeriodPreset)}
          />
        </Field>
      </fieldset>

      <fieldset className={`${styles.filterGroup} ${styles.primaryFilters}`}>
        <legend className={styles.srOnly}>Основные и точные фильтры</legend>
        <Field label="Категория">
          <Select
            options={[
              { value: '', label: 'Все категории' },
              ...Object.entries(CATEGORY_LABELS).map(([code, label]) => ({ value: code, label })),
            ]}
            value={first(draft.categories)}
            onChange={(event) => applyPrimaryFilter('categories', event.target.value)}
          />
        </Field>
        <Field label="Тип события">
          <Select
            options={[
              { value: '', label: 'Все типы' },
              ...eventTypes.map((item) => ({ value: item.eventType, label: eventTypeLabel(item.eventType) })),
            ]}
            value={first(draft.eventTypes)}
            onChange={(event) => applyPrimaryFilter('eventTypes', event.target.value)}
          />
        </Field>
        <Field label="Результат">
          <Select
            options={[
              { value: '', label: 'Все результаты' },
              ...Object.entries(OUTCOME_LABELS).map(([code, label]) => ({ value: code, label })),
            ]}
            value={first(draft.outcomes)}
            onChange={(event) => applyPrimaryFilter('outcomes', event.target.value)}
          />
        </Field>
        <Field label="Важность">
          <Select
            options={[
              { value: '', label: 'Любая' },
              ...Object.entries(SEVERITY_LABELS).map(([code, label]) => ({ value: code, label })),
            ]}
            value={first(draft.severities)}
            onChange={(event) => applyPrimaryFilter('severities', event.target.value)}
          />
        </Field>
        <Field label="От (локальное время)">
          <Input type="datetime-local" error={errorField === 'period'} value={fromLocal} onChange={(event) => setFromLocal(event.currentTarget.value)} />
        </Field>
        <Field label="До (локальное время)" error={errorField === 'period' ? error : undefined}>
          <Input type="datetime-local" value={toLocal} onChange={(event) => setToLocal(event.currentTarget.value)} />
        </Field>
        <Field label="ID проекта" error={errorField === 'projectId' ? error : undefined}>
          <Input value={draft.projectId || ''} onChange={(event) => setDraft({ ...draft, projectId: event.target.value.trim() || undefined })} autoComplete="off" />
        </Field>
        <Field label="ID запуска" error={errorField === 'runId' ? error : undefined}>
          <Input value={draft.runId || ''} onChange={(event) => setDraft({ ...draft, runId: event.target.value.trim() || undefined })} autoComplete="off" />
        </Field>
        <Field label="Request ID" error={errorField === 'requestId' ? error : undefined}>
          <Input value={draft.requestId || ''} onChange={(event) => setDraft({ ...draft, requestId: event.target.value.trim() || undefined })} autoComplete="off" />
        </Field>
        <Field label="Correlation ID" error={errorField === 'correlationId' ? error : undefined}>
          <Input value={draft.correlationId || ''} onChange={(event) => setDraft({ ...draft, correlationId: event.target.value.trim() || undefined })} autoComplete="off" />
        </Field>
        <Field label="Trace ID" error={errorField === 'traceId' ? error : undefined}>
          <Input value={draft.traceId || ''} onChange={(event) => setDraft({ ...draft, traceId: event.target.value.trim() || undefined })} autoComplete="off" spellCheck={false} />
        </Field>
      </fieldset>

      <div className={styles.filterActions} role="group" aria-label="Действия с фильтрами">
        <Button type="submit" variant="primary">Применить фильтры</Button>
        <Button type="button" variant="secondary" icon={<RotateCcw size={16} aria-hidden="true" />} onClick={reset}>
          Сбросить
        </Button>
      </div>
    </form>
  );
};
