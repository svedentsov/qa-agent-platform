import { create } from 'zustand';
import { ThinkingStep } from '../types';

/**
 * @interface TaskState
 * @description Определяет полную структуру состояния для одной активной асинхронной задачи или потока данных (stream).
 */
export interface TaskState {
  /** @property {string | null} taskId - ID задачи, полученный от сервера. */
  taskId: string | null;
  /** @property {string | null} statusText - Текст текущего статуса для отображения (например, "Ищу информацию..."). */
  statusText: string | null;
  /** @property {Map<string, ThinkingStep>} thinkingSteps - Карта шагов выполнения плана ("мысли" AI), где ключ - имя шага. */
  thinkingSteps: Map<string, ThinkingStep>;
  /** @property {number | null} startTime - Временная метка начала выполнения задачи в миллисекундах. */
  startTime: number | null;
  /** @property {string} text - Накапливаемый текст ответа во время стриминга. */
  text: string;
}

/**
 * @interface StreamingState
 * @description Определяет структуру глобального стора для отслеживания всех активных потоков данных (стримов).
 */
interface StreamingState {
  activeStreams: Map<string, TaskState>;
  abortControllers: Map<string, AbortController>;

  startStream: (assistantMessageId: string) => AbortController;
  stopStream: (assistantMessageId: string) => void;
  updateStreamState: (assistantMessageId: string, updates: Partial<TaskState> | ((prevState: TaskState) => Partial<TaskState>)) => void;
  getAbortController: (assistantMessageId: string) => AbortController | undefined;
  removeAbortController: (assistantMessageId: string) => void;
}

/**
 * Глобальный стор Zustand для управления состоянием всех активных стримов.
 * Является единым источником правды о том, какие задачи выполняются и каков их прогресс.
 */
export const useStreamingStore = create<StreamingState>((set, get) => ({
  activeStreams: new Map(),
  abortControllers: new Map(),

  startStream: (assistantMessageId) => {
    const newController = new AbortController();
    set((state) => {
      const newStreams = new Map(state.activeStreams);
      newStreams.set(assistantMessageId, {
        taskId: null,
        statusText: "Анализирую ваш запрос...",
        thinkingSteps: new Map(),
        startTime: Date.now(),
        text: '', // Инициализируем пустое текстовое поле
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
