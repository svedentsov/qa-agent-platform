export const formatFileSize = (bytes: number): string => {
  if (bytes === 0) return '0 B';
  const k = 1024;
  const sizes = ['B', 'KB', 'MB', 'GB'];
  const i = Math.floor(Math.log(bytes) / Math.log(k));
  return parseFloat((bytes / Math.pow(k, i)).toFixed(2)) + ' ' + sizes[i];
};

const safeParseDate = (dateInput: string | number | null | undefined): Date | null => {
  if (!dateInput) return null;
  let date: Date;
  if (typeof dateInput === 'number') {
    date = dateInput < 100000000000 ? new Date(dateInput * 1000) : new Date(dateInput);
  } else {
    const parsed = Date.parse(dateInput);
    date = !isNaN(parsed) ? new Date(parsed) : new Date(dateInput);
  }
  return isNaN(date.getTime()) ? null : date;
};

const formatDateTimeParts = (date: Date, includeSeconds = false): string => {
  const pad = (n: number) => n.toString().padStart(2, '0');
  const datePart = `${pad(date.getDate())}.${pad(date.getMonth() + 1)}.${date.getFullYear()}`;
  const timePart = `${pad(date.getHours())}:${pad(date.getMinutes())}`;
  return includeSeconds ? `${datePart} ${timePart}:${pad(date.getSeconds())}` : `${datePart} ${timePart}`;
};

export const formatDateTime = (dateInput: string | number | null | undefined, fallback = '-'): string => {
  const date = safeParseDate(dateInput);
  return date ? formatDateTimeParts(date) : fallback;
};

export const formatDate = (dateString: string | undefined): string => {
  const date = safeParseDate(dateString);
  if (!date) return '';
  try {
    return formatDateTimeParts(date);
  } catch (error) {
    return 'Неверная дата';
  }
};

export const formatDateTimeFull = (dateString: string | undefined): string => {
  const date = safeParseDate(dateString);
  if (!date) return '—';
  return formatDateTimeParts(date, true);
};

export const formatChatDateSmart = (dateString: string | undefined): string => {
  const date = safeParseDate(dateString);
  if (!date) return '';
  const now = new Date();
  const isToday = date.getDate() === now.getDate() && date.getMonth() === now.getMonth() && date.getFullYear() === now.getFullYear();
  if (isToday) return new Intl.DateTimeFormat('ru-RU', { hour: '2-digit', minute: '2-digit' }).format(date);
  return new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'short' }).format(date);
};

const TABLE_COMPACT_UNITS = [
  { value: 1_000, suffix: 'K' },
  { value: 1_000_000, suffix: 'M' },
  { value: 1_000_000_000, suffix: 'B' },
  { value: 1_000_000_000_000, suffix: 'T' },
] as const;

const tableIntegerFormatter = new Intl.NumberFormat('ru-RU', {
  maximumFractionDigits: 0,
});

const TABLE_VISIBLE_DIGITS = 4;

/**
 * Keeps four visible digits around the decimal separator. The leading zero in
 * a sub-unit value counts as a digit, so zero is rendered as `0.000`.
 */
const formatTableDigits = (value: number): string => {
  const absoluteValue = Math.abs(value);
  const integerDigits = absoluteValue < 1
    ? 1
    : Math.floor(Math.log10(absoluteValue)) + 1;
  const initialFractionDigits = Math.max(
    0,
    TABLE_VISIBLE_DIGITS - integerDigits,
  );
  const roundedValue = Number(absoluteValue.toFixed(initialFractionDigits));
  const roundedIntegerDigits = roundedValue < 1
    ? 1
    : Math.floor(Math.log10(roundedValue)) + 1;
  const fractionDigits = Math.max(
    0,
    TABLE_VISIBLE_DIGITS - roundedIntegerDigits,
  );
  return absoluteValue.toFixed(fractionDigits);
};

/**
 * Compact table notation with four visible digits: 154.9K, 1.413M.
 * Values below one thousand remain unabridged.
 */
