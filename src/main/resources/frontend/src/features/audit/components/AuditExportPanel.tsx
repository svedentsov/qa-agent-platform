import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  Accordion,
  AccordionHeader,
  AccordionItem,
  AccordionPanel,
  Button,
  Field,
  MessageBar,
  MessageBarBody,
  Select,
  Spinner,
} from '@fluentui/react-components';
import {
  ArrowDownload20Regular,
  DocumentArrowDown20Regular,
  ShieldError20Regular,
} from '@fluentui/react-icons';
import { AppStatusBadge } from '../../../components/fluent';
import { ReauthenticateDialog } from '../../iam/components/ReauthenticateDialog';
import { auditApi, AuditApiError } from '../api/auditApi';
import type {
  AuditExportFormat,
  AuditExportJobStatus,
  AuditListFilters,
} from '../api/auditApiTypes';
import { formatLocalTime, formatUtcTime } from '../utils/auditPresentation';
import styles from '../pages/AuditPage.module.css';

const ACTIVE_STATUSES = new Set(['PENDING', 'PROCESSING']);

const STATUS_LABELS: Record<string, string> = {
  PENDING: 'В очереди',
  PROCESSING: 'Формируется',
  COMPLETED: 'Готов к скачиванию',
  FAILED: 'Завершился с ошибкой',
  CANCELLED: 'Отменён',
  EXPIRED: 'Срок хранения истёк',
  DOWNLOADED: 'Скачан и отозван',
};

const exportErrorText = (error: unknown): string => {
  if (!(error instanceof AuditApiError)) return 'Не удалось выполнить экспорт. Повторите попытку.';
  if (error.status === 403) return 'Право AUDIT_EXPORT было отозвано или недоступно. Файл не выдан.';
  if (error.code === 'AUDIT_EXPORT_LIMIT_EXCEEDED') return 'Результат превышает лимит. Сузьте период или фильтры.';
  if (error.code === 'AUDIT_EXPORT_EXPIRED') return 'Срок хранения файла истёк или одноразовое скачивание уже выполнено.';
  if (error.code === 'AUDIT_EXPORT_NOT_FOUND') return 'Задание недоступно в текущей области доступа.';
  if (error.code === 'AUDIT_EXPORT_DISABLED') return 'Экспорт отключён серверным rollout-флагом.';
  if (error.code === 'AUDIT_EXPORT_NOT_READY') return 'Файл ещё формируется. Дождитесь завершения.';
  return error.message || 'Не удалось выполнить экспорт.';
};

const byteLabel = (bytes: number): string => {
  if (bytes < 1024) return `${bytes} Б`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} КБ`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} МБ`;
};

const filterSummary = (filters: AuditListFilters): string => {
  const exactCount = [filters.projectId, filters.requestId, filters.correlationId, filters.traceId,
    filters.sessionId, filters.taskId, filters.runId, filters.executionId].filter(Boolean).length;
  const selectedCount = (filters.categories?.length || 0) + (filters.eventTypes?.length || 0)
    + (filters.outcomes?.length || 0) + (filters.severities?.length || 0) + exactCount;
  return selectedCount ? `${selectedCount} активных условий` : 'без дополнительных условий';
};

type ReauthAction = 'create' | 'download';

