import { create } from 'zustand';
import {
  AssistantArtifact,
  AssistantStreamEventMetadata,
  ChatAgentMention,
  ChatInteractionMode,
  GenerationStats,
  Message,
  PromptUsage,
  QueryFormationStep,
  SourceCitation,
  ThinkingStep,
  TrustScoreReport,
  ValidationReport,
  WorkflowTraceEvent
} from '../types';

export const STREAM_DESCRIPTOR_STORAGE_KEY = 'qa.assistant.stream-descriptors.v1';
const MAX_PERSISTED_DESCRIPTORS = 25;

export type StreamRecoveryReason = 'CURSOR_EXPIRED' | 'PROTOCOL_RESYNC_REQUIRED';

export interface PersistedAssistantStreamCommand {
  query: string;
  clientTurnId: string;
  history: Message[];
  fileIds?: string[];
  knowledgePageIds?: string[];
  parentMessageId?: string;
  promptUsages?: PromptUsage[];
  modelName?: string;
  interactionMode?: ChatInteractionMode;
  agentMentions?: ChatAgentMention[];
}

export interface PersistedAssistantStreamDescriptor {
  version: 1;
  assistantMessageId: string;
  sessionId: string;
  command: PersistedAssistantStreamCommand;
  lastAppliedEventId: string | null;
  lastAppliedSequence: number | null;
  expectedCorrelationId: string;
  terminal: boolean;
  terminalOutcome?: string;
  terminalErrorCode?: string;
  recoveryReason?: StreamRecoveryReason;
  assistantDraft?: Message;
  updatedAt: string;
}

export interface TaskState {
  taskId: string | null;
  sessionId: string;
  statusText: string | null;
  thinkingSteps: ThinkingStep[];
  startTime: number | null;
  text: string;
  sources?: SourceCitation[];
  queryFormationHistory?: QueryFormationStep[];
  finalPrompt?: string;
  trustScoreReport?: TrustScoreReport;
  validationReport?: ValidationReport;
  generationStats?: GenerationStats;
  artifacts?: AssistantArtifact[];
  workflowTrace: WorkflowTraceEvent[];
  error?: Message['error'];
  assistantOutcome?: Message['assistantOutcome'];
  errorCode?: Message['errorCode'];
  errorDiagnosticReference?: Message['errorDiagnosticReference'];
}

interface StreamingState {
  activeStreams: Map<string, TaskState>;
  abortControllers: Map<string, AbortController>;
  streamDescriptors: Map<string, PersistedAssistantStreamDescriptor>;
  startStream: (
    assistantMessageId: string,
    sessionId: string,
    descriptor?: PersistedAssistantStreamDescriptor,
  ) => AbortController;
  stopStream: (assistantMessageId: string) => void;
  updateStreamState: (assistantMessageId: string, updates: Partial<TaskState> | ((prevState: TaskState) => Partial<TaskState>)) => void;
  getAbortController: (assistantMessageId: string) => AbortController | undefined;
  removeAbortController: (assistantMessageId: string) => void;
  markEventApplied: (
    assistantMessageId: string,
    metadata: AssistantStreamEventMetadata,
    assistantDraft: Message,
  ) => void;
  markRecoveryRequired: (assistantMessageId: string, reason: StreamRecoveryReason) => void;
  discardDisconnectedDescriptorsForTurn: (sessionId: string, logicalTurnId: string) => void;
  removeStreamDescriptor: (assistantMessageId: string) => void;
  rehydrateStreamDescriptors: () => void;
  clearStreamDescriptors: () => void;
}

const isRecord = (value: unknown): value is Record<string, unknown> => (
  typeof value === 'object' && value !== null && !Array.isArray(value)
);

const validStoredMessage = (value: unknown): boolean => isRecord(value)
  && typeof value.id === 'string'
  && Boolean(value.id)
  && (value.type === 'user' || value.type === 'assistant')
  && typeof value.text === 'string'
  && typeof value.createdAt === 'string';

const optionalStringArray = (value: unknown): boolean => value === undefined
  || (Array.isArray(value) && value.every(item => typeof item === 'string'));

