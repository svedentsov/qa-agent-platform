/**
 * Форматирует дату в локальный формат DD.MM.YYYY
 */
export const formatDate = (dateString: string | Date): string => {
    if (!dateString) return '';

    const date = typeof dateString === 'string' ? new Date(dateString) : dateString;
    if (isNaN(date.getTime())) return '';

    return new Intl.DateTimeFormat('ru-RU', {
        day: '2-digit',
        month: '2-digit',
        year: 'numeric'
    }).format(date);
};

/**
 * Форматирует дату и время в локальный формат DD.MM.YYYY HH:mm
 */
export const formatDateTime = (dateString: string | Date): string => {
    if (!dateString) return '';

    const date = typeof dateString === 'string' ? new Date(dateString) : dateString;
    if (isNaN(date.getTime())) return '';

    return new Intl.DateTimeFormat('ru-RU', {
        day: '2-digit',
        month: '2-digit',
        year: 'numeric',
        hour: '2-digit',
        minute: '2-digit'
    }).format(date);
};

/**
 * Форматирует относительное время (назад, только что)
 */
export const formatRelativeTime = (dateString: string | Date): string => {
    if (!dateString) return '';

    const date = typeof dateString === 'string' ? new Date(dateString) : dateString;
    const now = new Date();
    const diffMs = now.getTime() - date.getTime();
    const diffSec = Math.floor(diffMs / 1000);
    const diffMin = Math.floor(diffSec / 60);
    const diffHour = Math.floor(diffMin / 60);
    const diffDay = Math.floor(diffHour / 24);

    if (diffSec < 60) {
        return 'только что';
    } else if (diffMin < 60) {
        return `${diffMin} мин. назад`;
    } else if (diffHour < 24) {
        return `${diffHour} ч. назад`;
    } else if (diffDay < 7) {
        return `${diffDay} дн. назад`;
    } else {
        return formatDate(date);
    }
};

/**
 * Форматирует номер задачи
 */
export const formatIssueKey = (projectKey: string, number: number): string => {
    return `${projectKey}-${number}`;
};
