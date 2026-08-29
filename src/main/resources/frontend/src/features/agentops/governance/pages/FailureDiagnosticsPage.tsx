import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import {
  AlertTriangle,
  ArrowUpRight,
  CheckCircle2,
  ClipboardCheck,
  Copy,
  FileText,
  GitBranch,
  ListRestart,
  RefreshCw,
  RotateCw,
  ShieldAlert,
  XCircle,
} from 'lucide-react';
import { useRouter } from '../../../../hooks/useRouter';
import { useFailureDiagnostics, useRetryFailureDiagnosticsRun } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { FailureDiagnosticsOption, FailureDiagnosticsQuery, FailureDiagnosticsResponse } from '../types';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Label, Select } from '../components/GovernanceControls';

type Diagnostics = FailureDiagnosticsResponse;
type TextBlock = NonNullable<Diagnostics['failedStep']['expected']>;
type Diff = NonNullable<Diagnostics['failedStep']['diff']>;
type DiffChunk = Diff['chunks'][number];
type LogLine = Diagnostics['logsTrace']['lines'][number];

const extractPathRunId = (pathname: string): string => {
  const match = pathname.match(/^\/agentops\/runs\/([^/]+)\/failure-diagnostics$/);
  return match?.[1] ? decodeURIComponent(match[1]) : '';
};

const buildSearch = (params: Record<string, string | undefined>): string => {
  const searchParams = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value && value.trim()) {
      searchParams.set(key, value.trim());
    }
  });
  const serialized = searchParams.toString();
  return serialized ? `?${serialized}` : '';
};

const display = (value?: string | number | null, fallback = 'Недоступно'): string => {
  if (value === null || value === undefined) {
    return fallback;
  }
  const text = String(value).trim();
  return text || fallback;
};

const VALUE_LABELS: Record<string, string> = {
  blocked: 'Заблокировано',
  complete: 'Завершено',
  completed: 'Завершено',
  danger: 'Критично',
  error: 'Ошибка',
  fail: 'Падение',
  failed: 'Падение',
  high: 'Высокая',
  info: 'Инфо',
  low: 'Низкая',
  medium: 'Средняя',
  pass: 'Пройдено',
  passed: 'Пройдено',
  queued: 'В очереди',
  running: 'Выполняется',
  success: 'Успешно',
  warn: 'Предупреждение',
  warning: 'Предупреждение',
};

const TITLE_LABELS: Record<string, string> = {
  'Actual Result': 'Фактический результат',
  'Expected Result': 'Ожидаемый результат',
  'User Input': 'Ввод пользователя',
};

const localizeValue = (value?: string | number | null, fallback = 'Недоступно'): string => {
  const text = display(value, fallback);
  return VALUE_LABELS[text.toLowerCase()] ?? text;
};

const localizeTitle = (value?: string | null, fallback = 'Недоступно'): string => {
  const text = display(value, fallback);
  return TITLE_LABELS[text] ?? text;
};

const compactId = (value?: string | null): string => {
  const text = value?.trim();
  if (!text) {
    return 'Прогон';
  }
  return text.length > 18 ? `${text.slice(0, 8)}...${text.slice(-6)}` : text;
};

