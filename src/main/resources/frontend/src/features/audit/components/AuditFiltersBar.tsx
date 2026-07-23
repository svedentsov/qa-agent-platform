import { useEffect, useState } from 'react';
import {
  Accordion,
  AccordionHeader,
  AccordionItem,
  AccordionPanel,
  Button,
  Field,
  Input,
  MessageBar,
  MessageBarBody,
  Select,
  Tab,
  TabList,
} from '@fluentui/react-components';
import { ArrowReset20Regular, Filter20Regular } from '@fluentui/react-icons';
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
      <div className={styles.quickViews} role="group" aria-label="Быстрые представления">
        <TabList
          selectedValue={draft.view}
          onTabSelect={(_, data) => setView(data.value as AuditView)}
          aria-label="Быстрые представления аудита"
        >
          {VIEW_OPTIONS.map((option) => (
            <Tab key={option.value} value={option.value}>{option.label}</Tab>
          ))}
        </TabList>
      </div>

      <div className={styles.periodPresets} role="group" aria-label="Период">
        <span className={styles.groupLabel}>Период:</span>
        <Button appearance="subtle" size="small" onClick={() => setPreset(15 * 60_000)}>15 минут</Button>
        <Button appearance="subtle" size="small" onClick={() => setPreset(60 * 60_000)}>1 час</Button>
        <Button appearance="subtle" size="small" onClick={() => setPreset(24 * 60 * 60_000)}>24 часа</Button>
        <Button appearance="subtle" size="small" onClick={() => setPreset(7 * 24 * 60 * 60_000)}>7 дней</Button>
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
      </div>

      <Accordion collapsible className={styles.moreFilters}>
        <AccordionItem value="advanced">
          <AccordionHeader icon={<Filter20Regular />}>Точные фильтры и период</AccordionHeader>
          <AccordionPanel>
            <div className={styles.advancedFilters}>
              <Field label="От (локальное время)"><Input type="datetime-local" value={fromLocal} onChange={(event) => setFromLocal(event.currentTarget.value)} /></Field>
              <Field label="До (локальное время)"><Input type="datetime-local" value={toLocal} onChange={(event) => setToLocal(event.currentTarget.value)} /></Field>
              <Field label="ID проекта"><Input value={draft.projectId || ''} onChange={(event) => setDraft({ ...draft, projectId: event.target.value.trim() || undefined })} autoComplete="off" /></Field>
              <Field label="ID запуска"><Input value={draft.runId || ''} onChange={(event) => setDraft({ ...draft, runId: event.target.value.trim() || undefined })} autoComplete="off" /></Field>
              <Field label="Request ID"><Input value={draft.requestId || ''} onChange={(event) => setDraft({ ...draft, requestId: event.target.value.trim() || undefined })} autoComplete="off" /></Field>
              <Field label="Correlation ID"><Input value={draft.correlationId || ''} onChange={(event) => setDraft({ ...draft, correlationId: event.target.value.trim() || undefined })} autoComplete="off" /></Field>
              <Field label="Trace ID"><Input value={draft.traceId || ''} onChange={(event) => setDraft({ ...draft, traceId: event.target.value.trim() || undefined })} autoComplete="off" spellCheck={false} /></Field>
            </div>
          </AccordionPanel>
        </AccordionItem>
      </Accordion>

      {error && (
        <MessageBar intent="error" role="alert" className={styles.filterError}>
          <MessageBarBody>{error}</MessageBarBody>
        </MessageBar>
      )}
    </AppFilterBar>
  );
};
