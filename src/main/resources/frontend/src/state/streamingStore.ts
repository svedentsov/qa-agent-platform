import { create } from 'zustand';
import { ThinkingStep } from '../types';

export interface TaskState {
  taskId: string | null;
  sessionId: string; // Добавлено поле sessionId
  statusText: string | null;
  thinkingSteps: Map<string, ThinkingStep>;
  startTime: number | null;
  text: string;
}

interface StreamingState {
  activeStreams: Map<string, TaskState>;
  abortControllers: Map<string, AbortController>;

  startStream: (assistantMessageId: string, sessionId: string) => AbortController; // Обновлена сигнатура
  stopStream: (assistantMessageId: string) => void;
  updateStreamState: (assistantMessageId: string, updates: Partial<TaskState> | ((prevState: TaskState) => Partial<TaskState>)) => void;
  getAbortController: (assistantMessageId: string) => AbortController | undefined;
  removeAbortController: (assistantMessageId: string) => void;
}

export const useStreamingStore = create<StreamingState>((set, get) => ({
  activeStreams: new Map(),
  abortControllers: new Map(),

  startStream: (assistantMessageId, sessionId) => {
    const newController = new AbortController();
    set((state) => {
      const newStreams = new Map(state.activeStreams);
      newStreams.set(assistantMessageId, {
        taskId: null,
        sessionId: sessionId, // Сохраняем ID сессии
        statusText: "Анализирую ваш запрос...",
        thinkingSteps: new Map(),
        startTime: Date.now(),
        text: '',
      });
      const newControllers = new Map(state.abortControllers);
      newControllers.set(assistantMessageId, newController);
      return { activeStreams: newStreams, abortControllers: newControllers };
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
}));
