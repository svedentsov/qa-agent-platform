import type { AgentRuntimeJsonObject } from '../../types';

const isJsonObject = (value: unknown): value is AgentRuntimeJsonObject =>
    typeof value === 'object' && value !== null && !Array.isArray(value);

export const parsePipelineRunArguments = (raw: string): AgentRuntimeJsonObject => {
    const parsed = JSON.parse(raw) as unknown;
    if (!isJsonObject(parsed)) {
        throw new Error('Входные данные пайплайна должны быть JSON-объектом.');
    }
    return parsed;
};

export const pipelineRunArgumentsErrorMessage = (error: unknown): string => {
    if (error instanceof SyntaxError) {
        return 'Некорректный JSON. Проверьте синтаксис.';
    }
    return error instanceof Error ? error.message : 'Некорректный JSON. Проверьте синтаксис.';
};
