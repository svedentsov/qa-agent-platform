/**
 * Форматирует дату в короткий формат (DD.MM.YYYY)
 */
export const formatShortDate = (dateValue?: string | number): string => {
    if (!dateValue) return '-';

    let timestamp: number;

    if (typeof dateValue === 'number') {
        timestamp = dateValue;
    } else if (/^\d+$/.test(dateValue)) {
        timestamp = parseInt(dateValue, 10);
    } else {
        const date = new Date(dateValue);
        return isNaN(date.getTime()) ? '-' : date.toLocaleDateString('ru-RU', { day: '2-digit', month: '2-digit', year: 'numeric' });
    }

    if (timestamp < 10000000000) {
        timestamp = timestamp * 1000;
    }

    const date = new Date(timestamp);
    return isNaN(date.getTime()) ? '-' : date.toLocaleDateString('ru-RU', { day: '2-digit', month: '2-digit', year: 'numeric' });
};

/**
 * Натуральное сравнение строк (с учётом чисел)
 */
export const naturalCompare = (a: string, b: string): number => {
    return a.localeCompare(b, undefined, { numeric: true, sensitivity: 'base' });
};

/**
 * Создаёт безопасное имя файла для скачивания
 */
export const sanitizeFileName = (name: string): string => {
    return name.replace(/[<>"/\\|?*]/g, '_');
};