export const formatCompactTableNumber = (value: number): string => {
  if (!Number.isFinite(value)) return '—';
  const absoluteValue = Math.abs(value);
  if (absoluteValue < TABLE_COMPACT_UNITS[0].value) {
    return tableIntegerFormatter.format(value);
  }

  let unitIndex = 0;
  for (let index = 1; index < TABLE_COMPACT_UNITS.length; index += 1) {
    if (absoluteValue < TABLE_COMPACT_UNITS[index].value) break;
    unitIndex = index;
  }
  while (unitIndex < TABLE_COMPACT_UNITS.length - 1) {
    const scaled = absoluteValue / TABLE_COMPACT_UNITS[unitIndex].value;
    if (Number(formatTableDigits(scaled)) < 1_000) break;
    unitIndex += 1;
  }
  const unit = TABLE_COMPACT_UNITS[unitIndex];
  const compactValue = formatTableDigits(value / unit.value);
  return `${value < 0 ? '-' : ''}${compactValue}${unit.suffix}`;
};

/**
 * USD notation with four visible digits. Exact source values remain untouched
 * for calculations, sorting and aggregation.
 */
export const formatCompactTableUsd = (value: number): string => {
  if (!Number.isFinite(value)) return '—';
  if (Math.abs(value) < TABLE_COMPACT_UNITS[0].value) {
    return value < 0
      ? `-$${formatTableDigits(value)}`
      : `$${formatTableDigits(value)}`;
  }
  const compact = formatCompactTableNumber(Math.abs(value));
  return value < 0 ? `-$${compact}` : `$${compact}`;
};

export const formatChatMessageMetaDate = (dateString: string | undefined): string => {
  const date = safeParseDate(dateString);
  if (!date) return '';
  const now = new Date();
  const isToday = date.getDate() === now.getDate() && date.getMonth() === now.getMonth() && date.getFullYear() === now.getFullYear();
  const time = new Intl.DateTimeFormat('ru-RU', { hour: '2-digit', minute: '2-digit' }).format(date);
  if (isToday) return time;
  const dayMonth = new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'long' }).format(date);
  return `${dayMonth} ${time}`;
};

export const formatStopwatchTime = (seconds: number): string => `${seconds.toFixed(1)}s`;

/**
 * Определяет тип языка для строки: 'en' - английский, 'ru' - русский, 'other' - прочее
 * Основывается на первой букве в строке
 */
const getStringLanguageType = (str: string): 'en' | 'ru' | 'other' => {
  for (let i = 0; i < str.length; i++) {
    const code = str.charCodeAt(i);
    // Английские буквы (A-Z, a-z)
    if ((code >= 65 && code <= 90) || (code >= 97 && code <= 122)) {
      return 'en';
    }
    // Русские буквы (А-Я, а-я, включая ё/Ё)
    if ((code >= 1040 && code <= 1103) || code === 1025 || code === 1105) {
      return 'ru';
    }
  }
  return 'other';
};

/**
 * Натуральная сортировка строк: сначала английские, затем русские символы
 * Поддерживает правильную сортировку чисел в строках (Test 2 < Test 10)
 * @param a - первая строка
 * @param b - вторая строка
 * @returns число для сортировки
 */
