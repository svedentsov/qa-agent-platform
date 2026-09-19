import type {ProjectDeletionBlocker} from './projectTypes';

export interface ProjectDeletionBlockerNotice {
  title: string;
  message: string;
}

const PROJECT_LABELS: Record<string, string> = {
  TESTING: 'Тестирование',
  ISSUES: 'Задачи',
  PUSH_QUALITY: 'Качество push',
  AUDIT: 'Аудит',
  OTHER: 'Связанные данные',
  USAGE_UNAVAILABLE: 'Данные использования недоступны',
  DATABASE_CONSTRAINT: 'Ограничение целостности данных',
  SAFE_DELETE_UNAVAILABLE: 'Удаление недоступно',
};

const TECHNICAL_LABEL_PATTERN = /^[A-Z][A-Z0-9_.:-]*$/;

const normalizeCode = (value: string | null | undefined): string => (
  value?.trim().toUpperCase() ?? ''
);

/**
 * Backend labels are preferred only when they are human-readable. Known
 * resource/blocker codes always use stable Russian copy; unknown technical
 * values never leak into the UI.
 */
export const getProjectResourceLabel = (
  code: string | null | undefined,
  providedLabel?: string | null,
): string => {
  const normalizedCode = normalizeCode(code);
  const knownLabel = PROJECT_LABELS[normalizedCode];
  if (knownLabel) return knownLabel;
  if (!normalizedCode) {
    const label = providedLabel?.trim();
    if (label && !TECHNICAL_LABEL_PATTERN.test(label)) return label;
  }
  return 'Связанные данные';
};

export const formatProjectDeletionBlockers = (
  blockers: readonly ProjectDeletionBlocker[],
): string => blockers.map((blocker) => {
  const label = getProjectResourceLabel(blocker.code, blocker.label);
  const count = blocker.count === null || blocker.count === undefined
    ? ''
    : `: ${new Intl.NumberFormat('ru-RU').format(blocker.count)}`;
  return `${label}${count}`;
}).join(', ');

const hasUnverifiedUsage = (blockers: readonly ProjectDeletionBlocker[]): boolean => (
  blockers.some((blocker) => {
    const code = normalizeCode(blocker.code);
    return code === 'USAGE_UNAVAILABLE' || code === 'SAFE_DELETE_UNAVAILABLE';
  })
);

export const getProjectDeletionCheckUnavailableNotice = (): ProjectDeletionBlockerNotice => ({
  title: 'Удаление не выполнено',
  message: 'Система не смогла надёжно проверить связанные данные. Проект сохранён, чтобы не потерять информацию. Повторите попытку позже.',
});

/**
 * Explains a blocked deletion in terms of the next safe action, without
 * showing a technical blocker code to the user.
 */
export const getProjectDeletionBlockerNotice = (
  blockers: readonly ProjectDeletionBlocker[],
): ProjectDeletionBlockerNotice => {
  if (hasUnverifiedUsage(blockers)) {
    return getProjectDeletionCheckUnavailableNotice();
  }

  const formattedBlockers = formatProjectDeletionBlockers(blockers);
  if (formattedBlockers) {
    return {
      title: 'Нельзя удалить проект',
      message: `Сначала освободите проект от связанных данных: ${formattedBlockers}.`,
    };
  }

  return {
    title: 'Удаление не выполнено',
    message: 'Проект сохранён, чтобы не потерять связанные данные. Повторите попытку позже.',
  };
};
