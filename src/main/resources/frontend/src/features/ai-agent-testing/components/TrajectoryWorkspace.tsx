import type { FormEvent } from 'react';
import {
  Badge,
  Button,
  DetailsDrawer,
  FeedbackBanner,
  Field,
  Input,
  PageState,
  Tabs,
} from '../../../components';
import { PageHeader } from '../../../components/containers';
import { ExternalLink, Play, RefreshCw, Search } from 'lucide-react';
import type {
  AgentRuntimeReplayEvaluation,
  AgentRuntimeTrajectory,
} from '../../../types';
import styles from '../AgentRuntimeTrajectoriesPage.module.css';
import {
  compactId,
  evidenceReasonLabel,
  evidenceStatusLabel,
  formatTime,
  interactionModeLabel,
  replayCheckLabel,
  safeJson,
  statusLabel,
  type ArtifactTab,
  type EvidenceView,
  type TrajectoryRelation,
} from './trajectoryPageState';
import { RunStatusBadge } from './RunStatusBadge';
import {
  AgentTestingDataTable,
  type AgentTestingDataTableColumn,
} from './AgentTestingDataTable';
import { AgentTestingFilterBar } from './AgentTestingFilterBar';

interface TrajectoryWorkspaceProps {
  runtimeSessionId: string;
  assistantMessageId: string;
  sessionIdInput: string;
  assistantMessageIdInput: string;
  limit: number;
  trajectories: AgentRuntimeTrajectory[];
  selectedTrajectory: AgentRuntimeTrajectory | null;
  detailsOpen: boolean;
  artifactTab: ArtifactTab;
  artifactValue: unknown;
  busy: boolean;
  replayPending: boolean;
  failedCount: number;
  evidenceView: EvidenceView | null;
  lastReplayResult: AgentRuntimeReplayEvaluation | null;
  trajectoryRelations: TrajectoryRelation[];
  onNavigate: (path: string) => void;
  onRefresh: () => void;
  onSubmitFilters: (event: FormEvent) => void;
  onSessionIdInputChange: (value: string) => void;
  onAssistantMessageIdInputChange: (value: string) => void;
  onLimitChange: (value: number) => void;
  onSelectTrajectory: (trajectoryId: string) => void;
  onDetailsOpenChange: (open: boolean) => void;
  onArtifactTabChange: (tab: ArtifactTab) => void;
  onReplayEval: (trajectoryId: string) => void;
}

const traceEventName = (event: Record<string, unknown>, index: number) => {
  const value = event.event ?? event.type ?? event.name ?? event.action;
  return typeof value === 'string' && value.trim() ? value : `Событие ${index + 1}`;
};

const traceEventSummary = (event: Record<string, unknown>) => {
  const time = event.timestamp ?? event.createdAt ?? event.at;
  const details = event.details ?? event.payload ?? event.result;
  const fragments = [
    typeof time === 'string' ? formatTime(time) : '',
    details && typeof details === 'object' ? safeJson(details) : '',
  ].filter(Boolean);
  return fragments.join(' · ');
};

