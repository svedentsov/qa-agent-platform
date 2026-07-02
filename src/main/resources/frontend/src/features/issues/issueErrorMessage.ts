export const issueErrorMessage = (error: unknown, fallback = 'Неизвестная ошибка модуля задач'): string => {
  return error instanceof Error ? error.message : fallback;
};
