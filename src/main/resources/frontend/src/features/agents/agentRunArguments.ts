import type { AgentRuntimeJsonObject } from '../../types';

const isJsonObject = (value: unknown): value is AgentRuntimeJsonObject =>
    typeof value === 'object' && value !== null && !Array.isArray(value);

export const parseAgentRunArguments = (raw: string): AgentRuntimeJsonObject => {
    const parsed = JSON.parse(raw) as unknown;
    if (!isJsonObject(parsed)) {
        throw new Error('Аргументы агента должны быть JSON-объектом.');
    }
    return parsed;
};

export const agentRunArgumentsErrorMessage = (error: unknown): string => {
    if (error instanceof SyntaxError) {
        return 'Ошибка в JSON аргументов. Проверьте синтаксис.';
    }
    return error instanceof Error ? error.message : 'Ошибка в JSON аргументов. Проверьте синтаксис.';
};
