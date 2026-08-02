import { useEffect, useState } from 'react';
import {
  Button,
  Field,
  Input,
  MessageBar,
  MessageBarBody,
  Select,
} from '@fluentui/react-components';
import { ArrowReset20Regular } from '@fluentui/react-icons';
import { AppFilterBar } from '../../../components/fluent';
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

  const setPreset = (preset: PeriodPreset) => {
    const milliseconds = PERIOD_OPTIONS.find((option) => option.value === preset)?.milliseconds;
    if (!milliseconds) return;
    const to = new Date();
    const from = new Date(to.getTime() - milliseconds);
    const next = { ...draft, from: from.toISOString(), to: to.toISOString(), eventId: undefined };
    setDraft(next);
    setFromLocal(toLocalInput(next.from));
    setToLocal(toLocalInput(next.to));
    setError('');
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
    setError('');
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
    <AppFilterBar
      label="Фильтры аудита"
      className={styles.filters}
      actions={(
        <>
          <Button appearance="primary" onClick={apply}>Применить фильтры</Button>
          <Button appearance="secondary" icon={<ArrowReset20Regular />} onClick={reset}>Сбросить</Button>
        </>
      )}
    >
      <div className={styles.quickFilters}>
        <Field label="Представление">
          <Select
            value={draft.view}
            onChange={(event) => setView(event.target.value as AuditView)}
          >
            {VIEW_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>{option.label}</option>
            ))}
          </Select>
        </Field>
        <Field label="Период">
          <Select
            value={selectedPeriod(draft)}
            onChange={(event) => setPreset(event.target.value as PeriodPreset)}
          >
            {selectedPeriod(draft) === 'custom' && <option value="custom">Произвольный</option>}
            {PERIOD_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>{option.label}</option>
            ))}
          </Select>
        </Field>
      </div>

      <div className={styles.primaryFilters}>
        <Field label="Категория">
          <Select
            value={first(draft.categories)}
            onChange={(event) => applyPrimaryFilter('categories', event.target.value)}
          >
            <option value="">Все категории</option>
            {Object.entries(CATEGORY_LABELS).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </Select>
        </Field>
        <Field label="Тип события">
          <Select
            value={first(draft.eventTypes)}
            onChange={(event) => applyPrimaryFilter('eventTypes', event.target.value)}
          >
            <option value="">Все типы</option>
            {eventTypes.map((item) => (
              <option key={item.eventType} value={item.eventType}>{eventTypeLabel(item.eventType)}</option>
            ))}
          </Select>
        </Field>
        <Field label="Результат">
          <Select
            value={first(draft.outcomes)}
            onChange={(event) => applyPrimaryFilter('outcomes', event.target.value)}
          >
            <option value="">Все результаты</option>
            {Object.entries(OUTCOME_LABELS).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </Select>
        </Field>
        <Field label="Важность">
          <Select
            value={first(draft.severities)}
            onChange={(event) => applyPrimaryFilter('severities', event.target.value)}
          >
            <option value="">Любая</option>
            {Object.entries(SEVERITY_LABELS).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </Select>
        </Field>
        <Field label="От (локальное время)"><Input type="datetime-local" value={fromLocal} onChange={(event) => setFromLocal(event.currentTarget.value)} /></Field>
        <Field label="До (локальное время)"><Input type="datetime-local" value={toLocal} onChange={(event) => setToLocal(event.currentTarget.value)} /></Field>
        <Field label="ID проекта"><Input value={draft.projectId || ''} onChange={(event) => setDraft({ ...draft, projectId: event.target.value.trim() || undefined })} autoComplete="off" /></Field>
        <Field label="ID запуска"><Input value={draft.runId || ''} onChange={(event) => setDraft({ ...draft, runId: event.target.value.trim() || undefined })} autoComplete="off" /></Field>
        <Field label="Request ID"><Input value={draft.requestId || ''} onChange={(event) => setDraft({ ...draft, requestId: event.target.value.trim() || undefined })} autoComplete="off" /></Field>
        <Field label="Correlation ID"><Input value={draft.correlationId || ''} onChange={(event) => setDraft({ ...draft, correlationId: event.target.value.trim() || undefined })} autoComplete="off" /></Field>
        <Field label="Trace ID"><Input value={draft.traceId || ''} onChange={(event) => setDraft({ ...draft, traceId: event.target.value.trim() || undefined })} autoComplete="off" spellCheck={false} /></Field>
      </div>

      {error && (
        <MessageBar intent="error" role="alert" className={styles.filterError}>
          <MessageBarBody>{error}</MessageBarBody>
        </MessageBar>
      )}
    </AppFilterBar>
  );
};
