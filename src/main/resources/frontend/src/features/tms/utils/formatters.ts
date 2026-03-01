/**
 * Утилиты для форматирования данных в модуле testcases
 */

/**
 * Форматирование даты и времени в локальном формате (ru-RU)
 * @param dateString - ISO строка даты или undefined
 * @returns отформатированная строка даты и времени или '-' если дата не указана
 */
export const formatDateTime = (dateString?: string): string => {
  if (!dateString) return '-';
  return new Date(dateString).toLocaleString('ru-RU').replace(',', '');
};

/**
 * Форматирование даты (без времени) в локальном формате (ru-RU)
 * @param dateString - ISO строка даты или undefined
 * @returns отформатированная строка даты или '-' если дата не указана
 */
export const formatDate = (dateString?: string): string => {
  if (!dateString) return '-';
  return new Date(dateString).toLocaleDateString('ru-RU');
};

/**
 * Форматирование относительного времени (например, "2 часа назад")
 * @param dateString - ISO строка даты или undefined
 * @returns отформатированная строка относительного времени или '-' если дата не указана
 */
export const formatRelativeTime = (dateString?: string): string => {
  if (!dateString) return '-';
  
  const date = new Date(dateString);
  const now = new Date();
  const diffMs = now.getTime() - date.getTime();
  const diffSeconds = Math.floor(diffMs / 1000);
  const diffMinutes = Math.floor(diffSeconds / 60);
  const diffHours = Math.floor(diffMinutes / 60);
  const diffDays = Math.floor(diffHours / 24);

  if (diffSeconds < 60) {
    return 'только что';
  }
  if (diffMinutes < 60) {
    return `${diffMinutes} ${getMinutesWord(diffMinutes)} назад`;
  }
  if (diffHours < 24) {
    return `${diffHours} ${getHoursWord(diffHours)} назад`;
  }
  if (diffDays < 7) {
    return `${diffDays} ${getDaysWord(diffDays)} назад`;
  }
  
  return formatDate(dateString);
};

/**
 * Склонение слова "минута"
 */
const getMinutesWord = (count: number): string => {
  const lastTwo = count % 100;
  const lastOne = count % 10;
  
  if (lastTwo >= 11 && lastTwo <= 19) return 'минут';
  if (lastOne === 1) return 'минуту';
  if (lastOne >= 2 && lastOne <= 4) return 'минуты';
  return 'минут';
};

/**
 * Склонение слова "час"
 */
const getHoursWord = (count: number): string => {
  const lastTwo = count % 100;
  const lastOne = count % 10;
  
  if (lastTwo >= 11 && lastTwo <= 19) return 'часов';
  if (lastOne === 1) return 'час';
  if (lastOne >= 2 && lastOne <= 4) return 'часа';
  return 'часов';
};

/**
 * Склонение слова "день"
 */
const getDaysWord = (count: number): string => {
  const lastTwo = count % 100;
  const lastOne = count % 10;
  
  if (lastTwo >= 11 && lastTwo <= 19) return 'дней';
  if (lastOne === 1) return 'день';
  if (lastOne >= 2 && lastOne <= 4) return 'дня';
  return 'дней';
};
