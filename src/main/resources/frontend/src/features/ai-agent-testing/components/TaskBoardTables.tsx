import React from 'react';
import { Button } from '@fluentui/react-components';
import {
  Activity,
  CheckCircle2,
  HeartPulse,
  PlayCircle,
  RefreshCw,
  ShieldAlert,
  XCircle,
} from 'lucide-react';
import type {
  AgentAsyncDelegationEntry,
  AgentRuntimeProcessEntry,
  AgentRuntimeTask,
  AgentRuntimeTaskLease,
  AgentRuntimeTaskStatus,
} from '../../../types';
import styles from '../AgentRuntimeTaskBoardPage.module.css';
import {
  compactId,
  firstLease,
  formatTime,
  runtimeLinkLabel,
  safeJson,
  statusLabel,
  type TaskAction,
} from './taskBoardState';

const statusClass = (status: AgentRuntimeTaskStatus) => {
  switch (status) {
    case 'SUCCEEDED':
      return styles.statusSuccess;
    case 'FAILED':
    case 'BLOCKED':
      return styles.statusDanger;
    case 'CLAIMED':
    case 'RUNNING':
      return styles.statusInfo;
    case 'CANCELLED':
      return styles.statusMuted;
    default:
      return styles.statusQueued;
  }
};

const asyncDelegationStatusClass = (status: string) => {
  switch (status) {
    case 'SUCCEEDED':
      return styles.statusSuccess;
    case 'FAILED':
    case 'REJECTED':
      return styles.statusDanger;
    case 'RUNNING':
      return styles.statusInfo;
    case 'CANCELLED':
      return styles.statusMuted;
    default:
      return styles.statusQueued;
  }
};