const validDescriptor = (value: unknown): value is PersistedAssistantStreamDescriptor => {
  if (!isRecord(value) || value.version !== 1 || !isRecord(value.command)) return false;
  const sequence = value.lastAppliedSequence;
  const cursorPairIsComplete = (value.lastAppliedEventId === null) === (sequence === null);
  const draftIsValid = value.assistantDraft === undefined
    || (validStoredMessage(value.assistantDraft)
      && (value.assistantDraft as Record<string, unknown>).id === value.assistantMessageId
      && (value.assistantDraft as Record<string, unknown>).type === 'assistant');
  return typeof value.assistantMessageId === 'string'
    && Boolean(value.assistantMessageId)
    && typeof value.sessionId === 'string'
    && Boolean(value.sessionId)
    && typeof value.command.query === 'string'
    && typeof value.command.clientTurnId === 'string'
    && Boolean(value.command.clientTurnId)
    && Array.isArray(value.command.history)
    && value.command.history.every(validStoredMessage)
    && optionalStringArray(value.command.fileIds)
    && optionalStringArray(value.command.knowledgePageIds)
    && (value.command.interactionMode === undefined
      || value.command.interactionMode === 'CHAT'
      || value.command.interactionMode === 'AGENT')
    && (value.lastAppliedEventId === null
      || (typeof value.lastAppliedEventId === 'string' && Boolean(value.lastAppliedEventId)))
    && (sequence === null || (Number.isSafeInteger(sequence) && Number(sequence) >= 0))
    && cursorPairIsComplete
    && typeof value.expectedCorrelationId === 'string'
    && value.expectedCorrelationId === value.command.clientTurnId
    && typeof value.terminal === 'boolean'
    && typeof value.updatedAt === 'string'
    && !Number.isNaN(Date.parse(value.updatedAt))
    && draftIsValid
    && (!value.recoveryReason
      || value.recoveryReason === 'CURSOR_EXPIRED'
      || value.recoveryReason === 'PROTOCOL_RESYNC_REQUIRED');
};

const readDescriptors = (): Map<string, PersistedAssistantStreamDescriptor> => {
  if (typeof window === 'undefined') return new Map();
  try {
    const raw = window.sessionStorage.getItem(STREAM_DESCRIPTOR_STORAGE_KEY);
    if (!raw) return new Map();
    const parsed = JSON.parse(raw) as unknown;
    if (!Array.isArray(parsed)) return new Map();
    return new Map(parsed
      .filter(validDescriptor)
      .slice(-MAX_PERSISTED_DESCRIPTORS)
      .map(descriptor => [descriptor.assistantMessageId, descriptor]));
  } catch {
    return new Map();
  }
};

const persistDescriptors = (descriptors: Map<string, PersistedAssistantStreamDescriptor>): void => {
  if (typeof window === 'undefined') return;
  try {
    const bounded = Array.from(descriptors.values())
      .sort((left, right) => left.updatedAt.localeCompare(right.updatedAt))
      .slice(-MAX_PERSISTED_DESCRIPTORS);
    window.sessionStorage.setItem(STREAM_DESCRIPTOR_STORAGE_KEY, JSON.stringify(bounded));
  } catch {
    // sessionStorage can be unavailable or full. The in-memory cursor remains authoritative for this mount.
  }
};

