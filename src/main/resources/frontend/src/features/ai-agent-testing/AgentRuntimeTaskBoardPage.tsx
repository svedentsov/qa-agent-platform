import React, { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button, Field, Select } from '@fluentui/react-components';
import { Copy } from 'lucide-react';
import toast from 'react-hot-toast';
import { api } from '../../api';
import { useRouter } from '../../hooks/useRouter';
import type {
  AgentAsyncDelegationEntry,
  AgentRuntimeDiagnosticsResponse,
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

const RUNTIME_MODE_OPTIONS = [
  { value: '', label: 'Эффективный режим' },
  { value: 'AGENT_DEFAULT', label: 'Режим агента' },
  { value: 'CHAT_READONLY', label: 'Чат только для чтения' },
  { value: 'ARCHITECT_PLAN', label: 'Архитектурный план' },
] as const;

type JsonRecord = Record<string, unknown>;

interface RuntimePolicySummary {
  capability: string;
  denied: string;
  approval: string;
  mutation: string;
}

const isRecord = (value: unknown): value is JsonRecord => (
  typeof value === 'object' && value !== null && !Array.isArray(value)
);

const asRecord = (value: unknown): JsonRecord => (isRecord(value) ? value : {});

const asStringArray = (value: unknown): string[] => (
  Array.isArray(value)
    ? value.map((item) => String(item)).filter(Boolean)
    : []
);

const asOptionalBoolean = (value: unknown): boolean | null => (
  typeof value === 'boolean' ? value : null
);

const yesNo = (value: unknown) => (asOptionalBoolean(value) === true ? 'да' : 'нет');

const buildRuntimePolicySummary = (diagnostics?: AgentRuntimeDiagnosticsResponse): RuntimePolicySummary => {
  const runtimeModeSpec = asRecord(diagnostics?.catalog?.runtimeMode);
  const persona = asRecord(runtimeModeSpec.persona);
  const decisions = asRecord(runtimeModeSpec.decisions);
  const capabilities = asRecord(runtimeModeSpec.capabilities);
  const approval = asRecord(runtimeModeSpec.approval);
  const mutations = asRecord(runtimeModeSpec.mutations);
  const denied: string[] = [];
  const deniedDecisionTypes = asStringArray(decisions.deniedDecisionTypes);
  const deniedNames = asStringArray(capabilities.deniedNames);
  const deniedTags = asStringArray(capabilities.deniedTags);
  const allowedTypes = asStringArray(capabilities.allowedTypes);

  if (deniedDecisionTypes.length) denied.push(`Запрещенные решения: ${deniedDecisionTypes.join(', ')}`);
  if (deniedNames.length) denied.push(`Запрещенные действия: ${deniedNames.join(', ')}`);
  if (deniedTags.length) denied.push(`Запрещенные теги: ${deniedTags.join(', ')}`);
  if (asOptionalBoolean(persona.readOnlyByDefault) === true || asOptionalBoolean(capabilities.allowWriteScopes) === false) {
    denied.push('Прямые записи отключены режимом');
  }
  if (asOptionalBoolean(capabilities.allowExternalIntegrations) === false) {
    denied.push('Внешние интеграции отключены режимом');
  }
  if (asOptionalBoolean(capabilities.allowPipelines) === false) {
    denied.push('Действия пайплайнов скрыты режимом');
  }
  if (asOptionalBoolean(capabilities.allowCustomAgents) === false) {
    denied.push('Пользовательские агенты скрыты режимом');
  }

  const approvalGates = [
    asOptionalBoolean(approval.requireApprovalForAnySideEffect) === true ? 'любой побочный эффект' : null,
    asOptionalBoolean(approval.requireApprovalForExternalIntegration) === true ? 'внешнюю интеграцию' : null,
    asOptionalBoolean(approval.requireApprovalForWriteScope) === true ? 'область записи' : null,
    asOptionalBoolean(approval.requireApprovalForHighRisk) === true ? 'высокий риск' : null,
  ].filter((gate): gate is string => Boolean(gate));

  return {
    capability: allowedTypes.length
      ? `Разрешенные типы действий: ${allowedTypes.join(', ')}`
      : 'Разрешенные типы действий берутся из эффективного режима',
    denied: denied.length ? denied.join('; ') : 'Для текущего режима нет запрещенных действий',
    approval: approvalGates.length ? `Требуется подтверждение: ${approvalGates.join(', ')}` : 'Подтверждение не требуется',
    mutation: [
      `Предложения для памяти: ${yesNo(mutations.allowMemoryProposals)}`,
      `Предложения обновления скилов: ${yesNo(mutations.allowSkillUpdateProposals)}`,
      `Прямая запись в память: ${yesNo(mutations.allowDirectMemoryMutation)}`,
      `Прямое изменение скилов: ${yesNo(mutations.allowDirectSkillMutation)}`,
    ].join('; '),
  };
};

export const AgentRuntimeTaskBoardPage: React.FC = () => {
  const { navigate, search } = useRouter();
  const queryClient = useQueryClient();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const initialBoardId = useMemo(() => searchParams.get('boardId') || '', [searchParams]);
  const runtimeSessionId = useMemo(() => searchParams.get('sessionId') || '', [searchParams]);
  const runtimeScope = useMemo(() => scopedSessionParams(runtimeSessionId), [runtimeSessionId]);
  const [selectedBoardId, setSelectedBoardId] = useState(initialBoardId);
  const [boardName, setBoardName] = useState('Доска задач агентского runtime');
  const [taskPrompt, setTaskPrompt] = useState('Кратко опиши поведение сохраняемой доски задач одним предложением.');
  const [assignedAgent, setAssignedAgent] = useState('root-cause-analyzer');
  const [workerId, setWorkerId] = useState('исполнитель-интерфейса');
  const [leaseTtlSeconds, setLeaseTtlSeconds] = useState(60);
  const [diagnosticsRuntimeModeId, setDiagnosticsRuntimeModeId] = useState('');

  const boardsQuery = useQuery({
    queryKey: [...BOARD_QUERY_KEY, runtimeSessionId || 'global'],
    queryFn: () => api.listAgentRuntimeTaskBoards({ limit: 50, ...(runtimeScope || {}) }),
    placeholderData: (previousData) => previousData,
  });

  const asyncDelegationsQuery = useQuery<AgentAsyncDelegationEntry[]>({
    queryKey: [...ASYNC_DELEGATION_QUERY_KEY, runtimeSessionId || 'global'],
    queryFn: () => api.listAgentAsyncDelegations(runtimeScope),
    placeholderData: (previousData) => previousData,
    refetchInterval: (query) => {
      const hasRunningDelegations = query.state.data?.some((entry) => entry.status === 'RUNNING');
      return hasRunningDelegations ? 3000 : false;
    },
  });

  const runtimeProcessesQuery = useQuery<AgentRuntimeProcessEntry[]>({
    queryKey: [...RUNTIME_PROCESS_QUERY_KEY, runtimeSessionId || 'global'],
    queryFn: () => api.listAgentRuntimeProcesses(runtimeScope),
    placeholderData: (previousData) => previousData,
    refetchInterval: (query) => {
      const hasRunningProcesses = query.state.data?.some((entry) => entry.status === 'RUNNING');
      return hasRunningProcesses ? 3000 : false;
    },
  });

  const runtimeDiagnosticsQuery = useQuery({
    queryKey: ['agent-runtime', 'diagnostics', runtimeSessionId || 'global', diagnosticsRuntimeModeId || 'effective'],
    queryFn: () => api.getAgentRuntimeDiagnostics({
      profile: 'AGENT',
      ...(runtimeScope || {}),
      ...(diagnosticsRuntimeModeId ? { runtimeModeId: diagnosticsRuntimeModeId } : {}),
    }),
    placeholderData: (previousData) => previousData,
  });

  const snapshotQuery = useTaskBoardSnapshot(selectedBoardId, runtimeSessionId);
  const snapshot = snapshotQuery.data;
  const runtimeMode = runtimeDiagnosticsQuery.data?.runtimeMode;
  const isolationModeId = runtimeDiagnosticsQuery.data?.isolation?.runtimeModeId;
  const runtimeModeId = runtimeMode?.runtimeModeId || isolationModeId || '...';
  const runtimeModeFingerprint = runtimeMode?.fingerprint
    || runtimeDiagnosticsQuery.data?.isolation?.runtimeModeFingerprint
    || '...';
  const runtimeModeSelectedBy = runtimeMode?.selectedBy
    || runtimeDiagnosticsQuery.data?.isolation?.runtimeModeSelectedBy
    || '...';
  const runtimeModeProfile = runtimeMode?.capabilityProfile
    || runtimeDiagnosticsQuery.data?.isolation?.capabilityProfile
    || 'AGENT';
  const runtimeDiagnosticsText = useMemo(() => [
    `Режим выполнения: ${runtimeModeId}`,
    `Отпечаток: ${runtimeModeFingerprint}`,
    `Выбран через: ${runtimeModeSelectedBy}`,
    `Профиль: ${runtimeModeProfile}`,
  ].join('\n'), [runtimeModeId, runtimeModeFingerprint, runtimeModeSelectedBy, runtimeModeProfile]);
  const policySummary = useMemo(
    () => buildRuntimePolicySummary(runtimeDiagnosticsQuery.data),
    [runtimeDiagnosticsQuery.data]
  );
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

  const copyRuntimeDiagnosticsFallback = () => {
    const fallback = document.createElement('textarea');
    fallback.value = runtimeDiagnosticsText;
    fallback.setAttribute('readonly', 'true');
    fallback.style.position = 'fixed';
    fallback.style.left = '-9999px';
    document.body.appendChild(fallback);
    fallback.select();
    const copied = document.execCommand('copy');
    document.body.removeChild(fallback);
    return copied;
  };

  const copyRuntimeDiagnostics = async () => {
    let copied = false;
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(runtimeDiagnosticsText);
        copied = true;
      } else {
        copied = copyRuntimeDiagnosticsFallback();
      }
    } catch {
      copied = copyRuntimeDiagnosticsFallback();
    }

    if (copied) {
      toast.success('Диагностика режима скопирована');
    } else {
      toast.error('Не удалось скопировать диагностику режима');
    }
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
  const busy = boardsQuery.isPlaceholderData
    || asyncDelegationsQuery.isPlaceholderData
    || runtimeProcessesQuery.isPlaceholderData
    || runtimeDiagnosticsQuery.isPlaceholderData
    || createBoardMutation.isPending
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
    <div className={styles.page} data-agent-testing-page="true">
      <div className={styles.content} data-agent-testing-content="true">
        <TaskBoardHeader
          selectedBoardId={selectedBoardId}
          generatedAt={snapshot?.generatedAt}
          busy={busy}
          onBackToChat={() => navigate('/chat')}
          onRefresh={() => invalidateBoard()}
        />

        <section className={styles.modePanel} aria-label="Диагностика режима выполнения">
          <div>
            <span>Режим выполнения</span>
            <strong>{runtimeModeId}</strong>
          </div>
          <div>
            <span>Отпечаток</span>
            <code>{runtimeModeFingerprint}</code>
            <Button
              type="button"
              className={styles.modeCopyButton}
              onClick={copyRuntimeDiagnostics}
              aria-label="Скопировать диагностику режима"
            >
              <Copy size={14} aria-hidden="true" />
              Копировать
            </Button>
          </div>
          <div>
            <span>Выбран через</span>
            <strong>{runtimeModeSelectedBy}</strong>
          </div>
          <div>
            <span>Профиль</span>
            <strong>{runtimeModeProfile}</strong>
          </div>
        </section>

        <section className={styles.policyPanel} aria-label="Политика режима выполнения">
          <div className={styles.policyControls}>
            <Field label="Режим диагностики" data-agent-testing-filter-control="true">
              <Select
                aria-label="Выбор режима диагностики"
                value={diagnosticsRuntimeModeId}
                onChange={(event) => setDiagnosticsRuntimeModeId(event.target.value)}
              >
                {RUNTIME_MODE_OPTIONS.map((option) => (
                  <option key={option.value || 'effective'} value={option.value}>{option.label}</option>
                ))}
              </Select>
            </Field>
            <div>
              <span>Отображаемое имя</span>
              <strong>{runtimeMode?.displayName || runtimeModeId}</strong>
            </div>
          </div>
          <div className={styles.policyGrid}>
            <div>
              <span>Разрешенная поверхность действий</span>
              <p>{policySummary.capability}</p>
            </div>
            <div>
              <span>Запрещено режимом</span>
              <p>{policySummary.denied}</p>
            </div>
            <div>
              <span>Правила подтверждения</span>
              <p>{policySummary.approval}</p>
            </div>
            <div>
              <span>Политика изменений</span>
              <p>{policySummary.mutation}</p>
            </div>
          </div>
        </section>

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
    </div>
  );
};

export default AgentRuntimeTaskBoardPage;
