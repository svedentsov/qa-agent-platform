import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { Clipboard, ExternalLink, LoaderCircle, ShieldAlert, X } from 'lucide-react';
import type { AuditEventDetail, AuditEventListItem, AuditRelatedEvents } from '../api/auditApiTypes';
import { auditApi, AuditApiError } from '../api/auditApi';
import { ReauthenticateDialog } from '../../iam/components/ReauthenticateDialog';
import type { AuditUrlState } from '../utils/auditFilterQuery';
import {
  ACTOR_TYPE_LABELS,
  CATEGORY_LABELS,
  OUTCOME_LABELS,
  SEVERITY_LABELS,
  eventTypeLabel,
  formatLocalTime,
  formatUtcTime,
  principalLabel,
  shortId,
  targetLabel,
} from '../utils/auditPresentation';
import styles from '../pages/AuditPage.module.css';

const focusableSelector = [
  'button:not([disabled])', 'a[href]', 'input:not([disabled])',
  'select:not([disabled])', 'textarea:not([disabled])', '[tabindex]:not([tabindex="-1"])',
].join(',');

const displayValue = (value: unknown): string => {
  if (value === null || value === undefined) return '—';
  if (typeof value === 'string') return value;
  return JSON.stringify(value);
};

const PrincipalLine = ({ label, principal }: {
  label: string;
  principal?: AuditEventListItem['actor'];
}) => (
  <div className={styles.chainItem}>
    <span>{label}</span>
    <strong>{principalLabel(principal)}</strong>
    {principal && <code>{ACTOR_TYPE_LABELS[principal.type] || principal.type} · {shortId(principal.id)}</code>}
  </div>
);

const Changes = ({ value }: { value: unknown }) => {
  if (!Array.isArray(value) || !value.length) return <p className={styles.muted}>Изменения не указаны.</p>;
  return (
    <div className={styles.diffList}>
      {value.map((change, index) => {
        const record = change && typeof change === 'object' ? change as Record<string, unknown> : {};
        return (
          <div className={styles.diffItem} key={`${String(record.field || 'change')}-${index}`}>
            <strong>{String(record.field || 'Изменение')}</strong>
            {'before' in record || 'after' in record ? (
              <div className={styles.diffValues}>
                <span><small>Было</small><code>{displayValue(record.before)}</code></span>
                <span><small>Стало</small><code>{displayValue(record.after)}</code></span>
              </div>
            ) : (
              <div className={styles.diffValues}>
                <span><small>Добавлено</small><code>{displayValue(record.added)}</code></span>
                <span><small>Удалено</small><code>{displayValue(record.removed)}</code></span>
              </div>
            )}
          </div>
        );
      })}
    </div>
  );
};

const Metadata = ({ value }: { value: unknown }) => {
  if (!value || typeof value !== 'object' || Array.isArray(value) || !Object.keys(value).length) {
    return <p className={styles.muted}>Дополнительные атрибуты отсутствуют.</p>;
  }
  return (
    <dl className={styles.metadataList}>
      {Object.entries(value as Record<string, unknown>).map(([key, item]) => (
        <div key={key}><dt>{key}</dt><dd><code>{displayValue(item)}</code></dd></div>
      ))}
    </dl>
  );
};

const metadataRecord = (value: unknown): Record<string, unknown> => (
  value && typeof value === 'object' && !Array.isArray(value)
    ? value as Record<string, unknown>
    : {}
);

const stringValue = (value: unknown): string | undefined => (
  typeof value === 'string' && value.trim() ? value.trim() : undefined
);

const stringList = (value: unknown): string[] => (
  Array.isArray(value) ? value.filter((item): item is string => typeof item === 'string') : []
);