export const useStreamingStore = create<StreamingState>((set, get) => ({
  activeStreams: new Map(),
  abortControllers: new Map(),
  streamDescriptors: readDescriptors(),

  startStream: (assistantMessageId, sessionId, descriptor) => {
    const newController = new AbortController();
    set((state) => {
      const newStreams = new Map(state.activeStreams);
      const draft = descriptor?.assistantDraft;
      newStreams.set(assistantMessageId, {
        taskId: draft?.taskId ?? null,
        sessionId: sessionId,
        statusText: 'Получаю ответ от модели...',
        thinkingSteps: draft?.thinkingProcess ?? [],
        startTime: Date.now(),
        text: draft?.text ?? '',
        sources: draft?.sources,
        queryFormationHistory: draft?.queryFormationHistory,
        finalPrompt: draft?.finalPrompt,
        trustScoreReport: draft?.trustScoreReport,
        validationReport: draft?.validationReport,
        generationStats: draft?.generationStats,
        artifacts: draft?.artifacts,
        workflowTrace: draft?.workflowTrace ?? [],
        error: draft?.error,
        assistantOutcome: draft?.assistantOutcome,
        errorCode: draft?.errorCode,
        errorDiagnosticReference: draft?.errorDiagnosticReference,
      });
      const newControllers = new Map(state.abortControllers);
      newControllers.set(assistantMessageId, newController);
      const newDescriptors = new Map(state.streamDescriptors);
      if (descriptor) {
        newDescriptors.set(assistantMessageId, descriptor);
        persistDescriptors(newDescriptors);
      }
      return {
        activeStreams: newStreams,
        abortControllers: newControllers,
        streamDescriptors: newDescriptors,
      };
    });
    return newController;
  },

  stopStream: (assistantMessageId) => set((state) => {
    const newStreams = new Map(state.activeStreams);
    newStreams.delete(assistantMessageId);
    return { activeStreams: newStreams };
  }),

  updateStreamState: (assistantMessageId, updates) => set((state) => {
    const currentStream = state.activeStreams.get(assistantMessageId);
    if (!currentStream) return state;

    const newStreams = new Map(state.activeStreams);
    const resolvedUpdates = typeof updates === 'function' ? updates(currentStream) : updates;

    newStreams.set(assistantMessageId, { ...currentStream, ...resolvedUpdates });
    return { activeStreams: newStreams };
  }),

  getAbortController: (assistantMessageId: string) => {
    return get().abortControllers.get(assistantMessageId);
  },

  removeAbortController: (assistantMessageId: string) => set(state => {
    const newControllers = new Map(state.abortControllers);
    newControllers.delete(assistantMessageId);
    return { abortControllers: newControllers };
  }),

  markEventApplied: (assistantMessageId, metadata, assistantDraft) => set(state => {
    const current = state.streamDescriptors.get(assistantMessageId);
    if (!current) return state;
    const newDescriptors = new Map(state.streamDescriptors);
    newDescriptors.set(assistantMessageId, {
      ...current,
      lastAppliedEventId: metadata.eventId,
      lastAppliedSequence: metadata.sequence,
      terminal: metadata.terminal,
      terminalOutcome: assistantDraft.assistantOutcome,
      terminalErrorCode: assistantDraft.errorCode,
      recoveryReason: undefined,
      assistantDraft: { ...assistantDraft, isStreaming: !metadata.terminal },
      updatedAt: new Date().toISOString(),
    });
    persistDescriptors(newDescriptors);
    return { streamDescriptors: newDescriptors };
  }),

  markRecoveryRequired: (assistantMessageId, reason) => set(state => {
    const current = state.streamDescriptors.get(assistantMessageId);
    if (!current) return state;
    const newDescriptors = new Map(state.streamDescriptors);
    newDescriptors.set(assistantMessageId, {
      ...current,
      recoveryReason: reason,
      updatedAt: new Date().toISOString(),
    });
    persistDescriptors(newDescriptors);
    return { streamDescriptors: newDescriptors };
  }),

  discardDisconnectedDescriptorsForTurn: (sessionId, logicalTurnId) => set(state => {
    const newDescriptors = new Map(state.streamDescriptors);
    let changed = false;
    for (const [assistantMessageId, descriptor] of newDescriptors) {
      const descriptorTurnId = descriptor.command.parentMessageId
        ?? descriptor.command.clientTurnId;
      if (
        descriptor.sessionId === sessionId
        && descriptorTurnId === logicalTurnId
        && !descriptor.terminal
        && !state.abortControllers.has(assistantMessageId)
      ) {
        newDescriptors.delete(assistantMessageId);
        changed = true;
      }
    }
    if (!changed) return state;
    persistDescriptors(newDescriptors);
    return { streamDescriptors: newDescriptors };
  }),

  removeStreamDescriptor: (assistantMessageId) => set(state => {
    const newDescriptors = new Map(state.streamDescriptors);
    newDescriptors.delete(assistantMessageId);
    persistDescriptors(newDescriptors);
    return { streamDescriptors: newDescriptors };
  }),

  rehydrateStreamDescriptors: () => set({ streamDescriptors: readDescriptors() }),

  clearStreamDescriptors: () => {
    if (typeof window !== 'undefined') {
      try {
        window.sessionStorage.removeItem(STREAM_DESCRIPTOR_STORAGE_KEY);
      } catch {
        // Ignore unavailable storage; the state is still cleared in memory.
      }
    }
    set({ streamDescriptors: new Map() });
  },
}));
