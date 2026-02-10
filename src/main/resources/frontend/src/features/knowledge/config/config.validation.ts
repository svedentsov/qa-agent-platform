import { VALIDATION_LIMITS, SETTING_KEYS } from './config.constants';

export const validateNumber = (key: string, value: string): string | null => {
    const limits = VALIDATION_LIMITS[key as keyof typeof VALIDATION_LIMITS];
    if (!limits) return null;
    
    const num = parseFloat(value);
    if (isNaN(num)) return 'Введите число';
    if (num < limits.min) return `Минимум ${limits.min}`;
    if (num > limits.max) return `Максимум ${limits.max}`;
    return null;
};

export interface ValidationContext {
    chunkSize: string;
    chunkOverlap: string;
}

export const validateField = (key: string, value: string, context?: ValidationContext): string | null => {
    const numError = validateNumber(key, value);
    if (numError) return numError;
    
    if (key === SETTING_KEYS.CHUNK_OVERLAP && context) {
        const chunkSize = parseInt(context.chunkSize);
        const overlap = parseInt(value);
        if (overlap >= chunkSize) {
            return 'Должен быть меньше размера фрагмента';
        }
    }
    return null;
};

export const validateChunkOverlap = (overlapValue: string, chunkSizeValue: string): string | null => {
    const chunkSize = parseInt(chunkSizeValue);
    const overlap = parseInt(overlapValue);
    
    if (isNaN(overlap)) return 'Введите число';
    if (overlap < 0) return 'Минимум 0';
    if (overlap > 512) return 'Максимум 512';
    if (overlap >= chunkSize) return 'Должен быть меньше размера фрагмента';
    
    return null;
};
