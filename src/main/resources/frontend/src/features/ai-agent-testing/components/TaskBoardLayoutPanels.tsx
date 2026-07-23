import React from 'react';
import { Button, Field, Input, Select, Textarea } from '@fluentui/react-components';
import {
  Activity,
  ArrowLeft,
  ListPlus,
  PlayCircle,
  Plus,
  RefreshCw,
  RotateCcw,
  ShieldAlert,
  UserCheck,
} from 'lucide-react';
import type {
  AgentRuntimeTaskStatus,
  AgentTaskBoard,
} from '../../../types';
import styles from '../AgentRuntimeTaskBoardPage.module.css';
import {
  compactId,
  formatTime,
  statusLabel,
  statusOrder,
} from './taskBoardState';

export const TaskBoardHeader: React.FC<{
  selectedBoardId: string;
  generatedAt?: string | null;
  busy: boolean;
  onBackToChat: () => void;
  onRefresh: () => void;
}> = ({
  selectedBoardId,
  generatedAt,
  busy,
  onBackToChat,
  onRefresh,
}) => (
  <header className={styles.header} data-agent-testing-header="true">
    <div>
      <h1>Сохраняемая доска задач</h1>
      <div className={styles.headerMeta}>
        <span>{selectedBoardId ? compactId(selectedBoardId) : 'Доска не выбрана'}</span>
        <span>{generatedAt ? `обновлено ${formatTime(generatedAt)}` : 'снимок ожидается'}</span>
      </div>
    </div>
    <div className={styles.headerActions}>
      <Button className={styles.secondaryButton} type="button" onClick={onBackToChat}>
        <ArrowLeft size={16} />
        Чат
      </Button>
      <Button className={styles.iconButton} type="button" aria-label="Обновить доску задач" onClick={onRefresh} disabled={busy}>
        <RefreshCw size={16} />
      </Button>
    </div>
  </header>
);

export const TaskBoardToolbar: React.FC<{
  selectedBoardId: string;
  boards: AgentTaskBoard[];
  boardName: string;
  busy: boolean;
  onSelectedBoardChange: (boardId: string) => void;
  onBoardNameChange: (name: string) => void;
  onCreateBoard: () => void;
}> = ({
  selectedBoardId,
  boards,
  boardName,
  busy,
  onSelectedBoardChange,
  onBoardNameChange,
  onCreateBoard,
}) => (
  <section className={styles.toolbar} data-agent-testing-filter="true">
    <Field label="Доска" data-agent-testing-filter-control="true">
      <Select
        value={selectedBoardId}
        onChange={(event) => onSelectedBoardChange(event.target.value)}
        aria-label="Выбрать доску задач"
      >
        <option value="">Выберите доску</option>
        {boards.map((board) => (
          <option key={board.id} value={board.id}>{board.name} - {compactId(board.id)}</option>
        ))}
      </Select>
    </Field>
    <Field label="Название">
      <Input aria-label="Название доски" value={boardName} onChange={(event) => onBoardNameChange(event.target.value)} />
    </Field>
    <Button className={styles.primaryButton} type="button" onClick={onCreateBoard} disabled={busy}>
      <Plus size={16} />
      Создать
    </Button>
  </section>
);

export const AccessDeniedPanel: React.FC<{
  message: string;
}> = ({ message }) => (
  <section className={`${styles.panel} ${styles.accessDeniedPanel}`} role="alert" aria-label="Доступ к доске задач запрещен">
    <div className={styles.panelHeader}>
      <h2>Доступ к доске задач запрещен</h2>
      <ShieldAlert size={18} />
    </div>
    <p>{message}</p>
  </section>
);

export const TaskBoardMetrics: React.FC<{
  counts: Partial<Record<AgentRuntimeTaskStatus, number>>;
  totalTasks: number;
  activeLeases: number;
}> = ({ counts, totalTasks, activeLeases }) => (
  <section className={styles.metricsGrid} aria-label="Счетчики доски задач">
    {statusOrder.map((status) => (
      <div key={status} className={styles.metric}>
        <span>{statusLabel(status)}</span>
        <strong>{counts[status] || 0}</strong>
      </div>
    ))}
    <div className={styles.metric}>
      <span>Всего</span>
      <strong>{totalTasks}</strong>
    </div>
    <div className={styles.metric}>
      <span>Аренды</span>
      <strong>{activeLeases}</strong>
    </div>
  </section>
);

export const TaskCreationPanel: React.FC<{
  selectedBoardId: string;
  taskPrompt: string;
  assignedAgent: string;
  busy: boolean;
  onTaskPromptChange: (value: string) => void;
  onAssignedAgentChange: (value: string) => void;
  onEnqueueTask: () => void;
}> = ({
  selectedBoardId,
  taskPrompt,
  assignedAgent,
  busy,
  onTaskPromptChange,
  onAssignedAgentChange,
  onEnqueueTask,
}) => (
  <form className={styles.panel} onSubmit={(event) => {
    event.preventDefault();
    if (selectedBoardId) onEnqueueTask();
  }}>
    <div className={styles.panelHeader}>
      <h2>Очередь</h2>
      <ListPlus size={18} />
    </div>
    <Field label="Промпт задачи">
      <Textarea aria-label="Промпт задачи" value={taskPrompt} onChange={(event) => onTaskPromptChange(event.target.value)} rows={4} />
    </Field>
    <Field label="Назначенный агент">
      <Input aria-label="Назначенный агент" value={assignedAgent} onChange={(event) => onAssignedAgentChange(event.target.value)} />
    </Field>
    <Button className={styles.primaryButton} type="submit" disabled={!selectedBoardId || busy}>
      <ListPlus size={16} />
      Поставить задачу
    </Button>
  </form>
);

export const TaskWorkerPanel: React.FC<{
  selectedBoardId: string;
  workerId: string;
  leaseTtlSeconds: number;
  busy: boolean;
  onWorkerIdChange: (value: string) => void;
  onLeaseTtlSecondsChange: (value: number) => void;
  onClaim: () => void;
  onReclaim: () => void;
  onRunNext: () => void;
}> = ({
  selectedBoardId,
  workerId,
  leaseTtlSeconds,
  busy,
  onWorkerIdChange,
  onLeaseTtlSecondsChange,
  onClaim,
  onReclaim,
  onRunNext,
}) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <h2>Исполнитель</h2>
      <Activity size={18} />
    </div>
    <Field label="ID исполнителя">
      <Input aria-label="ID исполнителя" value={workerId} onChange={(event) => onWorkerIdChange(event.target.value)} />
    </Field>
    <Field label="Срок аренды, сек.">
      <Input
        aria-label="Срок аренды, сек."
        type="number"
        min={1}
        max={86400}
        value={String(leaseTtlSeconds)}
        onChange={(event) => onLeaseTtlSecondsChange(Math.max(1, Number(event.target.value) || 1))}
      />
    </Field>
    <div className={styles.actionRow}>
      <Button className={styles.secondaryButton} type="button" onClick={onClaim} disabled={!selectedBoardId || busy}>
        <UserCheck size={16} />
        Забрать следующую
      </Button>
      <Button className={styles.secondaryButton} type="button" onClick={onReclaim} disabled={!selectedBoardId || busy}>
        <RotateCcw size={16} />
        Вернуть просроченные
      </Button>
    </div>
    <Button className={styles.secondaryButton} type="button" onClick={onRunNext} disabled={!selectedBoardId || busy}>
      <PlayCircle size={16} />
      Запустить диспетчер
    </Button>
  </section>
);