const codexDiagnosticPackage = (
  event: AuditEventListItem,
  metadata: Record<string, unknown>,
): string => {
  const facts = {
    eventId: event.eventId,
    eventType: event.eventType,
    occurredAt: event.occurredAt,
    outcome: event.outcome,
    reasonCode: event.reasonCode,
    diagnosticReference: event.diagnosticRef,
    sessionId: event.correlation.sessionId,
    correlationId: event.correlation.correlationId,
    runId: event.correlation.runId,
    component: metadata.component,
    interactionMode: metadata.interactionMode,
    errorCode: metadata.errorCode,
    retryable: metadata.retryable,
    captureStatus: metadata.captureStatus,
    failureType: metadata.failureType,
    rootCauseType: metadata.rootCauseType,
    failureOrigin: metadata.failureOrigin,
    safeMessage: metadata.safeMessage,
    failureMessage: metadata.failureMessage,
    rootCauseMessage: metadata.rootCauseMessage,
    causeChain: Array.isArray(metadata.causeChain) ? metadata.causeChain : [],
    stackFrames: stringList(metadata.stackFrames),
  };
  return [
    '# Диагностика ошибки ассистента',
    '',
    'Пользовательский запрос, ответ модели, вложения и секреты намеренно исключены.',
    'Используй данные ниже для поиска причины в коде и подготовки исправления.',
    '',
    '```json',
    JSON.stringify(facts, null, 2),
    '```',
  ].join('\n');
};

const AssistantFailureDiagnostic = ({
  event,
  metadata,
  onCopy,
  copyStatus,
}: {
  event: AuditEventListItem;
  metadata: Record<string, unknown>;
  onCopy: () => void;
  copyStatus: string;
}) => {
  const diagnosticAvailable = metadata.diagnosticAvailable === true;
  const stackFrames = stringList(metadata.stackFrames);
  const causeChain = Array.isArray(metadata.causeChain)
    ? metadata.causeChain.filter((item): item is Record<string, unknown> => (
      Boolean(item) && typeof item === 'object' && !Array.isArray(item)
    ))
    : [];
  return (
    <section className={`${styles.detailSection} ${styles.diagnosticSection}`}>
      <div className={styles.diagnosticHeader}>
        <div>
          <h3>Что конкретно пошло не так</h3>
          <p>Технический пакет не содержит текст сообщения пользователя или ответ модели.</p>
        </div>
        <button type="button" className={styles.primaryButton} onClick={onCopy}>
          <Clipboard size={15} aria-hidden="true" /> Копировать пакет для Codex
        </button>
      </div>

      {!diagnosticAvailable && (
        <div className={styles.diagnosticUnavailable} role="status">
          <ShieldAlert size={18} aria-hidden="true" />
          <div>
            <strong>Детальная причина не была сохранена</strong>
            <p>Эта запись создана старой версией обработчика. Доступны общий код и diagnostic reference; новые ошибки сохраняют тип исключения, корневую причину и стек.</p>
          </div>
        </div>
      )}

      <dl className={styles.metadataList}>
        {Object.entries({
          errorCode: metadata.errorCode || event.reasonCode,
          diagnosticReference: event.diagnosticRef,
          component: metadata.component,
          interactionMode: metadata.interactionMode,
          retryable: metadata.retryable,
          captureStatus: metadata.captureStatus,
          failureType: metadata.failureType,
          rootCauseType: metadata.rootCauseType,
          failureOrigin: metadata.failureOrigin,
        }).filter(([, value]) => value !== null && value !== undefined && value !== '').map(([key, value]) => (
          <div key={key}><dt>{key}</dt><dd><code>{displayValue(value)}</code></dd></div>
        ))}
      </dl>

      {[
        ['Безопасное сообщение', metadata.safeMessage],
        ['Сообщение исключения', metadata.failureMessage],
        ['Сообщение корневой причины', metadata.rootCauseMessage],
      ].filter(([, value]) => stringValue(value)).map(([label, value]) => (
        <div className={styles.diagnosticMessage} key={String(label)}>
          <strong>{String(label)}</strong>
          <pre>{stringValue(value)}</pre>
        </div>
      ))}

      {causeChain.length > 0 && (
        <details className={styles.diagnosticDetails}>
          <summary>Цепочка причин ({causeChain.length})</summary>
          <ol>
            {causeChain.map((cause, index) => (
              <li key={`${stringValue(cause.type) || 'cause'}-${index}`}>
                <code>{stringValue(cause.type) || 'unknown'}</code>
                {stringValue(cause.message) && <p>{stringValue(cause.message)}</p>}
                {stringValue(cause.origin) && <small>{stringValue(cause.origin)}</small>}
              </li>
            ))}
          </ol>
        </details>
      )}

      {stackFrames.length > 0 && (
        <details className={styles.diagnosticDetails}>
          <summary>Стек вызовов ({stackFrames.length} кадров)</summary>
          <pre className={styles.stackTrace}>{stackFrames.join('\n')}</pre>
        </details>
      )}
      <p className={styles.srOnly} aria-live="polite">{copyStatus}</p>
      {copyStatus && <p className={styles.copyStatus}>{copyStatus}</p>}
    </section>
  );
};

