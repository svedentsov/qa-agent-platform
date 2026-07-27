import { create } from 'zustand';

export type ConfirmationTone = 'danger' | 'warning' | 'neutral';

export interface ConfirmationOptions {
  title?: string;
  message: string;
  confirmLabel?: string;
  cancelLabel?: string;
  tone?: ConfirmationTone;
}

interface NormalizedConfirmationOptions {
  title: string;
  message: string;
  confirmLabel: string;
  cancelLabel: string;
  tone: ConfirmationTone;
}

interface ConfirmationRequest {
  id: number;
  options: NormalizedConfirmationOptions;
  resolve: (confirmed: boolean) => void;
}

interface ConfirmationState {
  current: ConfirmationRequest | null;
  queue: ConfirmationRequest[];
  enqueue: (request: ConfirmationRequest) => void;
  settle: (confirmed: boolean) => void;
}

let nextRequestId = 1;

const actionPreset = (message: string): Omit<NormalizedConfirmationOptions, 'message' | 'cancelLabel'> => {
  const normalizedMessage = message.trim().toLocaleLowerCase('ru-RU');

  if (normalizedMessage.includes('несохран')) {
    return {
      title: 'Несохранённые изменения',
      confirmLabel: normalizedMessage.includes('закрыть') ? 'Закрыть' : 'Покинуть',
      tone: 'warning',
    };
  }
  if (normalizedMessage.startsWith('удалить') || normalizedMessage.includes('хотите удалить')) {
    return { title: 'Подтвердите удаление', confirmLabel: 'Удалить', tone: 'danger' };
  }
  if (normalizedMessage.startsWith('сбросить')) {
    return { title: 'Подтвердите сброс', confirmLabel: 'Сбросить', tone: 'danger' };
  }
  if (normalizedMessage.startsWith('архивировать')) {
    return { title: 'Подтвердите архивацию', confirmLabel: 'Архивировать', tone: 'warning' };
  }
  if (normalizedMessage.startsWith('вернуть')) {
    return { title: 'Вернуть из архива?', confirmLabel: 'Вернуть', tone: 'neutral' };
  }
  if (normalizedMessage.startsWith('восстановить')) {
    return { title: 'Восстановить версию?', confirmLabel: 'Восстановить', tone: 'warning' };
  }
  if (normalizedMessage.startsWith('переиндексировать')) {
    return { title: 'Запустить переиндексацию?', confirmLabel: 'Переиндексировать', tone: 'neutral' };
  }
  if (normalizedMessage.startsWith('прервать')) {
    return { title: 'Прервать операцию?', confirmLabel: 'Прервать', tone: 'warning' };
  }
  if (normalizedMessage.startsWith('отвязать')) {
    return { title: 'Отвязать объект?', confirmLabel: 'Отвязать', tone: 'warning' };
  }
  if (normalizedMessage.includes('закрыть окно')) {
    return { title: 'Закрыть окно?', confirmLabel: 'Закрыть', tone: 'warning' };
  }

  return { title: 'Подтвердите действие', confirmLabel: 'Подтвердить', tone: 'neutral' };
};

const normalizeOptions = (
  options: string | ConfirmationOptions,
): NormalizedConfirmationOptions => {
  const provided = typeof options === 'string' ? { message: options } : options;
  const preset = actionPreset(provided.message);

  return {
    title: provided.title ?? preset.title,
    message: provided.message,
    confirmLabel: provided.confirmLabel ?? preset.confirmLabel,
    cancelLabel: provided.cancelLabel ?? 'Отмена',
    tone: provided.tone ?? preset.tone,
  };
};

export const useConfirmationStore = create<ConfirmationState>((set, get) => ({
  current: null,
  queue: [],
  enqueue: (request) => {
    set((state) => state.current
      ? { queue: [...state.queue, request] }
      : { current: request });
  },
  settle: (confirmed) => {
    const current = get().current;
    if (!current) return;

    const [next, ...remaining] = get().queue;
    set({
      current: next ?? null,
      queue: remaining,
    });
    current.resolve(confirmed);
  },
}));

/**
 * Opens the application confirmation dialog and resolves after the user makes
 * an explicit choice. Requests are queued so concurrent actions never replace
 * an already visible confirmation.
 */
export const confirmAction = (
  options: string | ConfirmationOptions,
): Promise<boolean> => new Promise((resolve) => {
  useConfirmationStore.getState().enqueue({
    id: nextRequestId++,
    options: normalizeOptions(options),
    resolve,
  });
});

export const dismissPendingConfirmations = () => {
  const state = useConfirmationStore.getState();
  const pending = [state.current, ...state.queue].filter(
    (request): request is ConfirmationRequest => request !== null,
  );
  useConfirmationStore.setState({ current: null, queue: [] });
  pending.forEach((request) => request.resolve(false));
};
