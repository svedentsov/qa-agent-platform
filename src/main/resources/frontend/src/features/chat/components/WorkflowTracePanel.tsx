import React, { FC, useMemo, useState } from 'react';
import { Activity, ChevronDown, ChevronRight, Code2, GitBranch, RefreshCw } from 'lucide-react';
import { WorkflowTraceEvent } from '../../../types';
import styles from './WorkflowTracePanel.module.css';

interface WorkflowTracePanelProps {
  trace?: WorkflowTraceEvent[];
}

type TraceMap = Record<string, any>;

const asArray = (value: unknown): TraceMap[] => Array.isArray(value)
  ? (value.filter(item => item && typeof item === 'object') as TraceMap[])
  : [];

const statusLabel = (status?: string): string => {
  switch (status) {
    case 'COMPLETED':
      return 'Завершено';
    case 'FAILED':
      return 'Ошибка';
    case 'PENDING_APPROVAL':
      return 'Ожидает подтверждения';
    case 'CANCELLED':
      return 'Отменено';
    case 'RUNNING':
      return 'Выполняется';
    default:
      return status || 'Трассировка';
  }
};

const actionLabel = (action?: string): string => {
  switch (action) {
    case 'RETRY':
      return 'Повтор';
    case 'REPLAN':
      return 'Перепланирование';
    case 'REPLAN_APPLIED':
      return 'План заменен';
    case 'REPLAN_FAILED':
      return 'Перепланирование не выполнено';
    case 'REPLAN_REJECTED':
      return 'План отклонен';
    case 'STOP':
      return 'Остановка';
    default:
      return action || 'Событие';
  }
};

export const WorkflowTracePanel: FC<WorkflowTracePanelProps> = ({ trace }) => {
  const [isOpen, setIsOpen] = useState(false);
  const latest = trace?.[trace.length - 1];

  const details = latest?.details ?? {};
  const plan = useMemo(() => asArray(details.plan), [details.plan]);
  const steps = useMemo(() => asArray(details.steps), [details.steps]);
  const recovery = useMemo(() => asArray(details.workflowRecoveryTrace), [details.workflowRecoveryTrace]);
  const rawTrace = useMemo(() => JSON.stringify(latest, null, 2), [latest]);

  if (!trace || trace.length === 0) {
    return null;
  }

  return (
    <div className={styles.traceContainer}>
      <button className={styles.summary} type="button" onClick={() => setIsOpen(!isOpen)}>
        <div className={styles.summaryLeft}>
          {isOpen ? <ChevronDown size={16} /> : <ChevronRight size={16} />}
          <Activity size={16} />
          <span className={styles.summaryTitle}>Агентская трассировка</span>
        </div>
        <div className={styles.summaryMeta}>
          <span className={styles.statusBadge}>{statusLabel(details.status)}</span>
          {steps.length > 0 && <span className={styles.countBadge}>{steps.length} шагов</span>}
        </div>
      </button>

      {isOpen && (
        <div className={styles.content}>
          {plan.length > 0 && (
            <div className={styles.section}>
              <div className={styles.sectionTitle}>
                <GitBranch size={14} />
                <span>План</span>
              </div>
              <div className={styles.itemList}>
                {plan.map((item, index) => (
                  <div className={styles.traceItem} key={`${item.stepId || item.agentName || index}`}>
                    <span className={styles.itemIndex}>{index + 1}</span>
                    <span className={styles.itemMain}>{item.agentName || item.stepId || 'агент'}</span>
                    {Array.isArray(item.dependencies) && item.dependencies.length > 0 && (
                      <span className={styles.itemMeta}>после {item.dependencies.join(', ')}</span>
                    )}
                  </div>
                ))}
              </div>
            </div>
          )}

          {steps.length > 0 && (
            <div className={styles.section}>
              <div className={styles.sectionTitle}>
                <Activity size={14} />
                <span>Шаги</span>
              </div>
              <div className={styles.itemList}>
                {steps.map((item, index) => (
                  <div className={styles.traceItem} key={`${item.agentName || index}-${item.status || 'step'}`}>
                    <span className={styles.statusDot} data-status={item.status || 'UNKNOWN'} />
                    <span className={styles.itemMain}>{item.agentName || 'агент'}</span>
                    <span className={styles.itemMeta}>{item.summary || item.status}</span>
                  </div>
                ))}
              </div>
            </div>
          )}

          {recovery.length > 0 && (
            <div className={styles.section}>
              <div className={styles.sectionTitle}>
                <RefreshCw size={14} />
                <span>Восстановление</span>
              </div>
              <div className={styles.itemList}>
                {recovery.map((item, index) => {
                  const report = item.report && typeof item.report === 'object' ? item.report as TraceMap : {};
                  return (
                    <div className={styles.traceItem} key={`${item.action || 'recovery'}-${index}`}>
                      <span className={styles.itemMain}>{actionLabel(item.action)}</span>
                      <span className={styles.itemMeta}>{report.message || report.failureType || item.details?.reason}</span>
                    </div>
                  );
                })}
              </div>
            </div>
          )}

          <details className={styles.debugDetails}>
            <summary className={styles.debugSummary}>
              <Code2 size={14} />
              <span>JSON</span>
            </summary>
            <pre className={styles.debugJson}>{rawTrace}</pre>
          </details>
        </div>
      )}
    </div>
  );
};
