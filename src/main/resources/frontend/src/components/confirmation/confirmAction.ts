import { create } from 'zustand';

export type ConfirmationTone = 'danger' | 'warning' | 'neutral';

export interface ConfirmationOptions {
  title?: string;
  message: string;
  confirmLabel?: string;
  cancelLabel?: string;
  tone?: ConfirmationTone;
}

export interface AlertOptions {
  title?: string;
  message: string;
  closeLabel?: string;
  tone?: ConfirmationTone;
}

export interface PromptOptions {
  title: string;
  message?: string;
  inputLabel?: string;
  defaultValue?: string;
  placeholder?: string;
  confirmLabel?: string;
  cancelLabel?: string;
  tone?: ConfirmationTone;
  multiline?: boolean;
}

interface NormalizedConfirmationOptions {
  title: string;
  message: string;
  confirmLabel: string;
  cancelLabel: string;
  tone: ConfirmationTone;
}

interface NormalizedAlertOptions {
  title: string;
  message: string;
  closeLabel: string;
  tone: ConfirmationTone;
}

interface NormalizedPromptOptions {
  title: string;
  message: string;
  inputLabel: string;
  defaultValue: string;
  placeholder: string;
  confirmLabel: string;
  cancelLabel: string;
  tone: ConfirmationTone;
  multiline: boolean;
}

interface BaseDialogRequest {
  id: number;
}

interface ConfirmationRequest extends BaseDialogRequest {
  kind: 'confirm';
  options: NormalizedConfirmationOptions;
  resolve: (confirmed: boolean) => void;
}

interface AlertRequest extends BaseDialogRequest {
  kind: 'alert';
  options: NormalizedAlertOptions;
  resolve: () => void;
}

interface PromptRequest extends BaseDialogRequest {
  kind: 'prompt';
  options: NormalizedPromptOptions;
  resolve: (value: string | null) => void;
}

export type DialogRequest =
  | ConfirmationRequest
  | AlertRequest
  | PromptRequest;

type DialogResult = boolean | string | null;

interface ConfirmationState {
  current: DialogRequest | null;
  queue: DialogRequest[];
  enqueue: (request: DialogRequest) => void;
  settle: (result: DialogResult) => void;
}

let nextRequestId = 1;

const actionPreset = (
  message: string,
): Omit<NormalizedConfirmationOptions, 'message' | 'cancelLabel'> => {
  const normalizedMessage = message.trim().toLocaleLowerCase('ru-RU');

  if (normalizedMessage.includes('несохран')) {
    return {
      title: 'Несохранённые изменения',
      confirmLabel: normalizedMessage.includes('закрыть') ? 'Закрыть' : 'Покинуть',
      tone: 'warning',
    };
  }
  if (
    normalizedMessage.startsWith('удалить')
    || normalizedMessage.includes('хотите удалить')
  ) {
    return {
      title: 'Подтвердите удаление',
      confirmLabel: 'Удалить',
      tone: 'danger',
    };
  }
  if (normalizedMessage.startsWith('сбросить')) {
    return {
      title: 'Подтвердите сброс',
      confirmLabel: 'Сбросить',
      tone: 'danger',
    };
  }
  if (normalizedMessage.startsWith('архивировать')) {
    return {
      title: 'Подтвердите архивацию',
      confirmLabel: 'Архивировать',
      tone: 'warning',
    };
  }
  if (normalizedMessage.startsWith('вернуть')) {
    return {
      title: 'Вернуть из архива?',
      confirmLabel: 'Вернуть',
      tone: 'neutral',
    };
  }
  if (normalizedMessage.startsWith('восстановить')) {
    return {
      title: 'Восстановить версию?',
      confirmLabel: 'Восстановить',
      tone: 'warning',
    };
  }
  if (normalizedMessage.startsWith('переиндексировать')) {
    return {
      title: 'Запустить переиндексацию?',
      confirmLabel: 'Переиндексировать',
      tone: 'neutral',
    };
  }
  if (normalizedMessage.startsWith('прервать')) {
    return {
      title: 'Прервать операцию?',
      confirmLabel: 'Прервать',
      tone: 'warning',
    };
  }
  if (normalizedMessage.startsWith('отвязать')) {
    return {
      title: 'Отвязать объект?',
      confirmLabel: 'Отвязать',
      tone: 'warning',
    };
  }
  if (normalizedMessage.includes('закрыть окно')) {
    return {
      title: 'Закрыть окно?',
      confirmLabel: 'Закрыть',
      tone: 'warning',
    };
  }

  return {
    title: 'Подтвердите действие',
    confirmLabel: 'Подтвердить',
    tone: 'neutral',
  };
};