const errorText = (error: unknown): string => {
  if (error instanceof AuditApiError) {
    if (error.code === 'AUDIT_EVENT_NOT_FOUND') return 'Событие не найдено или недоступно в текущей области.';
    return error.message;
  }
  return 'Не удалось загрузить детали события.';
};

const RELATION_LABELS: Record<string, string> = {
  SAME_RUN: 'Тот же запуск',
  PARENT_CHILD_RUN: 'Родительский или дочерний запуск',
  SAME_EXECUTION: 'То же выполнение',
  SAME_TOOL_CALL: 'Тот же вызов инструмента',
  CAUSED_BY: 'Причинная связь',
  SAME_TASK: 'Та же задача',
  SAME_TARGET: 'Тот же объект',
  APPROVAL_CHAIN: 'Цепочка подтверждения',
};

export const AuditEventDetailPanel = ({
  eventId,
  data,
  loading,
  error,
  related,
  relatedLoading,
  relatedError,
  canViewSensitive,
  opener,
  onClose,
  onOpenRelated,
  onRelated,
}: {
  eventId: string;
  data?: AuditEventDetail;
  loading: boolean;
  error: unknown;
  related?: AuditRelatedEvents;
  relatedLoading: boolean;
  relatedError: unknown;
  canViewSensitive: boolean;
  opener?: HTMLElement | null;
  onClose: () => void;
  onOpenRelated: (eventId: string) => void;
  onRelated: (filter: Partial<AuditUrlState>) => void;
}) => {
  const panelRef = useRef<HTMLDivElement>(null);
  const closeRef = useRef<HTMLButtonElement>(null);
  const restoreFocusRef = useRef<HTMLElement | null>(opener || null);
  const [showJson, setShowJson] = useState(false);
  const [copyStatus, setCopyStatus] = useState('');
  const [diagnosticCopyStatus, setDiagnosticCopyStatus] = useState('');
  const [revealedData, setRevealedData] = useState<AuditEventDetail>();
  const [revealing, setRevealing] = useState(false);
  const [sensitiveError, setSensitiveError] = useState('');
  const [reauthOpen, setReauthOpen] = useState(false);
  const reauthOpenRef = useRef(false);
  const visibleData = revealedData || data;
  const safeJson = useMemo(() => visibleData ? JSON.stringify(visibleData, null, 2) : '', [visibleData]);
  const closePanel = useCallback(() => {
    const focusTarget = restoreFocusRef.current;
    onClose();
    focusTarget?.focus({ preventScroll: true });
  }, [onClose]);

  useEffect(() => {
    setRevealedData(undefined);
    setSensitiveError('');
    setReauthOpen(false);
    setShowJson(false);
    setDiagnosticCopyStatus('');
  }, [eventId]);

  useEffect(() => {
    reauthOpenRef.current = reauthOpen;
  }, [reauthOpen]);

  useEffect(() => {
    if (opener) restoreFocusRef.current = opener;
  }, [opener]);

  useEffect(() => {
    const activeBeforeOpen = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    if (!restoreFocusRef.current && activeBeforeOpen && !panelRef.current?.contains(activeBeforeOpen)) {
      restoreFocusRef.current = activeBeforeOpen;
    }
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    const focusFrame = window.requestAnimationFrame(() => closeRef.current?.focus());

    const onKeyDown = (keyboardEvent: KeyboardEvent) => {
      if (keyboardEvent.key === 'Escape') {
        if (reauthOpenRef.current) return;
        keyboardEvent.preventDefault();
        closePanel();
        return;
      }
      if (keyboardEvent.key !== 'Tab' || !panelRef.current) return;
      const focusable = Array.from(panelRef.current.querySelectorAll<HTMLElement>(focusableSelector));
      if (!focusable.length) {
        keyboardEvent.preventDefault();
        panelRef.current.focus();
        return;
      }
      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      if (keyboardEvent.shiftKey && document.activeElement === first) {
        keyboardEvent.preventDefault();
        last.focus();
      } else if (!keyboardEvent.shiftKey && document.activeElement === last) {
        keyboardEvent.preventDefault();
        first.focus();
      }
    };
    document.addEventListener('keydown', onKeyDown);
    return () => {
      window.cancelAnimationFrame(focusFrame);
      document.removeEventListener('keydown', onKeyDown);
      document.body.style.overflow = previousOverflow;
      window.requestAnimationFrame(() => restoreFocusRef.current?.focus());
    };
  }, [closePanel, eventId]);

  const copyJson = async () => {
    if (!safeJson || !navigator.clipboard?.writeText) {
      setCopyStatus('Копирование недоступно в этом браузере.');
      return;
    }
    try {
      await navigator.clipboard.writeText(safeJson);
      setCopyStatus('Безопасный JSON скопирован.');
    } catch {
      setCopyStatus('Не удалось скопировать JSON.');
    }
  };

  const fetchSensitive = useCallback(async () => {
    setRevealing(true);
    setSensitiveError('');
    try {
      const revealed = await auditApi.sensitiveView(eventId);
      setRevealedData(revealed);
    } catch (requestError) {
      setSensitiveError(errorText(requestError));
      throw requestError;
    } finally {
      setRevealing(false);
    }
  }, [eventId]);

  const requestSensitive = useCallback(async () => {
    try {
      await fetchSensitive();
    } catch (requestError) {
      if (requestError instanceof AuditApiError && requestError.code === 'RECENT_AUTH_REQUIRED') {
        setSensitiveError('');
        setReauthOpen(true);
      }
    }
  }, [fetchSensitive]);

  const event = visibleData?.event;
  const assistantFailure = event?.eventType === 'assistant.turn.failed';
  const assistantMetadata = useMemo(() => metadataRecord(visibleData?.metadata), [visibleData?.metadata]);
  const copyDiagnostic = useCallback(async () => {
    if (!event || !navigator.clipboard?.writeText) {
      setDiagnosticCopyStatus('Копирование недоступно в этом браузере.');
      return;
    }
    try {
      await navigator.clipboard.writeText(codexDiagnosticPackage(event, assistantMetadata));
      setDiagnosticCopyStatus('Диагностический пакет для Codex скопирован.');
    } catch {
      setDiagnosticCopyStatus('Не удалось скопировать диагностический пакет.');
    }
  }, [assistantMetadata, event]);
  const targetLink = visibleData?.targetLink?.href?.startsWith('/') ? visibleData.targetLink : undefined;
  const exactRelatedFilters = event ? [
    { label: 'События запуска', key: 'runId', value: event.correlation.runId },
    { label: 'По Request ID', key: 'requestId', value: event.correlation.requestId },
    { label: 'По Correlation ID', key: 'correlationId', value: event.correlation.correlationId },
    { label: 'По Trace ID', key: 'traceId', value: event.correlation.traceId },
  ].filter((item) => Boolean(item.value)) : [];

  return (
    <>
    {createPortal(
    <div className={styles.drawerBackdrop} onMouseDown={(mouseEvent) => {
      if (mouseEvent.target === mouseEvent.currentTarget) closePanel();
    }}>
      <div
        ref={panelRef}
        className={styles.detailDrawer}
        role="dialog"
        aria-modal="true"
        aria-labelledby="audit-detail-title"
        aria-describedby="audit-detail-description"
        tabIndex={-1}
      >
        <header className={styles.drawerHeader}>
          <div>
            <p className={styles.eyebrow}>Событие аудита</p>
            <h2 id="audit-detail-title">{event ? eventTypeLabel(event.eventType) : 'Детали события'}</h2>
            <p id="audit-detail-description"><code>{eventId}</code></p>
          </div>
          <button ref={closeRef} type="button" className={styles.iconButton} aria-label="Закрыть детали" onClick={closePanel}>
            <X size={20} aria-hidden="true" />
          </button>
        </header>

        <div className={styles.drawerBody}>
          {loading && <div className={styles.detailLoading} role="status"><LoaderCircle className={styles.spinner} /> Загружаем детали…</div>}
          {error && <div className={styles.inlineError} role="alert">{errorText(error)}</div>}
          {event && (
            <>
              <section className={styles.detailSection}>
                <div className={styles.detailBadges}>
                  <span className={styles.categoryBadge}>{CATEGORY_LABELS[event.category] || event.category}</span>
                  <span className={`${styles.outcome} ${styles[`outcome${event.outcome}`] || ''}`}>{OUTCOME_LABELS[event.outcome] || event.outcome}</span>
                  <span className={styles.severity}>{SEVERITY_LABELS[event.severity] || event.severity}</span>
                </div>
                <dl className={styles.factGrid}>
                  <div><dt>Тип</dt><dd><code>{event.eventType}</code> · v{event.schemaVersion}</dd></div>
                  <div><dt>Локальное время</dt><dd>{formatLocalTime(event.occurredAt)}</dd></div>
                  <div><dt>UTC</dt><dd><code>{formatUtcTime(event.occurredAt)}</code></dd></div>
                  <div><dt>Результат</dt><dd>{OUTCOME_LABELS[event.outcome] || event.outcome}</dd></div>
                  {event.reasonCode && <div><dt>Код причины</dt><dd><code>{event.reasonCode}</code></dd></div>}
                  {event.diagnosticRef && <div><dt>Диагностика</dt><dd><code>{event.diagnosticRef}</code></dd></div>}
                </dl>
              </section>

              {visibleData?.restrictedFieldsOmitted && (
                <div className={styles.restrictedBanner} role="status">
                  <ShieldAlert size={18} aria-hidden="true" />
                  <div>
                    <strong>{assistantFailure ? 'Техническая диагностика защищена' : 'Часть полей скрыта'}</strong>
                    <p>{assistantFailure
                      ? 'Тип исключения, корневая причина и стек доступны администратору после проверки доступа.'
                      : 'Сервер исключил restricted-данные согласно политике классификации.'}</p>
                    {canViewSensitive ? (
                      <button type="button" className={styles.linkButton} disabled={revealing} onClick={() => void requestSensitive()}>
                        {revealing ? 'Проверяем доступ…' : assistantFailure ? 'Раскрыть техническую диагностику' : 'Показать чувствительные поля'}
                      </button>
                    ) : (
                      <p>Для раскрытия требуется право <code>AUDIT_VIEW_SENSITIVE</code>.</p>
                    )}
                    {sensitiveError && <p className={styles.sensitiveError} role="alert">{sensitiveError}</p>}
                  </div>
                </div>
              )}

              {revealedData && (
                <div className={styles.sensitiveSuccess} role="status">
                  Чувствительные поля раскрыты после серверной проверки и синхронного self-audit.
                </div>
              )}

              {assistantFailure && !visibleData?.restrictedFieldsOmitted && (
                <AssistantFailureDiagnostic
                  event={event}
                  metadata={assistantMetadata}
                  onCopy={() => void copyDiagnostic()}
                  copyStatus={diagnosticCopyStatus}
                />
              )}

              <section className={styles.detailSection}>
                <h3>Цепочка ответственности</h3>
                <div className={styles.chain}>
                  <PrincipalLine label="Инициатор" principal={event.initiator} />
                  <PrincipalLine label="Исполнитель" principal={event.actor} />
                  {event.parentActor && <PrincipalLine label="Родительский исполнитель" principal={event.parentActor} />}
                  <div className={styles.chainItem}>
                    <span>Объект</span><strong>{targetLabel(event.target)}</strong>
                    {event.target && <code>{event.target.type} · {shortId(event.target.id)}</code>}
                  </div>
                </div>
              </section>

              <section className={styles.detailSection}>
                <h3>Изменения</h3>
                <Changes value={visibleData?.changes} />
              </section>

              <section className={styles.detailSection}>
                <h3>Контекст и связи</h3>
                <dl className={styles.metadataList}>
                  {Object.entries({
                    projectId: event.scope.projectId,
                    requestId: event.correlation.requestId,
                    correlationId: event.correlation.correlationId,
                    traceId: event.correlation.traceId,
                    sessionId: event.correlation.sessionId,
                    taskId: event.correlation.taskId,
                    runId: event.correlation.runId,
                    executionId: event.correlation.executionId,
                    parentRunId: event.correlation.parentRunId,
                    workspaceId: event.correlation.workspaceId,
                  }).filter(([, value]) => Boolean(value)).map(([key, value]) => (
                    <div key={key}><dt>{key}</dt><dd><code title={String(value)}>{String(value)}</code></dd></div>
                  ))}
                </dl>
                {exactRelatedFilters.length > 0 && (
                  <div className={styles.relatedActions} aria-label="Связанные события">
                    {exactRelatedFilters.map((item) => (
                      <button key={item.key} type="button" className={styles.linkButton} onClick={() => onRelated({ [item.key]: item.value })}>
                        <ExternalLink size={14} aria-hidden="true" /> {item.label}
                      </button>
                    ))}
                  </div>
                )}
                {targetLink && (
                  <div className={styles.relatedActions} aria-label="Переход к объекту">
                    <a className={styles.linkButton} href={targetLink.href}>
                      <ExternalLink size={14} aria-hidden="true" /> {targetLink.label}
                    </a>
                  </div>
                )}
              </section>

              <section className={styles.detailSection}>
                <h3>Связанные события</h3>
                {relatedLoading && <p className={styles.muted} role="status">Ищем связи…</p>}
                {relatedError && <p className={styles.sensitiveError} role="alert">Не удалось загрузить связанные события.</p>}
                {!relatedLoading && !relatedError && !related?.items.length && (
                  <p className={styles.muted}>Связанные события не найдены.</p>
                )}
                {Boolean(related?.items.length) && (
                  <ul className={styles.relatedList}>
                    {related?.items.map((item) => (
                      <li key={`${item.relation}-${item.event.eventId}`}>
                        <button type="button" onClick={() => onOpenRelated(item.event.eventId)}>
                          <span>{eventTypeLabel(item.event.eventType)}</span>
                          <small>{RELATION_LABELS[item.relation] || item.relation} · {formatLocalTime(item.event.occurredAt)}</small>
                        </button>
                      </li>
                    ))}
                  </ul>
                )}
              </section>

              {!assistantFailure && (
                <section className={styles.detailSection}>
                  <h3>Дополнительные атрибуты</h3>
                  <Metadata value={visibleData?.metadata} />
                </section>
              )}

              <section className={styles.detailSection}>
                <h3>Источник</h3>
                <dl className={styles.factGrid}>
                  <div><dt>Система</dt><dd><code>{event.source.system}</code></dd></div>
                  <div><dt>Запись</dt><dd><code>{event.source.recordType}:{event.source.recordId}</code></dd></div>
                  <div><dt>Последовательность</dt><dd>{event.source.sequence}</dd></div>
                  <div><dt>Происхождение</dt><dd>{event.source.provenance}</dd></div>
                </dl>
              </section>

              <section className={styles.detailSection}>
                <div className={styles.jsonHeader}>
                  <h3>Безопасный JSON</h3>
                  <div>
                    <button type="button" className={styles.linkButton} aria-expanded={showJson} onClick={() => setShowJson((current) => !current)}>
                      {showJson ? 'Скрыть' : 'Показать'}
                    </button>
                    <button type="button" className={styles.linkButton} onClick={copyJson}>
                      <Clipboard size={14} aria-hidden="true" /> Копировать
                    </button>
                  </div>
                </div>
                {showJson && <pre className={styles.safeJson}>{safeJson}</pre>}
                <p className={styles.srOnly} aria-live="polite">{copyStatus}</p>
                {copyStatus && <p className={styles.copyStatus}>{copyStatus}</p>}
              </section>
            </>
          )}
        </div>
      </div>
    </div>,
    document.body,
    )}
    <ReauthenticateDialog
      open={reauthOpen}
      actionLabel={assistantFailure ? 'раскрытие технической диагностики ошибки' : 'просмотр чувствительных полей аудита'}
      onClose={() => setReauthOpen(false)}
      onAuthenticated={fetchSensitive}
    />
    </>
  );
};