export const AuditExportPanel = ({ filters }: { filters: AuditListFilters }) => {
  const [format, setFormat] = useState<AuditExportFormat>('CSV');
  const [job, setJob] = useState<AuditExportJobStatus>();
  const [reauthAction, setReauthAction] = useState<ReauthAction>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const downloadTokenRef = useRef<string>();
  const timezone = useMemo(() => Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC', []);

  useEffect(() => () => {
    downloadTokenRef.current = undefined;
  }, []);

  useEffect(() => {
    if (!job || !ACTIVE_STATUSES.has(job.status)) return;
    const controller = new AbortController();
    let timer = 0;
    const poll = async () => {
      try {
        const current = await auditApi.exportStatus(job.jobId, controller.signal);
        setError('');
        setJob(current);
        if (current.status === 'EXPIRED' || current.status === 'DOWNLOADED' || current.status === 'FAILED') {
          downloadTokenRef.current = undefined;
        }
      } catch (requestError) {
        if (requestError instanceof DOMException && requestError.name === 'AbortError') return;
        if (requestError instanceof AuditApiError && requestError.status === 403) {
          downloadTokenRef.current = undefined;
          setJob((current) => current ? { ...current, status: 'FAILED', failureCode: 'AUDIT_ACCESS_REVOKED' } : current);
        } else if (requestError instanceof AuditApiError && requestError.code === 'AUDIT_EXPORT_EXPIRED') {
          downloadTokenRef.current = undefined;
          setJob((current) => current ? { ...current, status: 'EXPIRED' } : current);
        } else if (requestError instanceof AuditApiError && requestError.code === 'AUDIT_EXPORT_NOT_FOUND') {
          downloadTokenRef.current = undefined;
          setJob((current) => current ? { ...current, status: 'FAILED', failureCode: 'AUDIT_EXPORT_NOT_FOUND' } : current);
        } else {
          timer = window.setTimeout(() => void poll(), 2_000);
        }
        setError(exportErrorText(requestError));
      }
    };
    timer = window.setTimeout(() => void poll(), 750);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [job]);

  const createExport = useCallback(async () => {
    setBusy(true);
    setError('');
    downloadTokenRef.current = undefined;
    try {
      const created = await auditApi.createExport(format, timezone, filters);
      downloadTokenRef.current = created.downloadToken;
      setJob({
        jobId: created.jobId,
        status: created.status,
        format,
        snapshotAt: created.snapshotAt,
        rowCount: 0,
        byteCount: 0,
        failureCode: null,
        downloadUrl: null,
        createdAt: new Date().toISOString(),
        completedAt: null,
        expiresAt: created.expiresAt,
      });
    } catch (requestError) {
      downloadTokenRef.current = undefined;
      setError(exportErrorText(requestError));
    } finally {
      setBusy(false);
    }
  }, [filters, format, timezone]);

  const downloadExport = useCallback(async () => {
    const token = downloadTokenRef.current;
    if (!job || !token) {
      setError('Одноразовый токен больше недоступен. Создайте новый экспорт.');
      return;
    }
    setBusy(true);
    setError('');
    try {
      const result = await auditApi.downloadExport(job.jobId, token);
      const objectUrl = URL.createObjectURL(result.blob);
      const anchor = document.createElement('a');
      try {
        anchor.href = objectUrl;
        anchor.download = result.filename;
        anchor.hidden = true;
        document.body.append(anchor);
        anchor.click();
      } finally {
        anchor.remove();
        URL.revokeObjectURL(objectUrl);
      }
      downloadTokenRef.current = undefined;
      setJob((current) => current ? { ...current, status: 'DOWNLOADED' } : current);
    } catch (requestError) {
      if (requestError instanceof AuditApiError
        && (requestError.status === 403 || requestError.code === 'AUDIT_EXPORT_EXPIRED'
          || requestError.code === 'AUDIT_EXPORT_NOT_FOUND')) {
        downloadTokenRef.current = undefined;
      }
      setError(exportErrorText(requestError));
    } finally {
      setBusy(false);
    }
  }, [job]);

  const runAfterAuthentication = useCallback(async () => {
    if (reauthAction === 'create') await createExport();
    if (reauthAction === 'download') await downloadExport();
  }, [createExport, downloadExport, reauthAction]);

  return (
    <section className={styles.exportPanel} aria-label="Экспорт аудита">
      <Accordion collapsible>
        <AccordionItem value="audit-export">
          <AccordionHeader icon={<DocumentArrowDown20Regular />}>
            Экспорт текущей выборки{job ? ` · ${STATUS_LABELS[job.status] || job.status}` : ''}
          </AccordionHeader>
          <AccordionPanel>
            <div className={styles.exportContent}>
              <Field label="Формат" className={styles.exportFormat}>
                <Select
                  value={format}
                  onChange={(_, data) => setFormat(data.value as AuditExportFormat)}
                  disabled={busy || Boolean(job && ACTIVE_STATUSES.has(job.status))}
                >
                  <option value="CSV">CSV</option>
                  <option value="JSON">JSON</option>
                </Select>
              </Field>

              <p>
                Будут применены текущие server-side фильтры: {filterSummary(filters)}. Часовой пояс файла: <code>{timezone}</code>.
              </p>
              <p className={styles.exportPeriod}>
                Период: {filters.from ? formatLocalTime(filters.from) : 'начало серверного периода'} — {filters.to ? formatLocalTime(filters.to) : 'текущее время'}.
              </p>

              {!job && (
                <Button
                  appearance="secondary"
                  icon={busy ? <Spinner size="tiny" /> : <DocumentArrowDown20Regular />}
                  disabled={busy}
                  onClick={() => setReauthAction('create')}
                >
                  Подтвердить и создать экспорт
                </Button>
              )}

              {job && (
                <div className={styles.exportJob} aria-live="polite">
                  <div>
                    <span>Статус</span>
                    <AppStatusBadge tone={job.status === 'COMPLETED' ? 'success' : ACTIVE_STATUSES.has(job.status) ? 'informative' : 'neutral'}>
                      {STATUS_LABELS[job.status] || job.status}
                    </AppStatusBadge>
                  </div>
                  <div><span>Строки</span><strong>{job.rowCount.toLocaleString('ru-RU')}</strong></div>
                  <div><span>Размер</span><strong>{byteLabel(job.byteCount)}</strong></div>
                  <div>
                    <span>Доступен до</span>
                    <strong>{formatLocalTime(job.expiresAt)}</strong>
                    <span className={styles.srOnly}>UTC {formatUtcTime(job.expiresAt)}</span>
                  </div>
                  {job.failureCode && <MessageBar intent="error" role="alert"><MessageBarBody>Код ошибки: <code>{job.failureCode}</code></MessageBarBody></MessageBar>}
                  {ACTIVE_STATUSES.has(job.status) && <div className={styles.muted}><Spinner size="tiny" /> Сервер формирует файл асинхронно…</div>}
                  {job.status === 'COMPLETED' && (
                    <Button appearance="primary" icon={<ArrowDownload20Regular />} disabled={busy} onClick={() => setReauthAction('download')}>
                      Скачать один раз
                    </Button>
                  )}
                  {job.status === 'DOWNLOADED' && (
                    <p className={styles.exportNotice}><ShieldError20Regular aria-hidden="true" /> Одноразовый токен очищен, артефакт отозван.</p>
                  )}
                  {['FAILED', 'CANCELLED', 'EXPIRED', 'DOWNLOADED'].includes(job.status) && (
                    <Button appearance="subtle" onClick={() => {
                      downloadTokenRef.current = undefined;
                      setJob(undefined);
                      setError('');
                    }}>Создать новый экспорт</Button>
                  )}
                </div>
              )}

              {error && <MessageBar intent="error" role="alert"><MessageBarBody>{error}</MessageBarBody></MessageBar>}
              <p className={styles.exportSecurityNote}>
                Создание и скачивание требуют повторной аутентификации. Одноразовый токен хранится только в памяти этой страницы и не попадает в URL или browser storage.
              </p>
            </div>
          </AccordionPanel>
        </AccordionItem>
      </Accordion>

      <ReauthenticateDialog
        open={Boolean(reauthAction)}
        actionLabel={reauthAction === 'download' ? 'скачивание экспорта аудита' : 'создание экспорта аудита'}
        onClose={() => setReauthAction(undefined)}
        onAuthenticated={runAfterAuthentication}
      />
    </section>
  );
};
