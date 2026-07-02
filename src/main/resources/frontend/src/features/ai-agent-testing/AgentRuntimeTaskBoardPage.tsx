import React, { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../../api';
import { useRouter } from '../../hooks/useRouter';
import type {
  AgentAsyncDelegationEntry,
  AgentRuntimeProcessEntry,
  AgentRuntimeTask,
} from '../../types';
import styles from './AgentRuntimeTaskBoardPage.module.css';
import {
  AccessDeniedPanel,
  AsyncDelegationsTable,
  RuntimeProcessesTable,
  TaskBoardHeader,
  TaskBoardMetrics,
  TaskBoardToolbar,
  TaskCreationPanel,
  TaskTable,
  TaskWorkerPanel,
} from './components/TaskBoardPanels';
import {
  ASYNC_DELEGATION_QUERY_KEY,
  BOARD_QUERY_KEY,
  RUNTIME_PROCESS_QUERY_KEY,
  commandPayload,
  compactId,
  isAccessDeniedError,
  localizedErrorMessage,
  scopedSessionParams,
  taskActionLabel,
  useTaskBoardSnapshot,
  type TaskAction,
} from './components/taskBoardState';

export const AgentRuntimeTaskBoardPage: React.FC = () => {
  const { navigate, search } = useRouter();
  const queryClient = useQueryClient();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const initialBoardId = useMemo(() => searchParams.get('boardId') || '', [searchParams]);
  const runtimeSessionId = useMemo(() => searchParams.get('sessionId') || '', [searchParams]);
  const runtimeScope = useMemo(() => scopedSessionParams(runtimeSessionId), [runtimeSessionId]);
  const [selectedBoardId, setSelectedBoardId] = useState(initialBoardId);
  const [boardName, setBoardName] = useState('Доска задач паритета с Hermes');
  const [taskPrompt, setTaskPrompt] = useState('Кратко опиши поведение сохраняемой доски задач одним предложением.');
  const [assignedAgent, setAssignedAgent] = useState('root-cause-analyzer');
  const [workerId, setWorkerId] = useState('исполнитель-интерфейса');
  const [leaseTtlSeconds, setLeaseTtlSeconds] = useState(60);

  const boardsQuery = useQuery({
    queryKey: [...BOARD_QUERY_KEY, runtimeSessionId || 'global'],
    queryFn: () => api.listAgentRuntimeTaskBoards({ limit: 50, ...(runtimeScope || {}) }),
  });

  const asyncDelegationsQuery = useQuery<AgentAsyncDelegationEntry[]>({
    queryKey: [...ASYNC_DELEGATION_QUERY_KEY, runtimeSessionId || 'global'],
    queryFn: () => api.listAgentAsyncDelegations(runtimeScope),
    refetchInterval: (query) => {
      const hasRunningDelegations = query.state.data?.some((entry) => entry.status === 'RUNNING');
      return hasRunningDelegations ? 3000 : false;
    },
  });

  const runtimeProcessesQuery = useQuery<AgentRuntimeProcessEntry[]>({
    queryKey: [...RUNTIME_PROCESS_QUERY_KEY, runtimeSessionId || 'global'],
    queryFn: () => api.listAgentRuntimeProcesses(runtimeScope),
    refetchInterval: (query) => {
      const hasRunningProcesses = query.state.data?.some((entry) => entry.status === 'RUNNING');
      return hasRunningProcesses ? 3000 : false;
    },
  });

  const snapshotQuery = useTaskBoardSnapshot(selectedBoardId, runtimeSessionId);
  const snapshot = snapshotQuery.data;
  const accessDenied = Boolean(snapshotQuery.error && isAccessDeniedError(snapshotQuery.error));
  const accessDeniedMessage = accessDenied
    ? localizedErrorMessage(snapshotQuery.error, 'Доска задач находится вне текущего изоляционного контура агентского режима.')
    : '';

  useEffect(() => {
    if (!selectedBoardId && boardsQuery.data?.length) {
      setSelectedBoardId(boardsQuery.data[0].id);
    }
  }, [boardsQuery.data, selectedBoardId]);

  const invalidateBoard = (boardId = selectedBoardId) => {
    void queryClient.invalidateQueries({ queryKey: BOARD_QUERY_KEY });
    if (boardId) {
      void queryClient.invalidateQueries({ queryKey: ['agent-runtime', 'task-board', boardId] });
    }
  };

  const invalidateAsyncDelegations = () => {
    void queryClient.invalidateQueries({ queryKey: ASYNC_DELEGATION_QUERY_KEY });
  };

  const invalidateRuntimeProcesses = () => {
    void queryClient.invalidateQueries({ queryKey: RUNTIME_PROCESS_QUERY_KEY });
  };

  const createBoardMutation = useMutation({
    mutationFn: () => api.createAgentRuntimeTaskBoard({
      name: boardName.trim() || 'Доска задач агентского режима',
      sessionId: runtimeSessionId || null,
    }),
    onSuccess: (board) => {
      toast.success('Доска задач создана');
      setSelectedBoardId(board.id);
      invalidateBoard(board.id);
    },
    onError: (error) => toast.error(localizedErrorMessage(error, 'Не удалось создать доску задач')),
  });

  const enqueueTaskMutation = useMutation({
    mutationFn: () => api.enqueueAgentRuntimeTask(selectedBoardId, {
      assignedAgent: assignedAgent.trim() || null,
      capabilityProfile: 'AGENT',
      input: {
        query: taskPrompt.trim() || 'Выполни сохраняемую задачу',
        source: 'ui-доски-задач-агентского-режима',
      },
      traceId: `ui-task-board-${Date.now()}`,
    }, runtimeScope),
    onSuccess: () => {
      toast.success('Задача поставлена в очередь');
      invalidateBoard();
    },
    onError: (error) => toast.error(localizedErrorMessage(error, 'Не удалось поставить задачу в очередь')),
  });

  const claimMutation = useMutation({
    mutationFn: () => api.claimNextAgentRuntimeTask(selectedBoardId, commandPayload(workerId, leaseTtlSeconds), runtimeScope),
    onSuccess: (claim) => {
      toast.success(`Задача ${compactId(claim.task.id)} зарезервирована`);
      invalidateBoard();
    },
    onError: (error) => toast.error(localizedErrorMessage(error, 'Нет задач в очереди для резервирования')),
  });

  const runNextMutation = useMutation({
    mutationFn: () => api.runNextAgentRuntimeTask(selectedBoardId, commandPayload(workerId, leaseTtlSeconds), runtimeScope),
    onSuccess: () => {
      toast.success('Запуск диспетчера завершен');
      invalidateBoard();
    },
    onError: (error) => toast.error(localizedErrorMessage(error, 'Запуск диспетчера завершился ошибкой')),
  });

  const reclaimMutation = useMutation({
    mutationFn: () => api.reclaimAgentRuntimeTaskLeases(selectedBoardId, runtimeScope),
    onSuccess: () => {
      toast.success('Просроченные аренды возвращены');
      invalidateBoard();
    },
    onError: (error) => toast.error(localizedErrorMessage(error, 'Не удалось вернуть просроченные аренды')),
  });

  const taskActionMutation = useMutation({
    mutationFn: async ({ task, action }: { task: AgentRuntimeTask; action: TaskAction }) => {
      const command = commandPayload(workerId, leaseTtlSeconds);
      if (action === 'heartbeat') return api.heartbeatAgentRuntimeTask(task.id, command, runtimeScope);
      if (action === 'running') return api.markAgentRuntimeTaskRunning(task.id, command, runtimeScope);
      if (action === 'complete') {
        return api.completeAgentRuntimeTask(task.id, {
          ...command,
          result: { message: 'Завершено через UI доски задач', immutable: true },
        }, runtimeScope);
      }
      return api.failAgentRuntimeTask(task.id, {
        ...command,
        reason: 'Ошибка отмечена через UI доски задач',
        result: { message: 'Ошибка отмечена через UI доски задач', immutable: true },
      }, runtimeScope);
    },
    onSuccess: (_, variables) => {
      toast.success(`Действие задачи принято: ${taskActionLabel(variables.action)}`);
      invalidateBoard();
    },
    onError: (error) => toast.error(localizedErrorMessage(error, 'Не удалось выполнить действие с задачей')),
  });

  const cancelAsyncDelegationMutation = useMutation({
    mutationFn: (handleId: string) => api.cancelAgentAsyncDelegation(handleId, {
      actor: 'ui',
      reason: 'Фоновый дочерний запуск отменен через UI доски задач.',
    }),
    onSuccess: (entry) => {
      toast.success(`Фоновый запуск ${compactId(entry.handleId)} отменен`);
      invalidateAsyncDelegations();
    },
    onError: (error) => toast.error(localizedErrorMessage(error, 'Не удалось отменить фоновый запуск')),
  });

  const interruptAsyncDelegationMutation = useMutation({
    mutationFn: (handleId: string) => api.interruptAgentAsyncDelegation(handleId, {
      actor: 'ui',
      reason: 'Фоновый дочерний запуск прерван через UI доски задач.',
    }),
    onSuccess: (entry) => {
      toast.success(`Фоновый запуск ${compactId(entry.handleId)} прерван`);
      invalidateAsyncDelegations();
    },
    onError: (error) => toast.error(localizedErrorMessage(error, 'Не удалось прервать фоновый запуск')),
  });

  const interruptAllAsyncDelegationsMutation = useMutation({
    mutationFn: () => api.interruptAllAgentAsyncDelegations(runtimeScope, {
      actor: 'ui',
      reason: 'Активные фоновые дочерние запуски прерваны через UI доски задач.',
    }),
    onSuccess: (entries) => {
      toast.success(`Прервано фоновых запусков: ${entries.length}`);
      invalidateAsyncDelegations();
    },
    onError: (error) => toast.error(localizedErrorMessage(error, 'Не удалось прервать фоновые запуски')),
  });

  const taskRows = accessDenied ? [] : snapshot?.tasks || [];
  const leases = accessDenied ? [] : snapshot?.leases || [];
  const asyncDelegations = asyncDelegationsQuery.data || [];
  const runtimeProcesses = runtimeProcessesQuery.data || [];
  const hasRunningAsyncDelegations = asyncDelegations.some((entry) => entry.status === 'RUNNING');
  const busy = createBoardMutation.isPending
    || enqueueTaskMutation.isPending
    || claimMutation.isPending
    || runNextMutation.isPending
    || reclaimMutation.isPending
    || taskActionMutation.isPending
    || cancelAsyncDelegationMutation.isPending
    || interruptAsyncDelegationMutation.isPending
    || interruptAllAsyncDelegationsMutation.isPending;

  const counts = snapshot?.counts || {};
  const totalTasks = taskRows.length;
  const activeLeases = leases.filter((lease) => new Date(lease.expiresAt).getTime() > Date.now()).length;

  return (
    <main className={styles.page}>
      <div className={styles.content}>
        <TaskBoardHeader
          selectedBoardId={selectedBoardId}
          generatedAt={snapshot?.generatedAt}
          busy={busy}
          onBackToTesting={() => navigate('/ai-agent-testing')}
          onBackToChat={() => navigate('/chat')}
          onRefresh={() => invalidateBoard()}
        />

        <TaskBoardToolbar
          selectedBoardId={selectedBoardId}
          boards={boardsQuery.data || []}
          boardName={boardName}
          busy={busy}
          onSelectedBoardChange={setSelectedBoardId}
          onBoardNameChange={setBoardName}
          onCreateBoard={() => createBoardMutation.mutate()}
        />

        {accessDenied ? <AccessDeniedPanel message={accessDeniedMessage} /> : null}

        <TaskBoardMetrics
          counts={counts}
          totalTasks={totalTasks}
          activeLeases={activeLeases}
        />

        <section className={styles.splitLayout}>
          <TaskCreationPanel
            selectedBoardId={selectedBoardId}
            taskPrompt={taskPrompt}
            assignedAgent={assignedAgent}
            busy={busy}
            onTaskPromptChange={setTaskPrompt}
            onAssignedAgentChange={setAssignedAgent}
            onEnqueueTask={() => enqueueTaskMutation.mutate()}
          />

          <TaskWorkerPanel
            selectedBoardId={selectedBoardId}
            workerId={workerId}
            leaseTtlSeconds={leaseTtlSeconds}
            busy={busy}
            onWorkerIdChange={setWorkerId}
            onLeaseTtlSecondsChange={setLeaseTtlSeconds}
            onClaim={() => claimMutation.mutate()}
            onReclaim={() => reclaimMutation.mutate()}
            onRunNext={() => runNextMutation.mutate()}
          />
        </section>

        <TaskTable
          taskRows={taskRows}
          leases={leases}
          loading={snapshotQuery.isLoading}
          busy={busy}
          onRefresh={() => invalidateBoard()}
          onTaskAction={(task, action) => taskActionMutation.mutate({ task, action })}
        />

        <AsyncDelegationsTable
          asyncDelegations={asyncDelegations}
          loading={asyncDelegationsQuery.isLoading}
          busy={busy}
          hasRunningAsyncDelegations={hasRunningAsyncDelegations}
          onRefresh={invalidateAsyncDelegations}
          onCancel={(handleId) => cancelAsyncDelegationMutation.mutate(handleId)}
          onInterrupt={(handleId) => interruptAsyncDelegationMutation.mutate(handleId)}
          onInterruptAll={() => interruptAllAsyncDelegationsMutation.mutate()}
        />

        <RuntimeProcessesTable
          runtimeProcesses={runtimeProcesses}
          loading={runtimeProcessesQuery.isLoading}
          busy={busy}
          onRefresh={invalidateRuntimeProcesses}
        />
      </div>
    </main>
  );
};

export default AgentRuntimeTaskBoardPage;
