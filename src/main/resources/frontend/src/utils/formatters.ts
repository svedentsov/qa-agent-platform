/**
 * Форматирует размер файла из байт в человекочитаемый формат.
 */
export const formatFileSize = (bytes: number): string => {
  if (bytes === 0) return '0 B';
  const k = 1024;
  const sizes = ['B', 'KB', 'MB', 'GB'];
  const i = Math.floor(Math.log(bytes) / Math.log(k));
  return parseFloat((bytes / Math.pow(k, i)).toFixed(2)) + ' ' + sizes[i];
};

/**
 * Безопасно парсит дату из строки или числа.
 */
const safeParseDate = (dateInput: string | number | undefined): Date | null => {
    if (!dateInput) return null;

    let date: Date;

    if (typeof dateInput === 'number') {
        if (dateInput < 100000000000) {
            date = new Date(dateInput * 1000);
        } else {
            date = new Date(dateInput);
        }
    } else {
        const parsed = Date.parse(dateInput);
        if (!isNaN(parsed)) {
             date = new Date(parsed);
        } else {
            date = new Date(dateInput);
        }
    }

    return isNaN(date.getTime()) ? null : date;
};

/**
 * Безопасно форматирует дату в полную строку.
 */
export const formatDate = (dateString: string | undefined): string => {
  const date = safeParseDate(dateString);
  if (!date) return '';

  try {
    return new Intl.DateTimeFormat('ru-RU', {
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit',
    }).format(date);
  } catch (error) {
    return 'Неверная дата';
  }
};

/**
 * Форматирует дату в строку вида "23.12.2025 14:30:13"
 */
export const formatDateTimeFull = (dateString: string | undefined): string => {
    const date = safeParseDate(dateString);
    if (!date) return '—';

    const pad = (n: number) => n.toString().padStart(2, '0');

    const day = pad(date.getDate());
    const month = pad(date.getMonth() + 1);
    const year = date.getFullYear();
    const hours = pad(date.getHours());
    const minutes = pad(date.getMinutes());
    const seconds = pad(date.getSeconds());

    return `${day}.${month}.${year} ${hours}:${minutes}:${seconds}`;
};

/**
 * Умное форматирование даты для списка чатов.
 */
export const formatChatDateSmart = (dateString: string | undefined): string => {
    const date = safeParseDate(dateString);
    if (!date) return '';

    try {
        const now = new Date();
        const isToday = date.getDate() === now.getDate() &&
                        date.getMonth() === now.getMonth() &&
                        date.getFullYear() === now.getFullYear();

        const isThisYear = date.getFullYear() === now.getFullYear();

        if (isToday) {
            return new Intl.DateTimeFormat('ru-RU', {
                hour: '2-digit',
                minute: '2-digit'
            }).format(date);
        } else if (isThisYear) {
            return new Intl.DateTimeFormat('ru-RU', {
                day: 'numeric',
                month: 'short'
            }).format(date);
        } else {
            return new Intl.DateTimeFormat('ru-RU', {
                day: '2-digit',
                month: '2-digit',
                year: '2-digit'
            }).format(date);
        }
    } catch {
        return '';
    }
};

/**
 * Форматирует время в секундах.
 */
export const formatStopwatchTime = (seconds: number): string => `${seconds.toFixed(1)}s`;

/**
 * Очищает текст ответа LLM от технических JSON/Markdown оберток RAG.
 */
export const cleanLlmResponse = (text: string): string => {
    if (!text) return '';
    const trimmed = text.trim();

    // 1. Полный JSON (Markdown или raw)
    if ((trimmed.startsWith('{') || trimmed.startsWith('```json')) && (trimmed.includes('"finalAnswer"'))) {
        try {
            let jsonString = trimmed;
            const matchMarkdown = /```json\s*([\s\S]*?)\s*```/.exec(trimmed);
            if (matchMarkdown) {
                jsonString = matchMarkdown[1];
            }
            const parsed = JSON.parse(jsonString);
            if (parsed.finalAnswer) {
                return parsed.finalAnswer;
            }
        } catch (e) {
            // ignore
        }
    }

    // 2. RegEx для извлечения finalAnswer (работает для стримов)
    const match = /"finalAnswer"\s*:\s*"(.*?)(?:"\s*}|$)/s.exec(text);
    if (match && match[1]) {
        return match[1]
            .replace(/\\n/g, '\n')
            .replace(/\\r/g, '')
            .replace(/\\"/g, '"')
            .replace(/\\\\/g, '\\')
            .replace(/\\t/g, '\t');
    }

    // 3. Промежуточное состояние генерации JSON
    if (trimmed.startsWith('{"extractedFacts":') && !trimmed.includes('"finalAnswer":')) {
         return "...анализ фактов...";
    }

    return text;
};
