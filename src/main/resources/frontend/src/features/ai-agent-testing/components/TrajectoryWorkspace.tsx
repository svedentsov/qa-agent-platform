import React from 'react';
import {
  ArrowLeft,
  CheckCircle2,
  FileJson,
  PlayCircle,
  RefreshCw,
  Search,
  ShieldAlert,
  XCircle,
} from 'lucide-react';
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
import { evidenceStatusClass, statusClass } from './trajectoryPageUi';

interface TrajectoryWorkspaceProps {
  runtimeSessionId: string;
  assistantMessageId: string;
  sessionIdInput: string;
  assistantMessageIdInput: string;
  limit: number;
  trajectories: AgentRuntimeTrajectory[];
  selectedTrajectory: AgentRuntimeTrajectory | null;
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
  onSubmitFilters: (event: React.FormEvent) => void;
  onSessionIdInputChange: (value: string) => void;
  onAssistantMessageIdInputChange: (value: string) => void;
  onLimitChange: (value: number) => void;
  onSelectTrajectory: (trajectoryId: string) => void;
  onArtifactTabChange: (tab: ArtifactTab) => void;
  onReplayEval: (trajectoryId: string) => void;
}

export const TrajectoryWorkspace: React.FC<TrajectoryWorkspaceProps> = ({
  runtimeSessionId,
  assistantMessageId,
  sessionIdInput,
  assistantMessageIdInput,
  limit,
  trajectories,
  selectedTrajectory,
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
  onArtifactTabChange,
  onReplayEval,
}) => {
  return (
    <main className={styles.page}>
      <div className={styles.content}>
        <header className={styles.header}>
          <div>
            <nav className={styles.breadcrumbs} aria-label="Навигация">
              <button type="button" onClick={() => onNavigate('/ai-agent-testing')}>Тестирование агентов</button>
              <span>/</span>
              <span aria-current="page">Записи выполнения</span>
            </nav>
            <h1>Записи выполнения агента</h1>
            <div className={styles.headerMeta}>
              <span>{runtimeSessionId ? compactId(runtimeSessionId) : selectedTrajectory ? compactId(selectedTrajectory.sessionId) : 'Нужна сессия'}</span>
              <span>{trajectories.length} записей</span>
            </div>
          </div>
          <div className={styles.headerActions}>
            <button className={styles.secondaryButton} type="button" onClick={() => onNavigate('/chat')}>
              <ArrowLeft size={16} />
              Чат
            </button>
            <button className={styles.iconButton} type="button" aria-label="Обновить записи выполнения" onClick={onRefresh} disabled={busy}>
              <RefreshCw size={16} />
            </button>
          </div>
        </header>

        <form className={styles.toolbar} onSubmit={onSubmitFilters}>
          <label>
            <span>ID сессии</span>
            <input
              aria-label="ID сессии"
              value={sessionIdInput}
              onChange={(event) => onSessionIdInputChange(event.target.value)}
              placeholder="UUID"
            />
          </label>
          <label>
            <span>Сообщение ассистента</span>
            <input
              aria-label="ID сообщения ассистента"
              value={assistantMessageIdInput}
              onChange={(event) => onAssistantMessageIdInputChange(event.target.value)}
              placeholder="Необязательный UUID"
            />
          </label>
          <label>
            <span>Лимит</span>
            <input
              aria-label="Лимит записей выполнения"
              type="number"
              min={1}
              max={200}
              value={limit}
              onChange={(event) => onLimitChange(Math.max(1, Math.min(Number(event.target.value) || 50, 200)))}
            />
          </label>
          <button className={styles.primaryButton} type="submit">
            <Search size={16} />
            Загрузить
          </button>
        </form>

        <section className={styles.metricsGrid} aria-label="Счетчики записей выполнения">
          <div className={styles.metric}>
            <span>ЗАПИСИ</span>
            <strong>{trajectories.length}</strong>
          </div>
          <div className={styles.metric}>
            <span>ОШИБКИ</span>
            <strong>{failedCount}</strong>
          </div>
          <div className={styles.metric}>
            <span>СОБЫТИЯ</span>
            <strong>{selectedTrajectory?.eventCount || 0}</strong>
          </div>
          <div className={styles.metric}>
            <span>СТАТУС</span>
            <strong>{statusLabel(selectedTrajectory?.status)}</strong>
          </div>
        </section>

        {!runtimeSessionId && !assistantMessageId ? (
          <section className={`${styles.panel} ${styles.emptyState}`}>
            <ShieldAlert size={18} />
            <span>Введите ID сессии или ID сообщения ассистента, чтобы загрузить записи выполнения.</span>
          </section>
        ) : null}

        <section className={styles.splitLayout}>
          <section className={styles.panel}>
            <div className={styles.panelHeader}>
              <h2>Записи</h2>
              <FileJson size={18} />
            </div>
            <div className={styles.tableWrap}>
              <table className={styles.table}>
                <thead>
                  <tr>
                    <th>Запись</th>
                    <th>Статус</th>
                    <th>События</th>
                    <th>Финальное событие</th>
                    <th>Создана</th>
                  </tr>
                </thead>
                <tbody>
                  {trajectories.map((trajectory) => (
                    <tr
                      key={trajectory.id}
                      className={trajectory.id === selectedTrajectory?.id ? styles.selectedRow : undefined}
                    >
                      <td>
                        <button type="button" onClick={() => {
                          onSelectTrajectory(trajectory.id);
                        }}>
                          {compactId(trajectory.id)}
                        </button>
                        <span>{compactId(trajectory.assistantMessageId)}</span>
                      </td>
                      <td><span className={`${styles.statusPill} ${statusClass(trajectory)}`}>{statusLabel(trajectory.status)}</span></td>
                      <td>{trajectory.eventCount}</td>
                      <td>{trajectory.finalEvent || '-'}</td>
                      <td>{formatTime(trajectory.createdAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              {busy ? <div className={styles.emptyState}>Загрузка записей выполнения...</div> : null}
              {!busy && runtimeSessionId && !trajectories.length ? (
                <div className={styles.emptyState}>
                  <ShieldAlert size={18} />
                  <span>Нет записей выполнения</span>
                </div>
              ) : null}
            </div>
          </section>

          <section className={styles.panel}>
            <div className={styles.panelHeader}>
              <h2>Повтор и оценка</h2>
              <button
                className={styles.primaryButton}
                type="button"
                onClick={() => selectedTrajectory && onReplayEval(selectedTrajectory.id)}
                disabled={!selectedTrajectory || replayPending}
              >
                <PlayCircle size={16} />
                Локальная проверка
              </button>
            </div>

            {selectedTrajectory ? (
              <>
                <div className={styles.detailGrid}>
                  <div>
                    <span>Статус</span>
                    <strong className={`${styles.inlineStatus} ${statusClass(selectedTrajectory)}`}>{statusLabel(selectedTrajectory.status)}</strong>
                  </div>
                  <div>
                    <span>Режим</span>
                    <strong>{interactionModeLabel(selectedTrajectory.interactionMode)}</strong>
                  </div>
                  <div>
                    <span>Хэш пользователя</span>
                    <strong>{compactId(selectedTrajectory.userContentHash)}</strong>
                  </div>
                  <div>
                    <span>Хэш ассистента</span>
                    <strong>{compactId(selectedTrajectory.assistantContentHash)}</strong>
                  </div>
                </div>

                {evidenceView ? (
                  <section className={styles.evidencePanel} aria-label="Свежесть доказательств">
                    <div>
                      <span>Свежесть доказательств</span>
                      <strong className={`${styles.inlineStatus} ${evidenceStatusClass(evidenceView.status)}`}>
                        {evidenceStatusLabel(evidenceView.status)}
                      </strong>
                    </div>
                    <div>
                      <span>Причина устаревания</span>
                      <strong>{evidenceReasonLabel(evidenceView.staleReason)}</strong>
                    </div>
                    <div>
                      <span>Набор ссылок</span>
                      <strong>{compactId(evidenceView.referenceSetHash)}</strong>
                    </div>
                  </section>
                ) : null}

                {lastReplayResult ? (
                  <>
                    <div className={`${styles.replayBanner} ${lastReplayResult.evalPassed ? styles.replayPassed : styles.replayFailed}`}>
                      {lastReplayResult.evalPassed ? <CheckCircle2 size={18} /> : <XCircle size={18} />}
                      <span>{lastReplayResult.evalPassed ? 'Локальная проверка пройдена' : 'Локальная проверка не пройдена'}</span>
                    </div>
                    <section className={styles.replaySummary} aria-label="Итоги локальной проверки">
                      <div>
                        <span>Статус траектории</span>
                        <strong>{statusLabel(lastReplayResult.trajectoryStatus)}</strong>
                      </div>
                      <div>
                        <span>Готовность повтора</span>
                        <strong>{lastReplayResult.replayReady ? 'Готов' : 'Не готов'}</strong>
                      </div>
                      <div>
                        <span>Результат оценки</span>
                        <strong>{lastReplayResult.evalPassed ? 'Пройдена' : 'Есть проблемы'}</strong>
                      </div>
                      {lastReplayResult.checks.length ? (
                        <div className={styles.replaySummaryWide}>
                          <span>Пройденные проверки</span>
                          <ul>
                            {lastReplayResult.checks.map((check) => (
                              <li key={check}>{replayCheckLabel(check)}</li>
                            ))}
                          </ul>
                        </div>
                      ) : null}
                      {lastReplayResult.failures.length ? (
                        <div className={styles.replaySummaryWide}>
                          <span>Причины отказа</span>
                          <ul>
                            {lastReplayResult.failures.map((failure) => (
                              <li key={failure}>{replayCheckLabel(failure)}</li>
                            ))}
                          </ul>
                        </div>
                      ) : null}
                    </section>
                  </>
                ) : null}

                {trajectoryRelations.length ? (
                  <section className={styles.relationPanel} aria-label="Связи графа выполнения">
                    <div className={styles.relationHeader}>
                      <h3>Связи запусков</h3>
                      <span>родитель / дочерний запуск</span>
                    </div>
                    <div className={styles.relationList}>
                      {trajectoryRelations.map((relation) => (
                        <button
                          key={relation.key}
                          type="button"
                          className={styles.relationItem}
                          disabled={!relation.trajectory}
                          onClick={() => {
                            if (!relation.trajectory) return;
                            onSelectTrajectory(relation.trajectory.id);
                          }}
                        >
                          <span className={styles.relationKind}>
                            {relation.kind === 'child' ? 'Дочерний запуск' : 'Родительский запуск'}
                          </span>
                          <strong>{compactId(relation.executionId)}</strong>
                          <span>{relation.target || relation.event || '-'}</span>
                          <small>
                            {relation.trajectory
                              ? `${statusLabel(relation.trajectory.status)} · ${relation.trajectory.finalEvent || '-'}`
                              : 'Трасса вне текущей выборки'}
                          </small>
                        </button>
                      ))}
                    </div>
                  </section>
                ) : null}

                <div className={styles.tabs} role="tablist" aria-label="Артефакты выполнения">
                  {([
                    ['trace', 'Трасса'],
                    ['replay', 'Заготовка повтора'],
                    ['eval', 'Сводка оценки'],
                    ['result', 'Результат проверки'],
                  ] as [ArtifactTab, string][]).map(([tab, label]) => (
                    <button
                      key={tab}
                      type="button"
                      role="tab"
                      aria-selected={artifactTab === tab}
                      className={artifactTab === tab ? styles.activeTab : undefined}
                      onClick={() => onArtifactTabChange(tab)}
                    >
                      {label}
                    </button>
                  ))}
                </div>

                <pre className={styles.artifact}>{safeJson(artifactValue)}</pre>
              </>
            ) : (
              <div className={styles.emptyState}>
                <ShieldAlert size={18} />
                <span>Выберите запись выполнения</span>
              </div>
            )}
          </section>
        </section>
      </div>
    </main>
  );
};
