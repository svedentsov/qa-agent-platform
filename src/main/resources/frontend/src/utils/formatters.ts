export const formatFileSize = (bytes: number): string => {
  if (bytes === 0) return '0 B';
  const k = 1024;
  const sizes = ['B', 'KB', 'MB', 'GB'];
  const i = Math.floor(Math.log(bytes) / Math.log(k));
  return parseFloat((bytes / Math.pow(k, i)).toFixed(2)) + ' ' + sizes[i];
};

const safeParseDate = (dateInput: string | number | undefined): Date | null => {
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

export const formatDate = (dateString: string | undefined): string => {
  const date = safeParseDate(dateString);
  if (!date) return '';
  try {
    return new Intl.DateTimeFormat('ru-RU', {
      year: 'numeric', month: '2-digit', day: '2-digit',
      hour: '2-digit', minute: '2-digit', second: '2-digit',
    }).format(date);
  } catch (error) {
    return 'Неверная дата';
  }
};

export const formatDateTimeFull = (dateString: string | undefined): string => {
  const date = safeParseDate(dateString);
  if (!date) return '—';
  const pad = (n: number) => n.toString().padStart(2, '0');
  return `${pad(date.getDate())}.${pad(date.getMonth() + 1)}.${date.getFullYear()} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
};

export const formatChatDateSmart = (dateString: string | undefined): string => {
  const date = safeParseDate(dateString);
  if (!date) return '';
  const now = new Date();
  const isToday = date.getDate() === now.getDate() && date.getMonth() === now.getMonth() && date.getFullYear() === now.getFullYear();
  if (isToday) return new Intl.DateTimeFormat('ru-RU', { hour: '2-digit', minute: '2-digit' }).format(date);
  return new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'short' }).format(date);
};

export const formatStopwatchTime = (seconds: number): string => `${seconds.toFixed(1)}s`;

export const cleanLlmResponse = (text: string): string => {
  if (!text) return '';
  const trimmed = text.trim();

  if (!trimmed.startsWith('{') && !trimmed.startsWith('```json')) {
    return text;
  }

  try {
    let jsonString = trimmed;
    if (trimmed.startsWith('```json')) {
      const match = /```json\s*([\s\S]*?)\s*```/.exec(trimmed);
      if (match) jsonString = match[1];
    }

    const streamMatch = /"finalAnswer"\s*:\s*"(.*?)(?:"\s*[,}]|$)/s.exec(jsonString);
    if (streamMatch && streamMatch[1] !== undefined) {
      return streamMatch[1]
        .replace(/\\n/g, '\n')
        .replace(/\\"/g, '"')
        .replace(/\\\\/g, '\\')
        .replace(/\\t/g, '\t');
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