const normalizeConfirmationOptions = (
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

const normalizeAlertOptions = (
  options: string | AlertOptions,
): NormalizedAlertOptions => {
  const provided = typeof options === 'string' ? { message: options } : options;
  return {
    title: provided.title ?? 'Действие недоступно',
    message: provided.message,
    closeLabel: provided.closeLabel ?? 'Понятно',
    tone: provided.tone ?? 'warning',
  };
};

const normalizePromptOptions = (
  options: PromptOptions,
): NormalizedPromptOptions => ({
  title: options.title,
  message: options.message ?? '',
  inputLabel: options.inputLabel ?? options.title,
  defaultValue: options.defaultValue ?? '',
  placeholder: options.placeholder ?? '',
  confirmLabel: options.confirmLabel ?? 'Продолжить',
  cancelLabel: options.cancelLabel ?? 'Отмена',
  tone: options.tone ?? 'neutral',
  multiline: options.multiline ?? false,
});

const resolveDismissedRequest = (request: DialogRequest) => {
  if (request.kind === 'confirm') {
    request.resolve(false);
  } else if (request.kind === 'prompt') {
    request.resolve(null);
  } else {
    request.resolve();
  }
};

export const useConfirmationStore = create<ConfirmationState>((set, get) => ({
  current: null,
  queue: [],
  enqueue: (request) => {
    set((state) => state.current
      ? { queue: [...state.queue, request] }
      : { current: request });
  },
  settle: (result) => {
    const current = get().current;
    if (!current) return;

    const [next, ...remaining] = get().queue;
    set({
      current: next ?? null,
      queue: remaining,
    });

    if (current.kind === 'confirm') {
      current.resolve(result === true);
    } else if (current.kind === 'prompt') {
      current.resolve(typeof result === 'string' ? result : null);
    } else {
      current.resolve();
    }
  },
}));

/**
 * Opens the application confirmation dialog and resolves after the user makes
 * an explicit choice. Requests are queued so concurrent actions never replace
 * an already visible dialog.
 */
export const confirmAction = (
  options: string | ConfirmationOptions,
): Promise<boolean> => new Promise((resolve) => {
  useConfirmationStore.getState().enqueue({
    id: nextRequestId++,
    kind: 'confirm',
    options: normalizeConfirmationOptions(options),
    resolve,
  });
});

/**
 * Shows a blocking application message without invoking the browser alert UI.
 */
export const alertAction = (
  options: string | AlertOptions,
): Promise<void> => new Promise((resolve) => {
  useConfirmationStore.getState().enqueue({
    id: nextRequestId++,
    kind: 'alert',
    options: normalizeAlertOptions(options),
    resolve,
  });
});

/**
 * Requests one text value through the shared application dialog.
 * Resolves with null when the user cancels the request.
 */
export const promptAction = (
  options: PromptOptions,
): Promise<string | null> => new Promise((resolve) => {
  useConfirmationStore.getState().enqueue({
    id: nextRequestId++,
    kind: 'prompt',
    options: normalizePromptOptions(options),
    resolve,
  });
});

export const dismissPendingConfirmations = () => {
  const state = useConfirmationStore.getState();
  const pending = [state.current, ...state.queue].filter(
    (request): request is DialogRequest => request !== null,
  );
  useConfirmationStore.setState({ current: null, queue: [] });
  pending.forEach(resolveDismissedRequest);
};

export const dismissPendingDialogs = dismissPendingConfirmations;
