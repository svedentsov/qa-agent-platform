import React from 'react';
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
  onBackToTesting: () => void;
  onBackToChat: () => void;
  onRefresh: () => void;
}> = ({
  selectedBoardId,
  generatedAt,
  busy,
  onBackToTesting,
  onBackToChat,
  onRefresh,
}) => (
  <header className={styles.header}>
    <div>
      <nav className={styles.breadcrumbs} aria-label="Навигация">
        <button type="button" onClick={onBackToTesting}>Тестирование ИИ-агентов</button>
        <span>/</span>
        <span aria-current="page">Доска задач агентского режима</span>
      </nav>
      <h1>Сохраняемая доска задач</h1>
      <div className={styles.headerMeta}>
        <span>{selectedBoardId ? compactId(selectedBoardId) : 'Доска не выбрана'}</span>
        <span>{generatedAt ? `обновлено ${formatTime(generatedAt)}` : 'снимок ожидается'}</span>
      </div>
    </div>
    <div className={styles.headerActions}>
      <button className={styles.secondaryButton} type="button" onClick={onBackToChat}>
        <ArrowLeft size={16} />
        Чат
      </button>
      <button className={styles.iconButton} type="button" aria-label="Обновить доску задач" onClick={onRefresh} disabled={busy}>
        <RefreshCw size={16} />
      </button>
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
  <section className={styles.toolbar}>
    <label>
      <span>Доска</span>
      <select
        value={selectedBoardId}
        onChange={(event) => onSelectedBoardChange(event.target.value)}
        aria-label="Выбрать доску задач"
      >
        <option value="">Выберите доску</option>
        {boards.map((board) => (
          <option key={board.id} value={board.id}>{board.name} - {compactId(board.id)}</option>
        ))}
      </select>
    </label>
    <label>
      <span>Название</span>
      <input aria-label="Название доски" value={boardName} onChange={(event) => onBoardNameChange(event.target.value)} />
    </label>
    <button className={styles.primaryButton} type="button" onClick={onCreateBoard} disabled={busy}>
      <Plus size={16} />
      Создать
    </button>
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
    <label>
      <span>Промпт задачи</span>
      <textarea aria-label="Промпт задачи" value={taskPrompt} onChange={(event) => onTaskPromptChange(event.target.value)} rows={4} />
    </label>
    <label>
      <span>Назначенный агент</span>
      <input aria-label="Назначенный агент" value={assignedAgent} onChange={(event) => onAssignedAgentChange(event.target.value)} />
    </label>
    <button className={styles.primaryButton} type="submit" disabled={!selectedBoardId || busy}>
      <ListPlus size={16} />
      Поставить задачу
    </button>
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
    <label>
      <span>ID исполнителя</span>
      <input aria-label="ID исполнителя" value={workerId} onChange={(event) => onWorkerIdChange(event.target.value)} />
    </label>
    <label>
      <span>Срок аренды, сек.</span>
      <input
        aria-label="Срок аренды, сек."
        type="number"
        min={1}
        max={86400}
        value={leaseTtlSeconds}
        onChange={(event) => onLeaseTtlSecondsChange(Math.max(1, Number(event.target.value) || 1))}
      />
    </label>
    <div className={styles.actionRow}>
      <button className={styles.secondaryButton} type="button" onClick={onClaim} disabled={!selectedBoardId || busy}>
        <UserCheck size={16} />
        Забрать следующую
      </button>
      <button className={styles.secondaryButton} type="button" onClick={onReclaim} disabled={!selectedBoardId || busy}>
        <RotateCcw size={16} />
        Вернуть просроченные
      </button>
    </div>
    <button className={styles.secondaryButton} type="button" onClick={onRunNext} disabled={!selectedBoardId || busy}>
      <PlayCircle size={16} />
      Запустить диспетчер
    </button>
  </section>
);