export const TaskTable: React.FC<{
  taskRows: AgentRuntimeTask[];
  leases: AgentRuntimeTaskLease[];
  loading: boolean;
  busy: boolean;
  onRefresh: () => void;
  onTaskAction: (task: AgentRuntimeTask, action: TaskAction) => void;
}> = ({
  taskRows,
  leases,
  loading,
  busy,
  onRefresh,
  onTaskAction,
}) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Задачи</h2>
      <Button className={styles.iconButton} type="button" aria-label="Обновить задачи" onClick={onRefresh} disabled={busy}>
        <RefreshCw size={16} />
      </Button>
    </div>
    <div className={styles.tableWrap}>
      <table className={styles.table} data-agent-testing-table="true">
        <thead>
          <tr>
            <th>Задача</th>
            <th>Создана</th>
            <th>Статус</th>
            <th>Причина блокировки</th>
            <th>Агент</th>
            <th>Ошибки</th>
            <th>Исполнитель аренды</th>
            <th>Срок аренды</th>
            <th>Вход</th>
            <th>Действия</th>
          </tr>
        </thead>
        <tbody>
          {taskRows.map((task) => {
            const lease = firstLease(leases, task.id);
            const leaseExpired = lease ? new Date(lease.expiresAt).getTime() <= Date.now() : false;
            const leaseActive = Boolean(lease && !leaseExpired);
            return (
              <tr key={task.id}>
                <td><strong>{compactId(task.id)}</strong></td>
                <td>{formatTime(task.createdAt)}</td>
                <td>
                  <span className={`${styles.statusPill} ${statusClass(task.status)}`}>{statusLabel(task.status)}</span>
                </td>
                <td>{task.blockedReason || '-'}</td>
                <td>{task.assignedAgent || '-'}</td>
                <td>{task.failureCount ?? 0}</td>
                <td>{lease?.workerId || '-'}</td>
                <td>{lease ? (leaseExpired ? 'истекла' : `до ${formatTime(lease.expiresAt)}`) : '-'}</td>
                <td><pre>{safeJson(task.inputPayload)}</pre></td>
                <td>
                  <div className={styles.rowActions}>
                    <Button type="button" className={styles.iconButton} aria-label={`Пульс ${task.id}`} title="Пульс" onClick={() => onTaskAction(task, 'heartbeat')} disabled={!leaseActive || busy}>
                      <HeartPulse size={15} />
                    </Button>
                    <Button type="button" className={styles.iconButton} aria-label={`Отметить выполнение ${task.id}`} title="Отметить выполнение" onClick={() => onTaskAction(task, 'running')} disabled={!leaseActive || busy}>
                      <PlayCircle size={15} />
                    </Button>
                    <Button type="button" className={styles.iconButton} aria-label={`Завершить ${task.id}`} title="Завершить" onClick={() => onTaskAction(task, 'complete')} disabled={!leaseActive || busy}>
                      <CheckCircle2 size={15} />
                    </Button>
                    <Button type="button" className={styles.iconButton} aria-label={`Отметить ошибку ${task.id}`} title="Отметить ошибку" onClick={() => onTaskAction(task, 'fail')} disabled={!leaseActive || busy}>
                      <XCircle size={15} />
                    </Button>
                  </div>
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
      {loading ? <div className={styles.emptyState}>Загрузка доски задач...</div> : null}
      {!loading && !taskRows.length ? (
        <div className={styles.emptyState}>
          <ShieldAlert size={18} />
          <span>Задач нет</span>
        </div>
      ) : null}
    </div>
  </section>
);

export const AsyncDelegationsTable: React.FC<{
  asyncDelegations: AgentAsyncDelegationEntry[];
  loading: boolean;
  busy: boolean;
  hasRunningAsyncDelegations: boolean;
  onRefresh: () => void;
  onCancel: (handleId: string) => void;
  onInterrupt: (handleId: string) => void;
  onInterruptAll: () => void;
}> = ({
  asyncDelegations,
  loading,
  busy,
  hasRunningAsyncDelegations,
  onRefresh,
  onCancel,
  onInterrupt,
  onInterruptAll,
}) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Фоновые дочерние запуски</h2>
      <div className={styles.headerActions}>
        <Button className={styles.iconButton} type="button" aria-label="Обновить фоновые дочерние запуски" onClick={onRefresh} disabled={busy}>
          <RefreshCw size={16} />
        </Button>
        <Button className={styles.secondaryButton} type="button" onClick={onInterruptAll} disabled={!hasRunningAsyncDelegations || busy}>
          <ShieldAlert size={16} />
          Прервать активные
        </Button>
      </div>
    </div>
    <div className={styles.tableWrap}>
      <table className={styles.table} data-agent-testing-table="true">
        <thead>
          <tr>
            <th>Запуск</th>
            <th>Создан</th>
            <th>Статус</th>
            <th>Цель</th>
            <th>Родитель</th>
            <th>Дочерний запуск</th>
            <th>Задача</th>
            <th>Причина</th>
            <th>Действия</th>
          </tr>
        </thead>
        <tbody>
          {asyncDelegations.map((entry) => {
            const isRunning = entry.status === 'RUNNING';
            const rejectionReason = typeof entry.metadata?.rejectionReason === 'string'
              ? entry.metadata.rejectionReason
              : '';
            return (
              <tr key={entry.handleId}>
                <td><strong>{compactId(entry.handleId)}</strong></td>
                <td>{formatTime(entry.createdAt)}</td>
                <td>
                  <span className={`${styles.statusPill} ${asyncDelegationStatusClass(entry.status)}`}>{statusLabel(entry.status)}</span>
                </td>
                <td>{entry.target || '-'}</td>
                <td>{compactId(entry.parentExecutionId)}</td>
                <td>{compactId(entry.childExecutionId)}</td>
                <td>{entry.subtaskPreview || entry.resultSummaryPreview || '-'}</td>
                <td>{entry.failureReason || rejectionReason || '-'}</td>
                <td>
                  <div className={styles.rowActions}>
                    <Button
                      type="button"
                      className={styles.iconButton}
                      aria-label={`Отменить фоновый запуск ${entry.handleId}`}
                      title="Отменить фоновый запуск"
                      onClick={() => onCancel(entry.handleId)}
                      disabled={!isRunning || busy}
                    >
                      <XCircle size={15} />
                    </Button>
                    <Button
                      type="button"
                      className={styles.iconButton}
                      aria-label={`Прервать дочерний запуск ${entry.handleId}`}
                      title="Прервать дочерний запуск"
                      onClick={() => onInterrupt(entry.handleId)}
                      disabled={!isRunning || busy}
                    >
                      <ShieldAlert size={15} />
                    </Button>
                  </div>
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
      {loading ? <div className={styles.emptyState}>Загрузка фоновых запусков...</div> : null}
      {!loading && !asyncDelegations.length ? (
        <div className={styles.emptyState}>
          <Activity size={18} />
          <span>Фоновых дочерних запусков нет</span>
        </div>
      ) : null}
    </div>
  </section>
);

export const RuntimeProcessesTable: React.FC<{
  runtimeProcesses: AgentRuntimeProcessEntry[];
  loading: boolean;
  busy: boolean;
  onRefresh: () => void;
}> = ({
  runtimeProcesses,
  loading,
  busy,
  onRefresh,
}) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Живые процессы среды выполнения</h2>
      <Button className={styles.iconButton} type="button" aria-label="Обновить живые процессы среды выполнения" onClick={onRefresh} disabled={busy}>
        <RefreshCw size={16} />
      </Button>
    </div>
    <div className={styles.tableWrap}>
      <table className={styles.table} data-agent-testing-table="true">
        <thead>
          <tr>
            <th>Процесс</th>
            <th>Обновлён</th>
            <th>Статус</th>
            <th>Редакция</th>
            <th>Цель</th>
            <th>Родитель</th>
            <th>Дочерний запуск</th>
            <th>Вывод</th>
            <th>Связи</th>
          </tr>
        </thead>
        <tbody>
          {runtimeProcesses.map((entry) => (
            <tr key={entry.processId}>
              <td><strong>{compactId(entry.processId)}</strong></td>
              <td>{formatTime(entry.updatedAt || entry.createdAt)}</td>
              <td>
                <span className={`${styles.statusPill} ${asyncDelegationStatusClass(entry.status)}`}>{statusLabel(entry.status)}</span>
              </td>
              <td>{entry.redacted ? 'Секреты скрыты' : '-'}</td>
              <td>{entry.target || '-'}</td>
              <td>{compactId(entry.parentExecutionId)}</td>
              <td>{compactId(entry.childExecutionId)}</td>
              <td><pre>{entry.outputPreview || '-'}</pre></td>
              <td>
                <div className={styles.linkList}>
                  {Object.entries(entry.links || {}).map(([name, value]) => (
                    <span key={`${entry.processId}-${name}`}>{runtimeLinkLabel(name)}: {compactId(String(value))}</span>
                  ))}
                  {!Object.keys(entry.links || {}).length ? '-' : null}
                </div>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      {loading ? <div className={styles.emptyState}>Загрузка живых процессов...</div> : null}
      {!loading && !runtimeProcesses.length ? (
        <div className={styles.emptyState}>
          <Activity size={18} />
          <span>Живых процессов среды выполнения нет</span>
        </div>
      ) : null}
    </div>
  </section>
);
