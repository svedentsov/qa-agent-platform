import { OllamaModel } from '@/types';

export const MODEL_SELECTION_STORAGE_KEY = 'chat.selectedModelName';

export interface ModelOption {
    value: string;
    label: string;
    description: string;
}

export const AUTO_MODEL_OPTION: ModelOption = {
    value: '',
    label: 'Авто',
    description: 'Системная модель по умолчанию',
};

const EMBEDDING_MODEL_FAMILY_HINTS = new Set(['bert', 'nomic-bert', 'sentence-transformers']);
const EMBEDDING_MODEL_NAME_HINTS = ['embed', 'embedding', 'mxbai', 'nomic-embed', 'bge', 'all-minilm'];

export const isChatCapableModel = (model: OllamaModel): boolean => {
    const families = [
        model.details?.family,
        ...(model.details?.families ?? []),
    ]
        .filter((family): family is string => Boolean(family))
        .map((family) => family.toLowerCase());
    const modelName = (model.name || model.model || '').toLowerCase();

    if (families.some((family) => EMBEDDING_MODEL_FAMILY_HINTS.has(family))) {
        return false;
    }

    return !EMBEDDING_MODEL_NAME_HINTS.some((hint) => modelName.includes(hint));
};

export const formatModelDescription = (model: OllamaModel): string => {
    const details = model.details;
    return [
        details?.parameter_size,
        details?.quantization_level,
        details?.family,
    ].filter(Boolean).join(' · ') || 'Локальная модель';
};

export const readStoredModelName = (): string => {
    if (typeof window === 'undefined') {
        return '';
    }
    return window.localStorage.getItem(MODEL_SELECTION_STORAGE_KEY) ?? '';
};