export const TrajectoryWorkspace = ({
  runtimeSessionId,
  assistantMessageId,
  sessionIdInput,
  assistantMessageIdInput,
  limit,
  trajectories,
  selectedTrajectory,
  detailsOpen,
  artifactTab,
  artifactValue,
  busy,
  replayPending,
  failedCount,
  evidenceView,
  lastReplayResult,
  trajectoryRelations,
  onNavigate,
  onRefresh,
  onSubmitFilters,
  onSessionIdInputChange,
  onAssistantMessageIdInputChange,
  onLimitChange,
  onSelectTrajectory,
  onDetailsOpenChange,
  onArtifactTabChange,
  onReplayEval,
}: TrajectoryWorkspaceProps) => {
  const columns: AgentTestingDataTableColumn<AgentRuntimeTrajectory>[] = [
    {
      columnId: 'trajectoryId',
      label: 'ID записи',
      minWidth: 150,
      compare: (left, right) => left.id.localeCompare(right.id),
      renderCell: (trajectory) => (
        <Button appearance="transparent" size="small" onClick={() => onSelectTrajectory(trajectory.id)}>
          {compactId(trajectory.id)}
        </Button>
      ),
    },
    {
      columnId: 'assistantMessageId',
      label: 'ID сообщения',
      minWidth: 150,
      compare: (left, right) => String(left.assistantMessageId ?? '').localeCompare(String(right.assistantMessageId ?? '')),
      renderCell: (trajectory) => <span>{compactId(trajectory.assistantMessageId)}</span>,
    },
    {
      columnId: 'status',
      label: 'Статус',
      minWidth: 130,
      renderCell: (trajectory) => <RunStatusBadge status={trajectory.status} label={statusLabel(trajectory.status)} />,
    },
    {
      columnId: 'events',
      label: 'События',
      minWidth: 100,
      compare: (left, right) => left.eventCount - right.eventCount,
      renderCell: (trajectory) => trajectory.eventCount,
    },
    {
      columnId: 'finalEvent',
      label: 'Финальное событие',
      minWidth: 220,
      renderCell: (trajectory) => trajectory.finalEvent || 'Нет',
    },
    {
      columnId: 'createdAt',
      label: 'Создана',
      minWidth: 160,
      compare: (left, right) => new Date(left.createdAt).getTime() - new Date(right.createdAt).getTime(),
      renderCell: (trajectory) => formatTime(trajectory.createdAt),
    },
    {
      columnId: 'actions',
      label: 'Действия',
      minWidth: 90,
      renderCell: (trajectory) => (
        <Button
          appearance="subtle"
          size="small"
          iconOnly
          icon={<ExternalLink size={16} />}
          aria-label={`Открыть запись выполнения ${compactId(trajectory.id)}`}
          onClick={() => onSelectTrajectory(trajectory.id)}
        />
      ),
    },
  ];

  const hasLookup = Boolean(runtimeSessionId || assistantMessageId);

  return (
    <div className={styles.page} data-agent-testing-page="true">
      <div className={styles.content}>
        <PageHeader
          title="Записи выполнения агента"
          subtitle="Просматривайте последовательность событий, доказательства и результат локального повтора."
          actions={(
            <>
              <Button appearance="secondary" onClick={() => onNavigate('/chat')}>К чату</Button>
              <Button appearance="secondary" icon={<RefreshCw size={17} />} onClick={onRefresh} disabled={busy}>
                Обновить
              </Button>
            </>
          )}
        />

        <div className={styles.pageBody} data-agent-testing-body="true">
        <span>
          {runtimeSessionId ? compactId(runtimeSessionId) : selectedTrajectory ? compactId(selectedTrajectory.sessionId) : 'Сессия не выбрана'}
        </span>
        <form data-agent-testing-filter="true" onSubmit={onSubmitFilters}>
          <AgentTestingFilterBar
            label="Поиск записей выполнения"
            actions={(
              <Button appearance="primary" icon={<Search size={17} />} type="submit">Загрузить</Button>
            )}
          >
            <Field label="ID сессии">
              <Input value={sessionIdInput} onChange={(event) => onSessionIdInputChange(event.target.value)} placeholder="UUID сессии" />
            </Field>
            <Field label="ID сообщения ассистента">
              <Input value={assistantMessageIdInput} onChange={(event) => onAssistantMessageIdInputChange(event.target.value)} placeholder="Необязательный UUID" />
            </Field>
            <Field label="Лимит">
              <Input
                type="number"
                min={50}
                max={200}
                value={String(limit)}
                onChange={(event) => onLimitChange(Math.max(50, Math.min(Number(event.target.value) || 50, 200)))}
              />
            </Field>
          </AgentTestingFilterBar>
        </form>

        <section className={styles.metricsGrid} aria-label="Счётчики записей выполнения">
          <div className={styles.metric}><span>Записи</span><strong>{trajectories.length}</strong></div>
          <div className={styles.metric}><span>Ошибки</span><strong>{failedCount}</strong></div>
          <div className={styles.metric}><span>События выбранной записи</span><strong>{selectedTrajectory?.eventCount ?? 0}</strong></div>
          <div className={styles.metric}><span>Статус</span><RunStatusBadge status={selectedTrajectory?.status} label={statusLabel(selectedTrajectory?.status)} /></div>
        </section>

        {!hasLookup ? (
          <FeedbackBanner tone="info" body="Введите ID сессии или ID сообщения ассистента, чтобы загрузить записи выполнения." />
        ) : (
          <div data-agent-testing-table="true">
            <AgentTestingDataTable
              items={trajectories}
              columns={columns}
              getRowId={(trajectory) => trajectory.id}
              getRowLabel={(trajectory) => `Запись выполнения ${compactId(trajectory.id)}`}
              onRowClick={(trajectory) => onSelectTrajectory(trajectory.id)}
              ariaLabel="Записи выполнения агента"
              loading={busy && trajectories.length === 0}
              pageSize={25}
              responsiveCards
              emptyTitle="Нет записей выполнения"
              emptyDescription="Для выбранной сессии и сообщения записи ещё не созданы."
            />
          </div>
        )}

        <DetailsDrawer
          open={detailsOpen && Boolean(selectedTrajectory)}
          onOpenChange={onDetailsOpenChange}
          modalType="modal"
          title={selectedTrajectory ? `Запись ${compactId(selectedTrajectory.id)}` : 'Запись выполнения'}
          ariaLabel="Детали записи выполнения"
          width="720px"
          actions={selectedTrajectory ? (
            <Button
              appearance="primary"
              icon={<Play size={17} />}
              disabled={replayPending}
              onClick={() => onReplayEval(selectedTrajectory.id)}
            >
              {replayPending ? 'Проверяем…' : 'Локальная проверка'}
            </Button>
          ) : undefined}
        >
          {selectedTrajectory ? (
            <div className={styles.drawerContent}>
              <section className={styles.detailGrid} aria-label="Сводка записи выполнения">
                <div><span>Статус</span><RunStatusBadge status={selectedTrajectory.status} label={statusLabel(selectedTrajectory.status)} /></div>
                <div><span>Режим</span><strong>{interactionModeLabel(selectedTrajectory.interactionMode)}</strong></div>
                <div><span>Хэш пользователя</span><strong>{compactId(selectedTrajectory.userContentHash)}</strong></div>
                <div><span>Хэш ассистента</span><strong>{compactId(selectedTrajectory.assistantContentHash)}</strong></div>
              </section>

              {evidenceView ? (
                <section className={styles.evidencePanel} aria-label="Свежесть доказательств">
                  <div>
                    <span>Свежесть доказательств</span>
                    <Badge variant={evidenceView.status === 'FRESH' ? 'success' : 'warning'}>
                      {evidenceStatusLabel(evidenceView.status)}
                    </Badge>
                  </div>
                  <div><span>Причина устаревания</span><strong>{evidenceReasonLabel(evidenceView.staleReason)}</strong></div>
                  <div><span>Набор ссылок</span><strong>{compactId(evidenceView.referenceSetHash)}</strong></div>
                </section>
              ) : null}

              {lastReplayResult ? (
                <>
                  <FeedbackBanner
                    tone={lastReplayResult.evalPassed ? 'success' : 'error'}
                    body={lastReplayResult.evalPassed ? 'Локальная проверка пройдена' : 'Локальная проверка не пройдена'}
                  />
                  <section className={styles.replaySummary} aria-label="Итоги локальной проверки">
                    <div><span>Статус траектории</span><RunStatusBadge status={lastReplayResult.trajectoryStatus} label={statusLabel(lastReplayResult.trajectoryStatus)} /></div>
                    <div><span>Готовность повтора</span><strong>{lastReplayResult.replayReady ? 'Готов' : 'Не готов'}</strong></div>
                    <div><span>Результат оценки</span><strong>{lastReplayResult.evalPassed ? 'Пройдена' : 'Есть проблемы'}</strong></div>
                    {lastReplayResult.checks.length ? (
                      <div className={styles.replaySummaryWide}><span>Пройденные проверки</span><ul>{lastReplayResult.checks.map((check) => <li key={check}>{replayCheckLabel(check)}</li>)}</ul></div>
                    ) : null}
                    {lastReplayResult.failures.length ? (
                      <div className={styles.replaySummaryWide}><span>Причины отказа</span><ul>{lastReplayResult.failures.map((failure) => <li key={failure}>{replayCheckLabel(failure)}</li>)}</ul></div>
                    ) : null}
                  </section>
                </>
              ) : null}

              {trajectoryRelations.length ? (
                <section className={styles.relationPanel} aria-label="Связи графа выполнения">
                  <div className={styles.relationHeader}><h2>Связи запусков</h2><span>родитель / дочерний запуск</span></div>
                  <div className={styles.relationList}>
                    {trajectoryRelations.map((relation) => (
                      <Button
                        key={relation.key}
            variant="outline"
                        disabled={!relation.trajectory}
                        onClick={() => relation.trajectory && onSelectTrajectory(relation.trajectory.id)}
                      >
                        {relation.kind === 'child' ? 'Дочерний запуск' : 'Родительский запуск'} · {compactId(relation.executionId)} · {relation.target || relation.event || '-'}
                      </Button>
                    ))}
                  </div>
                </section>
              ) : null}

              <section className={styles.traceSequence} aria-labelledby="trace-sequence-title">
                <h2 id="trace-sequence-title">Последовательность событий</h2>
                {selectedTrajectory.trace.length ? (
                  <ol>
                    {selectedTrajectory.trace.map((event, index) => (
                      <li key={`${traceEventName(event, index)}-${index}`} tabIndex={0}>
                        <strong>{traceEventName(event, index)}</strong>
                        {traceEventSummary(event) ? <span>{traceEventSummary(event)}</span> : null}
                      </li>
                    ))}
                  </ol>
                ) : <PageState kind="empty" title="Событий нет" description="Трасса этой записи пока пуста." />}
              </section>

              <Tabs
                activeTab={artifactTab}
                onChange={(value) => onArtifactTabChange(value as ArtifactTab)}
                ariaLabel="Артефакты выполнения"
                tabs={[
                  { id: 'trace', label: 'Трасса' },
                  { id: 'replay', label: 'Заготовка повтора' },
                  { id: 'eval', label: 'Сводка оценки' },
                  { id: 'result', label: 'Результат проверки' },
                ]}
              />
              <pre className={styles.artifact} tabIndex={0}>{safeJson(artifactValue)}</pre>
            </div>
          ) : null}
        </DetailsDrawer>
        </div>
      </div>
    </div>
  );
};