const formatDate = (value?: string | null): string => {
  if (!value) {
    return 'Недоступно';
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return value;
  }
  return new Intl.DateTimeFormat('ru-RU', {
    month: 'short',
    day: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
};

const formatDuration = (value?: number | null): string => {
  if (value === null || value === undefined || Number.isNaN(value)) {
    return 'Недоступно';
  }
  if (value < 1000) {
    return `${Math.max(0, Math.round(value))} мс`;
  }
  const totalSeconds = Math.round(value / 1000);
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  return minutes > 0 ? `${minutes} мин ${seconds.toString().padStart(2, '0')} с` : `${seconds} с`;
};

const formatOffset = (value?: number | null): string => {
  if (value === null || value === undefined || Number.isNaN(value)) {
    return '--';
  }
  return value < 1000 ? `+${value} мс` : `+${(value / 1000).toFixed(1)} с`;
};

const formatScore = (value?: number | null): string => {
  if (value === null || value === undefined || Number.isNaN(value)) {
    return '--';
  }
  return `${value.toFixed(value % 1 === 0 ? 0 : 1)}%`;
};

const toneClass = (value?: string | null): string => {
  const normalized = value?.trim().toLowerCase() ?? '';
  if (
    normalized.includes('fail')
    || normalized.includes('error')
    || normalized.includes('critical')
    || normalized.includes('high')
    || normalized.includes('danger')
    || normalized.includes('block')
  ) {
    return styles.statusDanger;
  }
  if (normalized.includes('warn') || normalized.includes('medium') || normalized.includes('attention')) {
    return styles.statusWarning;
  }
  if (normalized.includes('success') || normalized.includes('pass') || normalized.includes('complete') || normalized.includes('low')) {
    return styles.statusSuccess;
  }
  return styles.statusNeutral;
};

const diffClass = (chunk: DiffChunk): string => {
  if (chunk.type === 'added') {
    return styles.failureDiffAdded;
  }
  if (chunk.type === 'removed') {
    return styles.failureDiffRemoved;
  }
  return styles.failureDiffEqual;
};

const copyToClipboard = async (value?: string | null) => {
  if (!value) {
    return;
  }
  try {
    await navigator.clipboard.writeText(value);
    toast.success('Скопировано в буфер обмена');
  } catch {
    toast.error('Не удалось скопировать');
  }
};

const StatusBadge: React.FC<{ value?: string | null; tone?: string | null }> = ({ value, tone }) => (
  <span className={`${styles.failureStatusBadge} ${toneClass(tone ?? value)}`}>
    {localizeValue(value, 'Неизвестно')}
  </span>
);

const EmptyLine: React.FC<{ children: React.ReactNode }> = ({ children }) => (
  <div className={styles.failureEmptyLine}>{children}</div>
);

const TextBlockCard: React.FC<{ title: string; block?: TextBlock | null; fallback?: string }> = ({ title, block, fallback }) => {
  const text = block?.text ?? fallback ?? '';
  const isExpected = block?.tone === 'expected';
  const isActual = block?.tone === 'actual';
  return (
    <section
      className={`${styles.failureTextBlock} ${isExpected ? styles.failureExpected : ''} ${
        isActual ? styles.failureActual : ''
      }`}
    >
      <div className={styles.failureBlockHeader}>
        <h4>{localizeTitle(block?.title ?? title)}</h4>
        {text ? (
          <Button
            type="button"
            className={styles.failureIconButton}
            onClick={() => void copyToClipboard(text)}
            aria-label={`Скопировать: ${localizeTitle(title)}`}
          >
            <Copy size={15} />
          </Button>
        ) : null}
      </div>
      {text ? <p>{text}</p> : <EmptyLine>Текст не зафиксирован.</EmptyLine>}
    </section>
  );
};

const DiffPanel: React.FC<{ diff?: Diagnostics['failedStep']['diff'] | null }> = ({ diff }) => {
  if (!diff?.chunks?.length) {
    return <EmptyLine>Текстовый diff для этого падения недоступен.</EmptyLine>;
  }
  return (
    <div className={styles.failureDiffGrid}>
      {diff.chunks.map((chunk, index) => (
        <pre key={`${chunk.type}-${index}`} className={`${styles.failureDiffChunk} ${diffClass(chunk)}`}>
          {chunk.type === 'added' ? '+ ' : chunk.type === 'removed' ? '- ' : '  '}
          {chunk.text}
        </pre>
      ))}
    </div>
  );
};

const RetrySelect: React.FC<{
  label: string;
  value: string;
  options: FailureDiagnosticsOption[];
  onChange: (value: string) => void;
}> = ({ label, value, options, onChange }) => (
  <Label className={styles.failureRetryField}>
    <span>{label}</span>
    <Select className={styles.platformFailureSelect} value={value} onChange={(event) => onChange(event.target.value)}>
      {options.map((option) => (
        <option key={option.value} value={option.value} disabled={option.disabled}>
          {option.label}
        </option>
      ))}
    </Select>
  </Label>
);

const LogsPanel: React.FC<{ lines: LogLine[]; truncated: boolean }> = ({ lines, truncated }) => {
  if (!lines.length) {
    return <EmptyLine>Логи для этого прогона не найдены.</EmptyLine>;
  }
  return (
    <div className={styles.failureLogList}>
      {lines.map((line, index) => (
        <div key={`${line.traceEventId ?? 'line'}-${index}`} className={styles.failureLogLine}>
          <span>{formatOffset(line.offsetMs)}</span>
          <span className={toneClass(line.status ?? line.level)}>{localizeValue(line.status ?? line.level, 'Инфо')}</span>
          <strong>{display(line.eventType, 'событие')}</strong>
          <p>{display(line.message, 'Сообщение отсутствует')}</p>
        </div>
      ))}
      {truncated ? <EmptyLine>Вывод логов обрезан до диагностического окна.</EmptyLine> : null}
    </div>
  );
};

export const FailureDiagnosticsPage: React.FC = () => {
  const { pathname, search, navigate } = useRouter();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const pathRunId = useMemo(() => extractPathRunId(pathname), [pathname]);
  const runId = searchParams.get('runId')?.trim() || pathRunId;
  const projectId = searchParams.get('projectId')?.trim() || undefined;
  const modelVersionId = searchParams.get('modelVersionId')?.trim() || undefined;
  const selectedStepCode = searchParams.get('selectedStepCode')?.trim() || undefined;

  const query = useMemo<FailureDiagnosticsQuery>(
    () => ({
      projectId,
      modelVersionId,
      selectedStepCode,
      includeTracePayload: false,
    }),
    [modelVersionId, projectId, selectedStepCode]
  );

  const diagnosticsQuery = useFailureDiagnostics(runId || undefined, query);
  const retryMutation = useRetryFailureDiagnosticsRun();
  const diagnostics = diagnosticsQuery.data;
  const retryDefaults = diagnostics?.retryOptions.defaults;
  const retryFromOptions = diagnostics?.retryOptions.retryFrom ?? [];
  const retryModeOptions = diagnostics?.retryOptions.retryMode ?? [];
  const [retryFrom, setRetryFrom] = useState('');
  const [retryMode, setRetryMode] = useState('');

  useEffect(() => {
    setRetryFrom(retryDefaults?.retryFrom ?? retryFromOptions.find((option) => !option.disabled)?.value ?? '');
    setRetryMode(retryDefaults?.retryMode ?? retryModeOptions.find((option) => !option.disabled)?.value ?? '');
  }, [retryDefaults?.retryFrom, retryDefaults?.retryMode, retryFromOptions, retryModeOptions]);

  const navigateWithContext = (path?: string | null) => {
    if (!path) {
      return;
    }
    navigate(path);
  };

  const handleRetry = async () => {
    if (!runId || !retryFrom || !retryMode || !diagnostics?.retryOptions.canRetry) {
      return;
    }
    try {
      const response = await retryMutation.mutateAsync({
        runId,
        payload: {
          retryFrom,
          mode: retryMode,
        },
      });
      toast.success(`Повторный прогон запущен: ${compactId(response.runId)}`);
      navigate(response.diagnosticsPath ?? `/agentops/failure-diagnostics${buildSearch({ runId: response.runId })}`);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Не удалось запустить повторный прогон');
    }
  };

  const retryDisabled = retryMutation.isPending || !diagnostics?.retryOptions.canRetry || !retryFrom || !retryMode;

  return (
    <AgentOpsGovernanceTemplate
      title="Диагностика падения"
      subtitle="Анализ падений прогонов на уровне конкретного запуска."
      meta={diagnostics ? (
        <StatusBadge
          value={diagnostics.header.verdict ?? diagnostics.header.status}
          tone={diagnostics.status.badgeTone}
        />
      ) : undefined}
      toolbar={diagnostics ? (
        <div className={styles.failureActions}>
          <Button type="button" className={styles.failureButton} onClick={() => navigateWithContext(diagnostics.navigation.inspectorPath)}>
            <ArrowUpRight size={16} />
            Инспектор
          </Button>
          <Button type="button" className={styles.failureButton} onClick={() => navigateWithContext(diagnostics.navigation.lineagePath)}>
            <GitBranch size={16} />
            Трассировка
          </Button>
          <Button type="button" className={styles.failurePrimaryButton} disabled={retryDisabled} onClick={() => void handleRetry()}>
            <RefreshCw size={16} className={retryMutation.isPending ? styles.failureSpin : ''} />
            Повторить
          </Button>
        </div>
      ) : undefined}
    >
      <div className={styles.failureDiagnosticsRoot}>
        {!runId ? (
          <div className={styles.failureLanding}>
            <AlertTriangle size={28} />
            <h2>Откройте упавший прогон</h2>
            <p>Передайте ID запуска в адресе, чтобы посмотреть диагностику падения.</p>
            <Button type="button" className={styles.secondaryButton} onClick={() => navigate('/ai-agent-testing')}>
              Открыть результаты запусков
            </Button>
          </div>
        ) : null}

        {runId && diagnosticsQuery.isLoading ? <div className={styles.loadingState}>Загрузка диагностики падения...</div> : null}

        {runId && diagnosticsQuery.error instanceof Error ? (
          <div className={styles.errorState}>{diagnosticsQuery.error.message}</div>
        ) : null}

        {diagnostics ? (
          <>
            <section className={styles.failureCommandBar} aria-label="Контекст запуска">
              <div className={styles.failureCommandMain}>
                <div>
                  <strong className={styles.failureRunId}>
                    {display(diagnostics.header.displayRunId, compactId(diagnostics.header.runId))}
                  </strong>
                  <div className={styles.failureCommandMeta}>
                    <span>Старт: {formatDate(diagnostics.header.startedAt)}</span>
                    <span>Длительность: {formatDuration(diagnostics.header.durationMs)}</span>
                    <span>Среда: {display(diagnostics.header.environment)}</span>
                    <span>Модель: {display(diagnostics.header.modelName ?? diagnostics.header.modelVersionId)}</span>
                    <span>Запущено: {display(diagnostics.header.triggeredBy)}</span>
                    {diagnostics.header.commitSha ? <span>Коммит: {compactId(diagnostics.header.commitSha)}</span> : null}
                  </div>
                </div>
              </div>
            </section>

            <nav className={styles.failureTabRail} aria-label="Разделы диагностики падения">
              {['Диагностика падения', 'Таймлайн выполнения', 'Шаги теста', 'Артефакты', 'Производительность', 'Конфигурация'].map((label, index) => (
                <Button
                  key={label}
                  type="button"
                  className={`${styles.failureTab} ${index === 0 ? styles.failureTabActive : ''}`}
                  onClick={() => index === 0 ? undefined : navigateWithContext(diagnostics.navigation.inspectorPath)}
                >
                  {label}
                </Button>
              ))}
            </nav>

            <section className={styles.failureSummaryGrid}>
              <article className={styles.failureCard}>
                <h2>Тест-кейс</h2>
                <strong>{display(diagnostics.testCase.testCaseId ?? diagnostics.testCase.scenarioId, 'Сценарий')}</strong>
                <p>{display(diagnostics.testCase.title ?? diagnostics.testCase.description, 'Описание сценария не зафиксировано.')}</p>
                <Button type="button" className={styles.failureTextLink} onClick={() => navigateWithContext(diagnostics.navigation.reviewDetailsPath)}>
                  Открыть детали ревью
                  <ArrowUpRight size={14} />
                </Button>
              </article>

              <article className={styles.failureCard}>
                <h2>Сводка результата</h2>
                <div className={styles.failureMetricGrid}>
                  <span>
                    <small>Выполнено шагов</small>
                    <strong>
                      {diagnostics.resultSummary.stepsExecuted}/{diagnostics.resultSummary.stepsTotal}
                    </strong>
                  </span>
                  <span>
                    <small>Проверки</small>
                    <strong>
                      {diagnostics.resultSummary.assertionsFailed}/{diagnostics.resultSummary.assertionsTotal} провалено
                    </strong>
                  </span>
                  <span>
                    <small>Оценка</small>
                    <strong>{formatScore(diagnostics.resultSummary.scorePercent)}</strong>
                  </span>
                  <span>
                    <small>Критичность</small>
                    <strong>{localizeValue(diagnostics.resultSummary.severityLabel ?? diagnostics.resultSummary.severity)}</strong>
                  </span>
                </div>
              </article>

              <article className={styles.failureCard}>
                <h2>Причина падения</h2>
                <strong>{display(diagnostics.failureReason.title, 'Причина падения')}</strong>
                <p>{display(diagnostics.failureReason.summary, 'Краткое описание причины недоступно.')}</p>
              </article>

              <article className={styles.failureCard}>
                <h2>Статус</h2>
                <StatusBadge value={diagnostics.status.status ?? diagnostics.header.status} tone={diagnostics.status.badgeTone} />
                <p>Первое падение: {display(diagnostics.status.firstFailure)}</p>
                <p>Проваленные проверки: {diagnostics.status.failedAssertions.length ? diagnostics.status.failedAssertions.join(', ') : 'Нет'}</p>
              </article>
            </section>

            <section className={styles.failureMainGrid}>
              <article className={styles.failurePanel}>
                <div className={styles.failurePanelHeader}>
                  <h2>
                    <ShieldAlert size={18} />
                    {display(diagnostics.failedStep.stepTitle, 'Проваленный шаг')}
                  </h2>
                  <StatusBadge value={diagnostics.failedStep.status ?? diagnostics.status.status} />
                </div>
                <TextBlockCard title="Ввод пользователя" block={{ title: 'Ввод пользователя', text: diagnostics.failedStep.userInput ?? diagnostics.testCase.userInput, tone: 'neutral', payload: null }} />
                <TextBlockCard title="Ожидаемый результат" block={diagnostics.failedStep.expected} />
                <TextBlockCard title="Фактический результат" block={diagnostics.failedStep.actual} />
                {diagnostics.failedStep.assertion ? (
                  <div className={styles.failureAssertion}>
                    <span>Проверка</span>
                    <StatusBadge value={diagnostics.failedStep.assertion.status} tone={diagnostics.failedStep.assertion.severity} />
                    <p>{display(diagnostics.failedStep.assertion.title ?? diagnostics.failedStep.assertion.code)}</p>
                  </div>
                ) : null}
                <h3>Ключевые отличия</h3>
                <DiffPanel diff={diagnostics.failedStep.diff} />
              </article>

              <article className={styles.failurePanel}>
                <div className={styles.failurePanelHeader}>
                  <h2>
                    <AlertTriangle size={18} />
                    Анализ первопричины
                  </h2>
                  {diagnostics.rootCause.confidence ? <StatusBadge value={diagnostics.rootCause.confidence} /> : null}
                </div>
                <section>
                  <h3>Вероятная первопричина</h3>
                  <p>{display(diagnostics.rootCause.likelyRootCause, 'Вероятная первопричина не определена.')}</p>
                </section>
                <section>
                  <h3>Факторы</h3>
                  {diagnostics.rootCause.contributingFactors.length ? (
                    <ul className={styles.failureRootList}>
                      {diagnostics.rootCause.contributingFactors.map((factor) => (
                        <li key={`${factor.code}-${factor.traceEventId ?? factor.label}`}>
                          <strong>{display(factor.label ?? factor.code, 'Фактор')}</strong>
                          <span>{display(factor.evidence, 'Текст доказательства отсутствует')}</span>
                        </li>
                      ))}
                    </ul>
                  ) : (
                    <EmptyLine>Связанные факторы не обнаружены.</EmptyLine>
                  )}
                </section>
                <section>
                  <h3>Рекомендации</h3>
                  {diagnostics.rootCause.recommendations.length ? (
                    <ul className={styles.failureRootList}>
                      {diagnostics.rootCause.recommendations.map((recommendation) => (
                        <li key={recommendation.code ?? recommendation.title}>
                          <strong>{display(recommendation.title, 'Рекомендация')}</strong>
                          <span>{display(recommendation.description, 'Описание отсутствует')}</span>
                        </li>
                      ))}
                    </ul>
                  ) : (
                    <EmptyLine>Рекомендации не сформированы.</EmptyLine>
                  )}
                </section>
              </article>

              <aside className={styles.failureSideColumn}>
                <article className={styles.failurePanel}>
                  <div className={styles.failurePanelHeader}>
                    <h2>
                      <FileText size={18} />
                      Логи и трасса
                    </h2>
                    <Button
                      type="button"
                      className={styles.failureIconButton}
                      onClick={() => void copyToClipboard(diagnostics.logsTrace.lines.map((line) => line.message).join('\n'))}
                      aria-label="Скопировать логи"
                    >
                      <Copy size={15} />
                    </Button>
                  </div>
                  <LogsPanel lines={diagnostics.logsTrace.lines} truncated={diagnostics.logsTrace.truncated} />
                </article>

                <article className={styles.failurePanel}>
                  <div className={styles.failurePanelHeader}>
                    <h2>
                      <ClipboardCheck size={18} />
                      Стек-трейс
                    </h2>
                    <Button
                      type="button"
                      className={styles.failureIconButton}
                      onClick={() => void copyToClipboard(diagnostics.stackTrace.frames.join('\n'))}
                      aria-label="Скопировать стек-трейс"
                    >
                      <Copy size={15} />
                    </Button>
                  </div>
                  {diagnostics.stackTrace.available ? (
                    <>
                      <p className={styles.failureStackSummary}>
                        {display(diagnostics.stackTrace.errorType, 'Ошибка')}: {display(diagnostics.stackTrace.message, 'Сообщение отсутствует')}
                      </p>
                      <pre className={styles.failureStack}>{diagnostics.stackTrace.frames.join('\n')}</pre>
                    </>
                  ) : (
                    <EmptyLine>Стек-трейс не зафиксирован.</EmptyLine>
                  )}
                </article>
              </aside>
            </section>

            <section className={styles.failureBottomGrid}>
              <article className={styles.failurePanel}>
                <div className={styles.failurePanelHeader}>
                  <h2>
                    <ListRestart size={18} />
                    Связанные падения
                  </h2>
                  <span>{diagnostics.relatedFailures.length} прогонов</span>
                </div>
                {diagnostics.relatedFailures.length ? (
                  <div className={styles.failureTableWrap}>
                    <table className={styles.failureRelatedTable}>
                      <thead>
                        <tr>
                          <th>ID прогона</th>
                          <th>Тест-кейс</th>
                          <th>Проваленный шаг</th>
                          <th>Причина падения</th>
                          <th>Дата</th>
                          <th>Среда</th>
                          <th>Статус</th>
                        </tr>
                      </thead>
                      <tbody>
                        {diagnostics.relatedFailures.map((failure) => (
                          <tr key={failure.runId}>
                            <td>
                              <Button type="button" onClick={() => navigateWithContext(failure.diagnosticsPath)}>
                                {display(failure.displayRunId, compactId(failure.runId))}
                              </Button>
                            </td>
                            <td>{display(failure.testCaseTitle ?? failure.testCaseId)}</td>
                            <td>{display(failure.failedStep)}</td>
                            <td>{display(failure.failureReason)}</td>
                            <td>{formatDate(failure.date)}</td>
                            <td>{display(failure.environment)}</td>
                            <td>
                              <StatusBadge value={failure.status} />
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                ) : (
                  <EmptyLine>Связанные падения не найдены.</EmptyLine>
                )}
              </article>

              <article className={styles.failurePanel}>
                <div className={styles.failurePanelHeader}>
                  <h2>
                    <RotateCw size={18} />
                    Параметры повтора
                  </h2>
                  {diagnostics.retryOptions.canRetry ? <CheckCircle2 size={18} /> : <XCircle size={18} />}
                </div>
                <div className={styles.failureRetryControls}>
                  <RetrySelect label="Повторить с" value={retryFrom} options={retryFromOptions} onChange={setRetryFrom} />
                  <RetrySelect label="Режим повтора" value={retryMode} options={retryModeOptions} onChange={setRetryMode} />
                  <Button type="button" className={styles.failurePrimaryButton} disabled={retryDisabled} onClick={() => void handleRetry()}>
                    <RefreshCw size={16} className={retryMutation.isPending ? styles.failureSpin : ''} />
                    {retryMutation.isPending ? 'Запуск...' : 'Повторить'}
                  </Button>
                </div>
                {!diagnostics.retryOptions.canRetry ? <p className={styles.failureMuted}>{display(diagnostics.retryOptions.disabledReason)}</p> : null}
                {diagnostics.pageMeta.warnings.length ? (
                  <ul className={styles.failureWarningList}>
                    {diagnostics.pageMeta.warnings.map((warning) => (
                      <li key={warning}>{warning}</li>
                    ))}
                  </ul>
                ) : null}
              </article>
            </section>
          </>
        ) : null}
      </div>
    </AgentOpsGovernanceTemplate>
  );
};