export const naturalSortCompare = (a: string, b: string): number => {
  // Сначала определяем язык строки по первой букве
  const langA = getStringLanguageType(a);
  const langB = getStringLanguageType(b);

  // Приоритет: en (0) < other (1) < ru (2)
  const langPriority = { en: 0, other: 1, ru: 2 };
  const priorityA = langPriority[langA];
  const priorityB = langPriority[langB];

  // Если языки разные - сортируем по приоритету
  if (priorityA !== priorityB) {
    return priorityA - priorityB;
  }

  // Функция для определения "веса" символа (англ. < рус.)
  const getCharWeight = (char: string): number => {
    const code = char.charCodeAt(0);
    // Английские буквы (A-Z, a-z)
    if ((code >= 65 && code <= 90) || (code >= 97 && code <= 122)) {
      return 0;
    }
    // Русские буквы (А-Я, а-я, включая ё/Ё)
    if ((code >= 1040 && code <= 1103) || code === 1025 || code === 1105) {
      return 1;
    }
    // Остальные символы (цифры, знаки)
    return 0;
  };

  // Разбиваем строки на сегменты (числа и текст)
  const segmentize = (str: string): Array<{ type: 'num' | 'str'; value: string | number }> => {
    const segments: Array<{ type: 'num' | 'str'; value: string | number }> = [];
    let current = '';
    let isNumber = false;

    for (let i = 0; i < str.length; i++) {
      const char = str[i];
      const charIsDigit = /\d/.test(char);

      if (i === 0) {
        current = char;
        isNumber = charIsDigit;
      } else if (charIsDigit === isNumber) {
        current += char;
      } else {
        segments.push({
          type: isNumber ? 'num' : 'str',
          value: isNumber ? parseInt(current, 10) : current.toLowerCase(),
        });
        current = char;
        isNumber = charIsDigit;
      }
    }
    if (current) {
      segments.push({
        type: isNumber ? 'num' : 'str',
        value: isNumber ? parseInt(current, 10) : current.toLowerCase(),
      });
    }
    return segments;
  };

  const segmentsA = segmentize(a);
  const segmentsB = segmentize(b);

  const maxLen = Math.max(segmentsA.length, segmentsB.length);

  for (let i = 0; i < maxLen; i++) {
    const segA = segmentsA[i];
    const segB = segmentsB[i];

    // Если один из сегментов закончился
    if (!segA) return -1;
    if (!segB) return 1;

    // Числа сравниваем численно
    if (segA.type === 'num' && segB.type === 'num') {
      if (segA.value < segB.value) return -1;
      if (segA.value > segB.value) return 1;
      continue;
    }

    // Если один числовой, а другой строковый - число идёт раньше
    if (segA.type === 'num' && segB.type === 'str') return -1;
    if (segA.type === 'str' && segB.type === 'num') return 1;

    // Оба строковые - сравниваем посимвольно с учётом языка
    const strA = segA.value as string;
    const strB = segB.value as string;
    const maxCharLen = Math.max(strA.length, strB.length);

    for (let j = 0; j < maxCharLen; j++) {
      const charA = strA[j] || '';
      const charB = strB[j] || '';

      if (!charA) return -1;
      if (!charB) return 1;

      const weightA = getCharWeight(charA);
      const weightB = getCharWeight(charB);

      // Сначала сравниваем по "весу" (англ. < рус.)
      if (weightA !== weightB) {
        return weightA - weightB;
      }

      // Внутри одной группы сравниваем обычным образом
      if (charA < charB) return -1;
      if (charA > charB) return 1;
    }
  }

  return 0;
};

export const cleanLlmResponse = (text: string): string => {
  if (!text) return '';
  const trimmed = text.trim();

  if (!trimmed.startsWith('{') && !trimmed.includes('```') && !trimmed.includes('"finalAnswer"')) {
    return text;
  }

  try {
    let jsonString = trimmed;
    const fenceMatch = /```(?:json)?\s*([\s\S]*?)\s*```/i.exec(trimmed);
    if (fenceMatch) {
      jsonString = fenceMatch[1];
    } else if (!trimmed.startsWith('{')) {
      const firstBrace = trimmed.indexOf('{');
      const lastBrace = trimmed.lastIndexOf('}');
      if (firstBrace >= 0 && lastBrace > firstBrace) {
        jsonString = trimmed.slice(firstBrace, lastBrace + 1);
      }
    }

    const decodeJsonString = (value: string): string => value
        .replace(/\\n/g, '\n')
        .replace(/\\"/g, '"')
        .replace(/\\\\/g, '\\')
        .replace(/\\t/g, '\t');

    const streamMatch = /"finalAnswer"\s*:\s*"([\s\S]*?)"\s*(?:[,}])/s.exec(jsonString);
    if (streamMatch && streamMatch[1] !== undefined) {
      return decodeJsonString(streamMatch[1]);
    }

    const malformedStreamMatch = /"finalAnswer"\s*:\s*"([\s\S]*?)(?:\n\s*}\s*```|\n\s*}\s*$|$)/s.exec(jsonString);
    if (malformedStreamMatch && malformedStreamMatch[1] !== undefined) {
      return decodeJsonString(malformedStreamMatch[1]).trim();
    }

    const parsed = JSON.parse(jsonString);
    if (parsed && parsed.finalAnswer) {
      return parsed.finalAnswer;
    }
  } catch (e) {
    if (trimmed.includes('"finalAnswer"')) {
      return '';
    }
  }

  return text;
};
